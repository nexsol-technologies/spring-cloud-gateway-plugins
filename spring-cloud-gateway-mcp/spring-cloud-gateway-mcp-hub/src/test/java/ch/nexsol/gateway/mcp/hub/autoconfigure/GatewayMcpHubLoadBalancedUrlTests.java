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
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import ch.nexsol.gateway.openapi.HubOpenapiProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;

import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ReactiveWebApplicationContextRunner;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.loadbalancer.DefaultResponse;
import org.springframework.cloud.client.loadbalancer.LoadBalancerProperties;
import org.springframework.cloud.client.loadbalancer.Response;
import org.springframework.cloud.client.loadbalancer.reactive.ReactiveLoadBalancer;
import org.springframework.cloud.client.loadbalancer.reactive.ReactorLoadBalancerExchangeFilterFunction;
import org.springframework.web.reactive.function.client.WebClient;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reads, through the client of the hub and a load balancer, the URLs a contract may be
 * registered under: the service must be asked for exactly what the route names.
 */
class GatewayMcpHubLoadBalancedUrlTests {

	// Answers every request with the path and query it was asked for. Netty reads the
	// request line one byte to a character, and the client sends a character it was given
	// unencoded as UTF-8: the bytes are put back together here.
	private final DisposableServer server = HttpServer.create()
		.host("localhost")
		.port(0)
		.handle((request, response) -> response.sendString(
				Mono.just(new String(request.uri().getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8))))
		.bindNow();

	private final ReactiveWebApplicationContextRunner runner = new ReactiveWebApplicationContextRunner()
		.withConfiguration(AutoConfigurations.of(GatewayMcpHubAutoConfiguration.class))
		.withBean(HubOpenapiProperties.class, HubOpenapiProperties::new)
		.withBean(ReactorLoadBalancerExchangeFilterFunction.class,
				() -> new ReactorLoadBalancerExchangeFilterFunction(registry(this.server.port()), List.of()))
		.withPropertyValues("spring.cloud.gateway.server.webflux.mcp.hub.enabled=true",
				"spring.cloud.gateway.server.webflux.hub-openapi.enabled=true",
				"spring.cloud.gateway.server.webflux.hub-openapi.gateway-uri=http://localhost:" + this.server.port(),
				"spring.ai.mcp.server.protocol=STATELESS", "spring.ai.mcp.server.type=ASYNC");

	@AfterEach
	void stopTheServer() {
		this.server.disposeNow();
	}

	@Test
	void asksTheServiceForAQueryHoldingBrackets() {
		assertThat(asked("lb://petstore/v3/api-docs?filter[x]=1")).isEqualTo("/v3/api-docs?filter[x]=1");
	}

	@Test
	void asksTheServiceForAPathHoldingAnAccent() {
		assertThat(asked("lb://petstore/docs/café.json")).isEqualTo("/docs/café.json");
	}

	@Test
	void leavesAnEncodedCharacterAsItIs() {
		assertThat(asked("lb://petstore/v3/api-docs?group=a%20b%2Fc")).isEqualTo("/v3/api-docs?group=a%20b%2Fc");
	}

	private String asked(String url) {
		String[] asked = new String[1];
		this.runner.run((context) -> asked[0] = context.getBean("gatewayMcpHubWebClient", WebClient.class)
			.get()
			.uri(URI.create(url))
			.retrieve()
			.bodyToMono(String.class)
			.block());
		return asked[0];
	}

	private static ReactiveLoadBalancer.Factory<ServiceInstance> registry(int port) {
		ServiceInstance petstore = new DefaultServiceInstance("petstore-1", "petstore", "localhost", port, false);
		return new ReactiveLoadBalancer.Factory<>() {
			@Override
			public LoadBalancerProperties getProperties(String serviceId) {
				return new LoadBalancerProperties();
			}

			@Override
			public ReactiveLoadBalancer<ServiceInstance> getInstance(String serviceId) {
				return (request) -> Mono.<Response<ServiceInstance>>just(new DefaultResponse(petstore));
			}

			@Override
			public <X> Map<String, X> getInstances(String name, Class<X> type) {
				return Map.of();
			}

			@Override
			public <X> X getInstance(String name, Class<?> clazz, Class<?>... generics) {
				return null;
			}
		};
	}

}
