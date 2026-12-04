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

import java.net.URI;
import java.util.List;
import java.util.Map;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.parser.OpenAPIV3Parser;
import io.swagger.v3.parser.core.models.ParseOptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.LIST;

/**
 * The references of a contract, followed where its tools are built: the contract is read
 * the way the catalog reads it, its references to its own components left in place.
 */
class OperationToolsReferenceTests {

	private static final URI BASE = URI.create("http://gateway:8181/things");

	private static final Map<String, Object> STRING = Map.of("type", "string");

	private static final String BODY = """
			"requestBody":{"content":{"application/json":{"schema":{"$ref":"#/components/schemas/%s"}}}},""";

	@ParameterizedTest
	@ValueSource(strings = { "3.0.3", "3.1.0" })
	void followsTheReferencesToAParameterARequestBodyAndASchema(String version) {
		ApiTool tool = tool(version, """
				"parameters":[{"$ref":"#/components/parameters/Limit"}],
				"requestBody":{"$ref":"#/components/requestBodies/ThingBody"},""", """
				"parameters":{"Limit":{"name":"limit","in":"query","required":true,
				"description":"How many at most","schema":{"type":"integer"}}},
				"requestBodies":{"ThingBody":{"required":true,"description":"The thing",
				"content":{"application/json":{"schema":{"$ref":"#/components/schemas/Thing"}}}}},
				"schemas":{
				"Thing":{"type":"object","required":["name"],"properties":{
				"name":{"type":"string"},"owner":{"$ref":"#/components/schemas/Owner"}}},
				"Owner":{"type":"object","description":"Who owns it","properties":{"login":{"type":"string"}}}}""");
		assertThat(tool.tool().inputSchema()).containsEntry("required", List.of("limit", "body"));
		assertThat(argument(tool, "limit")).isEqualTo(Map.of("type", "integer", "description", "How many at most"));
		assertThat(argument(tool, "body")).isEqualTo(Map
			.of("type", "object", "description", "The thing", "required", List.of("name"), "properties", Map.of("name",
					STRING, "owner",
					Map.of("type", "object", "description", "Who owns it", "properties", Map.of("login", STRING)))));
		assertThat(tool.operation().parameters()).containsOnlyKeys("limit");
		assertThat(tool.operation().bodyArgument()).isEqualTo("body");
	}

	@ParameterizedTest
	@ValueSource(strings = { "3.0.3", "3.1.0" })
	void writesATypeThatHoldsItselfOnce(String version) {
		ApiTool tool = tool(version, BODY.formatted("Node"), """
				"schemas":{"Node":{"type":"object","properties":{
				"value":{"type":"string"},
				"next":{"$ref":"#/components/schemas/Node"},
				"children":{"type":"array","items":{"$ref":"#/components/schemas/Node"}}}}}""");
		assertThat(argument(tool, "body")).isEqualTo(Map.of("type", "object", "properties",
				Map.of("value", STRING, "next", Map.of(), "children", Map.of("type", "array", "items", Map.of()))));
	}

	@ParameterizedTest
	@ValueSource(strings = { "3.0.3", "3.1.0" })
	void writesATypeUsedTwiceSideBySideBothTimes(String version) {
		ApiTool tool = tool(version, BODY.formatted("Pair"), """
				"schemas":{
				"Pair":{"type":"object","properties":{
				"left":{"$ref":"#/components/schemas/Leaf"},"right":{"$ref":"#/components/schemas/Leaf"}}},
				"Leaf":{"type":"object","properties":{"value":{"type":"string"}}}}""");
		Map<String, Object> leaf = Map.of("type", "object", "properties", Map.of("value", STRING));
		assertThat(argument(tool, "body"))
			.isEqualTo(Map.of("type", "object", "properties", Map.of("left", leaf, "right", leaf)));
	}

	@ParameterizedTest
	@ValueSource(strings = { "3.0.3", "3.1.0" })
	void mergesWhatAComposedSchemaInherits(String version) {
		ApiTool tool = tool(version, BODY.formatted("Dog"), """
				"schemas":{
				"Animal":{"type":"object","required":["name"],"properties":{"name":{"type":"string"}}},
				"Dog":{"description":"A dog","allOf":[{"$ref":"#/components/schemas/Animal"},
				{"type":"object","required":["breed"],"properties":{"breed":{"type":"string"}}}]}}""");
		Map<String, Object> body = argument(tool, "body");
		assertThat(body).containsOnlyKeys("type", "description", "properties", "required")
			.containsEntry("type", "object")
			.containsEntry("description", "A dog")
			.containsEntry("properties", Map.of("name", STRING, "breed", STRING));
		assertThat(body.get("required")).asInstanceOf(LIST).containsExactlyInAnyOrder("name", "breed");
	}

	@Test
	void keepsTheDescriptionAnOpenApi31ReferenceCarries() {
		ApiTool tool = tool("3.1.0", BODY.formatted("Pair"), """
				"schemas":{
				"Pair":{"type":"object","properties":{
				"left":{"$ref":"#/components/schemas/Leaf","description":"The one on the left"},
				"right":{"$ref":"#/components/schemas/Leaf"}}},
				"Leaf":{"type":"string","description":"A leaf"}}""");
		assertThat(argument(tool, "body")).isEqualTo(Map.of("type", "object", "properties",
				Map.of("left", Map.of("type", "string", "description", "The one on the left"), "right",
						Map.of("type", "string", "description", "A leaf"))));
	}

	@Test
	void writesTheTypeOfAnOpenApi31Schema() {
		ApiTool tool = tool("3.1.0", """
				"parameters":[
				{"name":"tag","in":"query","schema":{"type":"string","maxLength":12}},
				{"name":"since","in":"query","schema":{"type":["string","null"]}}],""", "");
		assertThat(argument(tool, "tag")).isEqualTo(Map.of("type", "string", "maxLength", 12));
		assertThat(argument(tool, "since")).isEqualTo(Map.of("type", List.of("string", "null")));
	}

	@ParameterizedTest
	@ValueSource(strings = { "3.0.3", "3.1.0" })
	void leavesWhatAReferenceItCannotFollowPointsAtUntyped(String version) {
		ApiTool tool = tool(version, """
				"parameters":[{"$ref":"#/components/parameters/Missing"}],
				"requestBody":{"description":"The thing","content":{"application/json":{
				"schema":{"$ref":"#/components/schemas/Missing"}}}},""", "");
		assertThat(properties(tool)).containsOnlyKeys("body");
		assertThat(argument(tool, "body")).isEqualTo(Map.of("description", "The thing"));
		assertThat(tool.operation().parameters()).isEmpty();
	}

	private static ApiTool tool(String version, String operation, String components) {
		String contract = """
				{"openapi":"%s","info":{"title":"T","version":"1"},"paths":{"/things":{"post":{
				"operationId":"createThing",%s
				"responses":{"200":{"description":"ok"}}}}},"components":{%s}}""".formatted(version, operation,
				components);
		ParseOptions options = new ParseOptions();
		options.setResolve(true);
		OpenAPI read = new OpenAPIV3Parser().readContents(contract, null, options).getOpenAPI();
		return OperationTools.of("svc", read, BASE, true, false).get(0);
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> properties(ApiTool tool) {
		return (Map<String, Object>) tool.tool().inputSchema().get("properties");
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> argument(ApiTool tool, String name) {
		return (Map<String, Object>) properties(tool).get(name);
	}

}
