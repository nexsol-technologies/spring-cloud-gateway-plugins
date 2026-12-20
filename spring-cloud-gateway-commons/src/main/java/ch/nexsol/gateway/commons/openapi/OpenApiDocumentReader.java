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
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import io.swagger.v3.core.util.Json;
import io.swagger.v3.core.util.Json31;
import io.swagger.v3.core.util.ObjectMapperFactory;
import io.swagger.v3.core.util.Yaml;
import io.swagger.v3.oas.models.OpenAPI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.deser.DeserializationProblemHandler;
import tools.jackson.databind.deser.ValueInstantiator;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.util.ResourceUtils;
import org.springframework.util.StringUtils;

/**
 * Reads an OpenAPI 3 contract, in JSON or YAML, into the model of swagger-core.
 * <p>
 * What a {@code $ref} points at outside the contract is brought into it, the parameters
 * of an operation are written out, and those of a path are handed to each of its
 * operations. The other references between the components of the contract are kept.
 * <p>
 * Reading blocks: call it off the event loop.
 */
public final class OpenApiDocumentReader {

	private static final Logger LOG = LoggerFactory.getLogger(OpenApiDocumentReader.class);

	private static final HttpClient HTTP = HttpClient.newBuilder()
		.version(HttpClient.Version.HTTP_1_1)
		.followRedirects(HttpClient.Redirect.NORMAL)
		.build();

	static {
		// On the shared mappers rather than on one of this class: the deserializer of a
		// schema converts its content through Json.mapper() and Json31.mapper(), whatever
		// mapper the document is read with.
		ObjectMapperFactory.addCustomizer((builder, target) -> builder.addHandler(new InvalidFieldHandler()));
	}

	private OpenApiDocumentReader() {
	}

	/**
	 * Read the contract at a location.
	 * @param location an {@code http(s)}, {@code file:}, {@code jar:} or
	 * {@code classpath:} URL, or the path of a file or of a classpath resource
	 * @return the contract
	 * @throws OpenApiReadException when it cannot be read or is not an OpenAPI 3 document
	 */
	public static OpenAPI read(String location) {
		return document(contents(location), location);
	}

	/**
	 * Read a contract from its text. Its location being unknown, only the references to
	 * an {@code http(s)} URL are followed out of it.
	 * @param contents the text of the contract
	 * @return the contract
	 * @throws OpenApiReadException when it is not an OpenAPI 3 document
	 */
	public static OpenAPI parse(String contents) {
		return document(contents, null);
	}

	private static OpenAPI document(String contents, String location) {
		if (!(tree(contents) instanceof ObjectNode root) || !root.path("openapi").isValueNode()) {
			throw new OpenApiReadException("not an OpenAPI 3 document: it has no 'openapi' attribute");
		}
		new OpenApiReferenceResolver(root, location).resolve();
		completeServers(root, location);
		boolean openapi31 = root.path("openapi").asString().startsWith("3.1");
		ObjectMapper mapper = openapi31 ? Json31.mapper() : Json.mapper();
		try {
			return mapper.treeToValue(root, OpenAPI.class);
		}
		catch (JacksonException ex) {
			throw new OpenApiReadException("not an OpenAPI 3 document: " + ex.getOriginalMessage(), ex);
		}
	}

	static JsonNode tree(String contents) {
		ObjectMapper mapper = contents.stripLeading().startsWith("{") ? Json.mapper() : Yaml.mapper();
		try {
			return mapper.readTree(contents);
		}
		catch (JacksonException ex) {
			throw new OpenApiReadException("neither JSON nor YAML: " + ex.getOriginalMessage(), ex);
		}
	}

	private static void completeServers(ObjectNode root, String location) {
		if (!(root.get("servers") instanceof ArrayNode servers) || servers.isEmpty()) {
			root.putArray("servers").addObject().put("url", "/");
			return;
		}
		if (!isRemote(location)) {
			return;
		}
		for (JsonNode server : servers) {
			if (server instanceof ObjectNode object && object.path("url").isString()) {
				object.put("url", resolve(location, object.path("url").asString()));
			}
		}
	}

	private static String resolve(String location, String url) {
		try {
			return URI.create(location).resolve(url).toString();
		}
		catch (IllegalArgumentException ex) {
			// A templated URL is no URI.
			return url;
		}
	}

	static boolean isRemote(String location) {
		return location != null && (StringUtils.startsWithIgnoreCase(location, "http://")
				|| StringUtils.startsWithIgnoreCase(location, "https://"));
	}

	static String contents(String location) {
		try {
			return isRemote(location) ? get(location) : resource(location).getContentAsString(StandardCharsets.UTF_8);
		}
		catch (IOException | IllegalArgumentException ex) {
			throw new OpenApiReadException("unable to read '" + location + "': " + ex.getMessage(), ex);
		}
	}

	private static Resource resource(String location) throws IOException {
		if (location.startsWith(ResourceUtils.CLASSPATH_URL_PREFIX)) {
			return new ClassPathResource(location.substring(ResourceUtils.CLASSPATH_URL_PREFIX.length()));
		}
		if (ResourceUtils.isUrl(location)) {
			return new UrlResource(location);
		}
		return Files.exists(Path.of(location)) ? new FileSystemResource(location) : new ClassPathResource(location);
	}

	private static String get(String url) throws IOException {
		URI uri = URI.create(url.replace("{", "%7B").replace("}", "%7D").replace(" ", "%20"));
		HttpRequest request = HttpRequest.newBuilder(uri).header("Accept", "application/json, */*").build();
		try {
			HttpResponse<String> response = HTTP.send(request,
					HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
			if (response.statusCode() != 200) {
				throw new IOException("answered " + response.statusCode());
			}
			return response.body();
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IOException("interrupted", ex);
		}
	}

	/**
	 * Leaves out a field whose value is not what the specification says, where Jackson
	 * would refuse the whole contract for it.
	 */
	private static final class InvalidFieldHandler extends DeserializationProblemHandler {

		@Override
		public Object handleWeirdStringValue(DeserializationContext context, Class<?> type, String value,
				String message) {
			return leftOut(context.getParser(), type);
		}

		@Override
		public Object handleWeirdNumberValue(DeserializationContext context, Class<?> type, Number value,
				String message) {
			return leftOut(context.getParser(), type);
		}

		@Override
		public Object handleUnexpectedToken(DeserializationContext context, JavaType type, JsonToken token,
				JsonParser parser, String message) {
			parser.skipChildren();
			return leftOut(parser, type.getRawClass());
		}

		@Override
		public Object handleMissingInstantiator(DeserializationContext context, Class<?> type,
				ValueInstantiator instantiator, JsonParser parser, String message) {
			parser.skipChildren();
			return leftOut(parser, type);
		}

		private static Object leftOut(JsonParser parser, Class<?> type) {
			LOG.debug("A field of an OpenAPI contract is left out, not being a valid {}: {}", type.getSimpleName(),
					(parser != null) ? parser.streamReadContext().pathAsPointer() : "unknown location");
			return null;
		}

	}

}
