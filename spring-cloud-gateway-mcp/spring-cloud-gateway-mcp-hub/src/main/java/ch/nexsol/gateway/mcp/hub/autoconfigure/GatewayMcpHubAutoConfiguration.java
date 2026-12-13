/*
 * Copyright 2025 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package ch.nexsol.gateway.mcp.hub.autoconfigure;

import java.net.URI;

import ch.nexsol.gateway.commons.CodecLimits;
import ch.nexsol.gateway.mcp.hub.ApiToolInvoker;
import ch.nexsol.gateway.mcp.hub.ApiToolSource;
import ch.nexsol.gateway.mcp.hub.ContractCatalog;
import ch.nexsol.gateway.mcp.hub.HubToolRegistrar;
import ch.nexsol.gateway.mcp.hub.McpHubProperties;
import ch.nexsol.gateway.openapi.HubOpenapiProperties;
import ch.nexsol.gateway.openapi.hub.SpringDocOpenapiRoutes;
import io.modelcontextprotocol.server.McpAsyncServer;
import io.modelcontextprotocol.server.McpStatelessAsyncServer;

import org.springframework.ai.mcp.server.common.autoconfigure.McpServerAutoConfiguration;
import org.springframework.ai.mcp.server.common.autoconfigure.McpServerStatelessAutoConfiguration;
import org.springframework.ai.mcp.server.common.autoconfigure.McpServerStdioDisabledCondition;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.cloud.client.loadbalancer.reactive.ReactorLoadBalancerExchangeFilterFunction;
import org.springframework.cloud.gateway.route.RouteDefinitionLocator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;
import org.springframework.web.reactive.function.client.ExchangeStrategies;
import org.springframework.web.reactive.function.client.WebClient;

/**
 * Auto-configuration of the hub bridge: the catalog over the documentation routes of the
 * OpenAPI hub, the invoker that runs a tool call through the gateway, and the registrar
 * that keeps the tools of the server in step with the contracts, whichever server Spring
 * AI built, stateless or stateful. Active when both the bridge and the hub are on.
 */
@AutoConfiguration(after = { McpServerStatelessAutoConfiguration.class, McpServerAutoConfiguration.class },
		afterName = { "ch.nexsol.gateway.openapi.autoconfigure.HubApiAutoConfiguration",
				"ch.nexsol.gateway.mcp.server.autoconfigure.GatewayMcpAutoConfiguration" })
@ConditionalOnClass({ SpringDocOpenapiRoutes.class, McpStatelessAsyncServer.class })
@ConditionalOnProperty(name = { "spring.cloud.gateway.server.webflux.mcp.hub.enabled",
		"spring.cloud.gateway.server.webflux.hub-openapi.enabled" }, havingValue = "true")
// Spring AI's own test for a server over HTTP: without one there is nothing to bridge to.
@Conditional(McpServerStdioDisabledCondition.class)
public class GatewayMcpHubAutoConfiguration {

	@Bean
	@ConfigurationProperties(prefix = "spring.cloud.gateway.server.webflux.mcp.hub")
	McpHubProperties gatewayMcpHubProperties() {
		return new McpHubProperties();
	}

	/**
	 * The client the contracts are read and the tool calls made with. It resolves an
	 * {@code lb://} service through the load balancer when the application has one, and
	 * only that: the tool calls go to the gateway's own address. It buffers a contract up
	 * to {@code max-document-size}; the body of a tool call is held to
	 * {@code max-response-size} by the invoker, whatever the codecs of this client.
	 * @param hubProperties the hub settings, for the size a contract may reach
	 * @param loadBalancer the load balancer filter, when the application has one
	 * @return the client
	 */
	// Out of the injection by type: an application declaring one WebClient must keep
	// receiving it wherever it asks for a WebClient.
	@Bean(defaultCandidate = false)
	@ConditionalOnMissingBean(name = "gatewayMcpHubWebClient")
	WebClient gatewayMcpHubWebClient(HubOpenapiProperties hubProperties,
			ObjectProvider<ReactorLoadBalancerExchangeFilterFunction> loadBalancer) {
		int limit = CodecLimits.maxInMemoryBytes(hubProperties.getMaxDocumentSize());
		WebClient.Builder builder = WebClient.builder()
			.exchangeStrategies(ExchangeStrategies.builder()
				.codecs((codecs) -> codecs.defaultCodecs().maxInMemorySize(limit))
				.build());
		loadBalancer.ifAvailable((balancer) -> builder.filter(registeredServicesOnly(balancer)));
		return builder.build();
	}

	/**
	 * Hands the load balancer the {@code lb://} requests alone. It takes the host of
	 * whatever it is given for the name of a service, so the gateway's own address would
	 * be answered 503; and it keeps the scheme it is given unless the instance it picks
	 * names one of its own, which those of the simple discovery client or of Consul do
	 * not. Given {@code http}, it switches to {@code https} for a secure instance.
	 * @param balancer the load balancer filter
	 * @return the filter
	 */
	private static ExchangeFilterFunction registeredServicesOnly(ExchangeFilterFunction balancer) {
		return (request, next) -> {
			URI url = request.url();
			if (!"lb".equalsIgnoreCase(url.getScheme())) {
				return next.exchange(request);
			}
			// The scheme is swapped in the text: told the URL is encoded,
			// UriComponentsBuilder refuses characters java.net.URI allows bare, a bracket
			// in a query or an accent in a path.
			URI service = URI.create("http" + url.toString().substring(url.getScheme().length()));
			return balancer.filter(ClientRequest.from(request).url(service).build(), next);
		};
	}

	@Bean
	@ConditionalOnMissingBean(ApiToolSource.class)
	ContractCatalog gatewayMcpHubContractCatalog(ObjectProvider<RouteDefinitionLocator> locators,
			@Qualifier("gatewayMcpHubWebClient") WebClient gatewayMcpHubWebClient,
			@Value("${spring.cloud.gateway.server.webflux.hub-openapi.gateway-uri}") URI gatewayUri,
			McpHubProperties properties) {
		return new ContractCatalog(locators, gatewayMcpHubWebClient, gatewayUri, properties);
	}

	@Bean
	ApiToolInvoker gatewayMcpHubInvoker(@Qualifier("gatewayMcpHubWebClient") WebClient gatewayMcpHubWebClient,
			McpHubProperties properties) {
		return new ApiToolInvoker(gatewayMcpHubWebClient, properties.getTimeout(), properties.isConfirmWrites(),
				properties.getMaxResponseSize());
	}

	/**
	 * The registrar over the stateless server, the one the MCP plugin runs by default.
	 */
	@Configuration(proxyBeanMethods = false)
	@ConditionalOnBean(McpStatelessAsyncServer.class)
	static class StatelessRegistrarConfiguration {

		@Bean
		HubToolRegistrar gatewayMcpHubToolRegistrar(ApiToolSource source, ApiToolInvoker invoker,
				McpStatelessAsyncServer server) {
			return new HubToolRegistrar(source, invoker, HubToolRegistrar.ToolRegistry.of(server));
		}

	}

	/**
	 * The registrar over the stateful server of the streamable and SSE protocols.
	 */
	@Configuration(proxyBeanMethods = false)
	@ConditionalOnBean(McpAsyncServer.class)
	static class StatefulRegistrarConfiguration {

		@Bean
		HubToolRegistrar gatewayMcpHubToolRegistrar(ApiToolSource source, ApiToolInvoker invoker,
				McpAsyncServer server) {
			return new HubToolRegistrar(source, invoker, HubToolRegistrar.ToolRegistry.of(server));
		}

	}

}
