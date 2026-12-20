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

import ch.nexsol.gateway.mcp.hub.HubToolRegistrar;
import ch.nexsol.gateway.mcp.server.autoconfigure.GatewayMcpAutoConfiguration;
import ch.nexsol.gateway.openapi.HubOpenapiProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;

import org.springframework.ai.mcp.server.common.autoconfigure.McpServerJsonMapperAutoConfiguration;
import org.springframework.ai.mcp.server.common.autoconfigure.McpServerStatelessAutoConfiguration;
import org.springframework.ai.mcp.server.common.autoconfigure.annotations.McpServerAnnotationScannerAutoConfiguration;
import org.springframework.ai.mcp.server.common.autoconfigure.annotations.StatelessServerSpecificationFactoryAutoConfiguration;
import org.springframework.ai.mcp.server.webflux.autoconfigure.McpServerStatelessWebFluxAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.assertj.AssertableReactiveWebApplicationContext;
import org.springframework.boot.test.context.runner.ReactiveWebApplicationContextRunner;
import org.springframework.boot.webflux.autoconfigure.HttpHandlerAutoConfiguration;
import org.springframework.boot.webflux.autoconfigure.WebFluxAutoConfiguration;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.loadbalancer.DefaultResponse;
import org.springframework.cloud.client.loadbalancer.EmptyResponse;
import org.springframework.cloud.client.loadbalancer.LoadBalancerProperties;
import org.springframework.cloud.client.loadbalancer.Response;
import org.springframework.cloud.client.loadbalancer.reactive.ReactiveLoadBalancer;
import org.springframework.cloud.client.loadbalancer.reactive.ReactorLoadBalancerExchangeFilterFunction;
import org.springframework.cloud.gateway.filter.FilterDefinition;
import org.springframework.cloud.gateway.handler.predicate.PredicateDefinition;
import org.springframework.cloud.gateway.route.RouteDefinition;
import org.springframework.cloud.gateway.route.RouteDefinitionLocator;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.client.WebClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;

/**
 * Drives the bridge with the load balancer an application with a service registry has,
 * the client of the hub left as the auto-configuration builds it. The service is
 * registered under {@code lb://}, as the discovery locator registers it, and its
 * instances name no scheme, as those of the simple discovery client and of Consul do; the
 * tools are called at the address of the gateway, which is no service.
 */
class GatewayMcpHubLoadBalancerTests {

	private static final String PETSTORE = """
			{"openapi":"3.0.3","info":{"title":"Petstore","version":"1"},"paths":{"/pets":{"get":{
			"operationId":"listPets","summary":"List the pets","parameters":[{"name":"limit","in":"query",
			"schema":{"type":"integer"}}],"responses":{"200":{"description":"ok"}}}}}}""";

	private static final String TOOLS_LIST = """
			{"jsonrpc":"2.0","id":1,"method":"tools/list"}""";

	private static final String CALL_LIST_PETS = """
			{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"petstore__list_pets","arguments":{"limit":3}}}""";

	// The service and the gateway in one server: the contract under the service, the
	// operation under the prefix the gateway serves the service at. Under /echo it
	// answers
	// the path and query it was asked for: Netty reads the request line one byte to a
	// character, and the client sends a character it was given unencoded as UTF-8, so the
	// bytes are put back together.
	private final DisposableServer server = HttpServer.create()
		.host("localhost")
		.port(0)
		.route((routes) -> routes
			.get("/v3/api-docs",
					(request, response) -> response.header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
						.sendString(Mono.just(PETSTORE)))
			.get("/petstore/pets",
					(request, response) -> response.header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
						.sendString(Mono.just("[{\"name\":\"Rex\"}]")))
			.get("/echo/{file}",
					(request, response) -> response.sendString(Mono.just(
							new String(request.uri().getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8)))))
		.bindNow();

	private final ReactiveWebApplicationContextRunner runner = new ReactiveWebApplicationContextRunner()
		.withConfiguration(AutoConfigurations.of(HttpHandlerAutoConfiguration.class, WebFluxAutoConfiguration.class,
				McpServerJsonMapperAutoConfiguration.class, McpServerStatelessAutoConfiguration.class,
				McpServerStatelessWebFluxAutoConfiguration.class, McpServerAnnotationScannerAutoConfiguration.class,
				StatelessServerSpecificationFactoryAutoConfiguration.class, GatewayMcpAutoConfiguration.class,
				GatewayMcpHubTransportAutoConfiguration.class, GatewayMcpHubAutoConfiguration.class))
		.withBean(HubOpenapiProperties.class, HubOpenapiProperties::new)
		.withBean("petstoreDocumentation", RouteDefinitionLocator.class, GatewayMcpHubLoadBalancerTests::documentation)
		.withBean(ReactorLoadBalancerExchangeFilterFunction.class,
				() -> new ReactorLoadBalancerExchangeFilterFunction(registry(this.server.port()), List.of()))
		.withPropertyValues("spring.cloud.gateway.server.webflux.mcp.enabled=true",
				"spring.cloud.gateway.server.webflux.mcp.hub.enabled=true",
				"spring.cloud.gateway.server.webflux.hub-openapi.enabled=true",
				"spring.cloud.gateway.server.webflux.hub-openapi.gateway-uri=http://localhost:" + this.server.port(),
				"spring.ai.mcp.server.protocol=STATELESS", "spring.ai.mcp.server.type=ASYNC");

	@AfterEach
	void stopTheServer() {
		this.server.disposeNow();
	}

	@Test
	void readsTheContractOfARegisteredServiceThroughTheLoadBalancer() {
		this.runner.run((context) -> {
			context.getBean(HubToolRegistrar.class).sync().block();
			call(context, TOOLS_LIST).expectStatus()
				.isOk()
				.expectBody()
				.jsonPath("$.result.tools[?(@.name=='petstore__list_pets')]")
				.exists();
		});
	}

	@Test
	void callsAToolAtTheGatewayWithoutTheLoadBalancer() {
		this.runner.run((context) -> {
			context.getBean(HubToolRegistrar.class).sync().block();
			call(context, CALL_LIST_PETS).expectStatus()
				.isOk()
				.expectBody()
				.jsonPath("$.result.content[0].text")
				.value(containsString("Rex"))
				.jsonPath("$.result.isError")
				.isEqualTo(false);
		});
	}

	@Test
	void asksTheServiceForAQueryHoldingBrackets() {
		assertThat(asked("lb://petstore/echo/docs?filter[x]=1")).isEqualTo("/echo/docs?filter[x]=1");
	}

	@Test
	void asksTheServiceForAPathHoldingAnAccent() {
		assertThat(asked("lb://petstore/echo/café.json")).isEqualTo("/echo/café.json");
	}

	@Test
	void leavesAnEncodedCharacterAsItIs() {
		assertThat(asked("lb://petstore/echo/docs?group=a%20b%2Fc")).isEqualTo("/echo/docs?group=a%20b%2Fc");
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

	private static WebTestClient.ResponseSpec call(AssertableReactiveWebApplicationContext context, String body) {
		return WebTestClient.bindToApplicationContext(context)
			.build()
			.post()
			.uri("/mcp")
			.contentType(MediaType.APPLICATION_JSON)
			.accept(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM)
			.bodyValue(body)
			.exchange();
	}

	private static RouteDefinitionLocator documentation() {
		RouteDefinition route = new RouteDefinition();
		route.setId("openapi-docs-discovery-petstore");
		route.setUri(URI.create("lb://petstore"));
		route.setMetadata(Map.of("name", "petstore"));
		route.setPredicates(List.of(new PredicateDefinition("Path=/v3/api-docs/petstore")));
		route.setFilters(List.of(new FilterDefinition("RewritePath=/v3/api-docs/petstore, /v3/api-docs"),
				new FilterDefinition("OpenapiModifyResponseBody=/petstore")));
		return () -> Flux.just(route);
	}

	/**
	 * A registry holding 'petstore' alone, as the load balancer of an application sees
	 * it: any other name, a host name included, has no instance.
	 */
	private static ReactiveLoadBalancer.Factory<ServiceInstance> registry(int port) {
		ServiceInstance petstore = new DefaultServiceInstance("petstore-1", "petstore", "localhost", port, false);
		return new ReactiveLoadBalancer.Factory<>() {
			@Override
			public LoadBalancerProperties getProperties(String serviceId) {
				return new LoadBalancerProperties();
			}

			@Override
			public ReactiveLoadBalancer<ServiceInstance> getInstance(String serviceId) {
				return (request) -> Mono.<Response<ServiceInstance>>just(
						"petstore".equals(serviceId) ? new DefaultResponse(petstore) : new EmptyResponse());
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
