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

package ch.nexsol.gateway.mcp.hub;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.cloud.gateway.route.RouteDefinitionLocator;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * An OpenAPI 3.1 contract whose types hold themselves: a type with a property of its own
 * type, and two types holding each other. The parser asked to inline every reference
 * fails on it, and what it returns then repeats each type at every depth.
 */
@ExtendWith(OutputCaptureExtension.class)
class ContractCatalogRecursiveContractTests {

	private static final URI GATEWAY = URI.create("http://gateway:8181");

	private static final Map<String, Object> STRING = Map.of("type", "string");

	@Test
	@SuppressWarnings("unchecked")
	void writesATypeThatHoldsItselfOnceInTheToolsOfTheContract(CapturedOutput output) throws IOException {
		String contract = new ClassPathResource("openapi/recursive-types.yaml")
			.getContentAsString(StandardCharsets.UTF_8);
		WebClient client = WebClient.builder()
			.exchangeFunction((request) -> Mono.just(ClientResponse.create(HttpStatus.OK)
				.header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
				.body(contract)
				.build()))
			.build();
		RouteDefinitionLocator locator = () -> Flux.just(ContractCatalogTests.documentationRoute("types", "/types"));
		StaticListableBeanFactory beanFactory = new StaticListableBeanFactory();
		beanFactory.addBean("locator", locator);
		McpHubProperties properties = new McpHubProperties();
		properties.setWriteEnabled(true);
		ContractCatalog catalog = new ContractCatalog(beanFactory.getBeanProvider(RouteDefinitionLocator.class), client,
				GATEWAY, properties);
		StepVerifier.create(catalog.catalog()).assertNext((read) -> {
			assertThat(read.unreadServices()).isEmpty();
			List<ApiTool> tools = read.tools();
			assertThat(tools).extracting((tool) -> tool.tool().name())
				.containsExactly("types__replace_field", "types__list_types", "types__create_type");
			// The type of a field is written, and stops at the two types already being
			// written above it.
			Map<String, Object> dataTypeOfAField = Map.of("type", "object", "description", "The type of the field",
					"required", List.of("name"), "properties", Map.of("name", STRING, "fields",
							Map.of("type", "array", "items", Map.of()), "valueType", Map.of()));
			assertThat(body(tools.get(0))).isEqualTo(Map.of("type", "object", "properties",
					Map.of("objectProps", Map.of("type", "object"), "type", dataTypeOfAField, "name", STRING)));
			Map<String, Object> fieldOfADataType = Map.of("type", "object", "properties", Map.of("objectProps",
					Map.of("type", "object"), "type", Map.of("description", "The type of the field"), "name", STRING));
			assertThat(body(tools.get(2)))
				.isEqualTo(Map.of("type", "object", "required", List.of("name"), "properties", Map.of("name", STRING,
						"fields", Map.of("type", "array", "items", fieldOfADataType), "valueType", Map.of())));
		}).verifyComplete();
		assertThat(output).doesNotContain("Error resolving schema").doesNotContain("Document nesting depth");
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> body(ApiTool tool) {
		return (Map<String, Object>) ((Map<String, Object>) tool.tool().inputSchema().get("properties")).get("body");
	}

}
