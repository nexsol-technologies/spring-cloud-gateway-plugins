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

package ch.nexsol.gateway.commons.openapi;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.SpecVersion;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.Parameter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;

import org.springframework.core.io.ClassPathResource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Tests for {@link OpenApiDocumentReader}.
 */
class OpenApiDocumentReaderTests {

	private static final String HEADER = "openapi: 3.0.3\ninfo: {title: t, version: '1'}\n";

	@TempDir
	Path directory;

	private DisposableServer server;

	@BeforeEach
	void serve() {
		this.server = HttpServer.create()
			.port(0)
			.route((routes) -> routes
				.get("/docs/contract.yaml",
						(request, response) -> response.sendString(Mono.just(resource("referring.yaml"))))
				.get("/docs/common.yaml",
						(request, response) -> response.sendString(Mono.just(resource("common.yaml"))))
				.get("/moved.yaml", (request, response) -> response.sendRedirect("/docs/contract.yaml"))
				.get("/local.yaml", (request, response) -> response.sendString(Mono.just(referringTo(secret())))))
			.bindNow();
	}

	@AfterEach
	void stop() {
		this.server.disposeNow();
	}

	@Test
	void readsJsonAndYaml() {
		OpenAPI yaml = OpenApiDocumentReader.parse(HEADER + "paths: {/a: {get: {operationId: readA}}}");
		OpenAPI json = OpenApiDocumentReader
			.parse("{\"openapi\": \"3.0.3\", \"paths\": {\"/a\": {\"get\": {\"operationId\": \"readA\"}}}}");
		assertThat(yaml.getPaths().get("/a").getGet().getOperationId()).isEqualTo("readA");
		assertThat(json.getPaths().get("/a").getGet().getOperationId()).isEqualTo("readA");
	}

	@Test
	void readsAnOpenapi31ContractWithItsOwnKeywords() {
		OpenAPI contract = OpenApiDocumentReader
			.parse("openapi: 3.1.0\ncomponents: {schemas: {A: {type: [string, 'null'], const: x}}}");
		Schema<?> schema = contract.getComponents().getSchemas().get("A");
		assertThat(schema.getSpecVersion()).isEqualTo(SpecVersion.V31);
		assertThat(schema.getTypes()).containsExactlyInAnyOrder("string", "null");
		assertThat(schema.getConst()).isEqualTo("x");
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "[]", "{\"a\": ", "<html><body>nope</body></html>", "swagger: '2.0'\npaths: {}",
			"info: {title: t}\npaths: {}" })
	void refusesWhatIsNotAnOpenapi3Document(String contents) {
		assertThatExceptionOfType(OpenApiReadException.class).isThrownBy(() -> OpenApiDocumentReader.parse(contents));
	}

	@Test
	void refusesALocationThatCannotBeRead() {
		assertThatExceptionOfType(OpenApiReadException.class).isThrownBy(() -> OpenApiDocumentReader.read(url("/nope")))
			.withMessageContaining("404");
		assertThatExceptionOfType(OpenApiReadException.class)
			.isThrownBy(() -> OpenApiDocumentReader.read(this.directory.resolve("nope.yaml").toString()));
	}

	@Test
	void handsTheParametersOfAPathToItsOperations() {
		OpenAPI contract = OpenApiDocumentReader.parse(resource("shared-parameters.yaml"));
		List<Parameter> read = contract.getPaths().get("/a/{id}").getGet().getParameters();
		assertThat(read).extracting(Parameter::getName).containsExactly("id", "q");
		assertThat(read.get(1).getRequired()).isTrue();
		assertThat(contract.getPaths().get("/a/{id}").getDelete().getParameters()).extracting(Parameter::getName)
			.containsExactly("id", "q");
	}

	@Test
	void setsTheExplodeTheStyleImplies() {
		Operation operation = operation("parameters: [{name: form, in: query}, "
				+ "{name: piped, in: query, style: pipeDelimited}, {name: header, in: header}, "
				+ "{name: declared, in: query, explode: false}]");
		assertThat(operation.getParameters()).extracting(Parameter::getExplode)
			.containsExactly(true, false, false, false);
	}

	@Test
	void keepsAnOperationDeclaredPublicApartFromOneSayingNothing() {
		assertThat(operation("security: []").getSecurity()).isEmpty();
		assertThat(operation("operationId: a").getSecurity()).isNull();
	}

	// Read as an empty list, any of these would have the operation served without
	// credentials.
	@ParameterizedTest
	@ValueSource(strings = { "security: ''", "security: {}", "security: none", "security: null" })
	void doesNotTakeAnInvalidSecurityForAPublicOperation(String security) {
		assertThat(operation(security).getSecurity()).isNull();
	}

	@Test
	void leavesOutAnInvalidFieldRatherThanTheContract() {
		Operation operation = operation(
				"operationId: a, deprecated: maybe, tags: one, " + "parameters: [{name: nowhere, in: nowhere}, "
						+ "{name: q, in: query, schema: {type: string, minLength: many, required: true}}]");
		assertThat(operation.getOperationId()).isEqualTo("a");
		assertThat(operation.getDeprecated()).isNull();
		assertThat(operation.getParameters()).extracting(Parameter::getName).containsExactly("q");
		assertThat(operation.getParameters().get(0).getSchema().getMinLength()).isNull();
	}

	@Test
	void followsTheReferencesOfAContractReadByUrl() {
		assertThatReferencesAreFollowed(OpenApiDocumentReader.read(url("/docs/contract.yaml")));
	}

	@Test
	void followsTheReferencesOfAContractReadFromAFile() throws IOException {
		Path contract = new ClassPathResource("openapi/referring.yaml").getFile().toPath();
		assertThatReferencesAreFollowed(OpenApiDocumentReader.read(contract.toString()));
		assertThatReferencesAreFollowed(OpenApiDocumentReader.read(contract.toUri().toString()));
	}

	@Test
	void followsTheReferencesOfAContractReadFromTheClasspath() {
		assertThatReferencesAreFollowed(OpenApiDocumentReader.read("classpath:openapi/referring.yaml"));
		assertThatReferencesAreFollowed(OpenApiDocumentReader.read("openapi/referring.yaml"));
	}

	@Test
	void followsTheRedirectOfAContract() {
		assertThat(OpenApiDocumentReader.read(url("/moved.yaml")).getPaths()).containsKey("/trees");
	}

	@Test
	void resolvesARelativeServerAgainstTheUrlOfTheContract() {
		assertThat(OpenApiDocumentReader.read(url("/docs/contract.yaml")).getServers().get(0).getUrl())
			.isEqualTo(url("/api/v2"));
		assertThat(OpenApiDocumentReader.parse(resource("referring.yaml")).getServers().get(0).getUrl())
			.isEqualTo("/api/v2");
		assertThat(OpenApiDocumentReader.parse(HEADER).getServers().get(0).getUrl()).isEqualTo("/");
	}

	@Test
	void keepsAReferenceThatCannotBeFollowed() {
		OpenAPI contract = OpenApiDocumentReader.parse(referringTo(url("/nope.yaml") + "#/Pet"));
		assertThat(schemaOf(contract).get$ref()).isEqualTo(url("/nope.yaml") + "#/Pet");
	}

	@Test
	void doesNotReadAFileForAContractThatIsNotOne() throws IOException {
		Files.writeString(this.directory.resolve("secret.yaml"), "{type: string, description: secret}");
		assertThat(schemaOf(OpenApiDocumentReader.parse(referringTo(secret()))).get$ref()).isEqualTo(secret());
		assertThat(schemaOf(OpenApiDocumentReader.read(url("/local.yaml"))).get$ref()).isEqualTo(secret());
	}

	private static void assertThatReferencesAreFollowed(OpenAPI contract) {
		Operation operation = contract.getPaths().get("/trees").getGet();
		assertThat(operation.getParameters()).singleElement().satisfies((parameter) -> {
			assertThat(parameter.getName()).isEqualTo("page");
			assertThat(parameter.getSchema().get$ref()).isEqualTo("#/components/schemas/Num");
		});
		// The contract has a Tree of its own, which is another schema.
		assertThat(schemaOf(contract).get$ref()).isEqualTo("#/components/schemas/Tree_1");
		assertThat(contract.getComponents().getSchemas()).containsOnlyKeys("Tree", "Tree_1", "Num");
		Schema<?> imported = contract.getComponents().getSchemas().get("Tree_1");
		assertThat(imported.getProperties().get("next").get$ref()).isEqualTo("#/components/schemas/Tree_1");
		assertThat(imported.getProperties().get("value").get$ref()).isEqualTo("#/components/schemas/Num");
	}

	private static Schema<?> schemaOf(OpenAPI contract) {
		return contract.getPaths()
			.values()
			.iterator()
			.next()
			.getGet()
			.getResponses()
			.get("200")
			.getContent()
			.get("application/json")
			.getSchema();
	}

	private static Operation operation(String yaml) {
		return OpenApiDocumentReader.parse(HEADER + "paths: {/a: {get: {" + yaml + "}}}").getPaths().get("/a").getGet();
	}

	private static String referringTo(String reference) {
		return HEADER + "paths: {/a: {get: {responses: {'200': {description: ok, content: {application/json: "
				+ "{schema: {$ref: '" + reference + "'}}}}}}}}";
	}

	private static String resource(String name) {
		try {
			return new ClassPathResource("openapi/" + name).getContentAsString(StandardCharsets.UTF_8);
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	private String secret() {
		return this.directory.resolve("secret.yaml").toUri().toString();
	}

	private String url(String path) {
		return "http://localhost:" + this.server.port() + path;
	}

}
