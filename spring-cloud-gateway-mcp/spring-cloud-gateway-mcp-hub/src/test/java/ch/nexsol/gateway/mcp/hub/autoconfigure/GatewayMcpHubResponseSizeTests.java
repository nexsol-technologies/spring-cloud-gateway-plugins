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

import java.time.Duration;
import java.util.Map;

import ch.nexsol.gateway.mcp.hub.ApiOperation;
import ch.nexsol.gateway.mcp.hub.ApiToolInvoker;
import ch.nexsol.gateway.openapi.HubOpenapiProperties;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import io.swagger.v3.oas.models.PathItem;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;

import org.springframework.ai.mcp.server.common.autoconfigure.McpServerAutoConfiguration;
import org.springframework.ai.mcp.server.common.autoconfigure.McpServerJsonMapperAutoConfiguration;
import org.springframework.ai.mcp.server.common.autoconfigure.McpServerStatelessAutoConfiguration;
import org.springframework.ai.mcp.server.webflux.autoconfigure.McpServerStatelessWebFluxAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.test.context.runner.ReactiveWebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.WebClient;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests that the body of a tool call is held to {@code max-response-size}, while the
 * contracts, read with the same client, keep the size the hub allows a contract.
 */
class GatewayMcpHubResponseSizeTests {

	private static final int KB = 1024;

	private final ReactiveWebApplicationContextRunner runner = new ReactiveWebApplicationContextRunner()
		.withConfiguration(AutoConfigurations.of(ConfigurationPropertiesAutoConfiguration.class,
				McpServerJsonMapperAutoConfiguration.class, McpServerStatelessAutoConfiguration.class,
				McpServerStatelessWebFluxAutoConfiguration.class, McpServerAutoConfiguration.class,
				GatewayMcpHubTransportAutoConfiguration.class, GatewayMcpHubAutoConfiguration.class))
		.withUserConfiguration(HubProperties.class)
		.withPropertyValues("spring.cloud.gateway.server.webflux.mcp.hub.enabled=true",
				"spring.cloud.gateway.server.webflux.hub-openapi.enabled=true",
				"spring.cloud.gateway.server.webflux.hub-openapi.gateway-uri=http://gateway:8181",
				"spring.ai.mcp.server.protocol=STATELESS", "spring.ai.mcp.server.type=ASYNC");

	private DisposableServer server;

	@BeforeEach
	void startServer() {
		this.server = HttpServer.create()
			.port(0)
			.route((routes) -> routes.get("/{size}",
					(request, response) -> response.header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
						.sendString(Mono.just(body(Integer.parseInt(request.param("size")))))))
			.bindNow();
	}

	@AfterEach
	void stopServer() {
		this.server.disposeNow();
	}

	@Test
	void refusesAToolAnswerLargerThanTheDefaultMaxResponseSize() {
		this.runner.run((context) -> {
			CallToolResult result = call(context.getBean(ApiToolInvoker.class), 300 * KB);

			assertThat(result.isError()).isTrue();
			assertThat(text(result)).contains("spring.cloud.gateway.server.webflux.mcp.hub.max-response-size");
		});
	}

	@Test
	void refusesAToolAnswerLargerThanAConfiguredMaxResponseSize() {
		this.runner.withPropertyValues("spring.cloud.gateway.server.webflux.mcp.hub.max-response-size=16KB")
			.run((context) -> {
				CallToolResult result = call(context.getBean(ApiToolInvoker.class), 17 * KB);

				assertThat(result.isError()).isTrue();
				assertThat(text(result)).contains("max-response-size");
			});
	}

	@Test
	void handsBackAToolAnswerWithinMaxResponseSize() {
		this.runner.withPropertyValues("spring.cloud.gateway.server.webflux.mcp.hub.max-response-size=512KB")
			.run((context) -> {
				CallToolResult result = call(context.getBean(ApiToolInvoker.class), 300 * KB);

				assertThat(result.isError()).isFalse();
				assertThat(text(result)).hasSize(300 * KB);
			});
	}

	@Test
	void aMaxResponseSizeBeyondTwoGigabytesDoesNotRefuseEverything() {
		this.runner.withPropertyValues("spring.cloud.gateway.server.webflux.mcp.hub.max-response-size=4GB")
			.run((context) -> {
				CallToolResult result = call(context.getBean(ApiToolInvoker.class), KB);

				assertThat(result.isError()).isFalse();
				assertThat(text(result)).hasSize(KB);
			});
	}

	@Test
	void readsAContractUpToTheSizeTheHubAllows() {
		this.runner.run((context) -> {
			WebClient client = context.getBean("gatewayMcpHubWebClient", WebClient.class);

			String contract = client.get()
				.uri(url(1024 * KB))
				.retrieve()
				.bodyToMono(String.class)
				.block(Duration.ofSeconds(10));

			assertThat(contract).hasSize(1024 * KB);
		});
	}

	private CallToolResult call(ApiToolInvoker invoker, int size) {
		ApiOperation operation = new ApiOperation("big", PathItem.HttpMethod.GET, url(size), Map.of(), null);
		return invoker.call(operation, Map.of(), McpTransportContext.EMPTY).block(Duration.ofSeconds(10));
	}

	private String url(int size) {
		return "http://localhost:" + this.server.port() + "/" + size;
	}

	private static String body(int size) {
		return "\"" + "x".repeat(size - 2) + "\"";
	}

	private static String text(CallToolResult result) {
		return ((TextContent) result.content().get(0)).text();
	}

	@Configuration(proxyBeanMethods = false)
	static class HubProperties {

		@Bean
		HubOpenapiProperties hubOpenapiProperties() {
			return new HubOpenapiProperties();
		}

	}

}
