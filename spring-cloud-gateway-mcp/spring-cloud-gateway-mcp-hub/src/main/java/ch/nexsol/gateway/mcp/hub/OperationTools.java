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

import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import io.modelcontextprotocol.spec.McpSchema.Tool;
import io.modelcontextprotocol.spec.McpSchema.ToolAnnotations;
import io.swagger.v3.core.util.Json;
import io.swagger.v3.core.util.Json31;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.SpecVersion;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.parameters.RequestBody;

import org.springframework.util.StringUtils;

/**
 * Turns the operations of a contract into MCP tools: one tool per operation, named after
 * the service and the operation, taking the parameters and the body of the operation as
 * its arguments.
 * <p>
 * The input schema is rebuilt from the contract rather than copied: a contract carries
 * OpenAPI 3.0 keywords ({@code nullable}, a boolean {@code exclusiveMinimum}) and
 * annotations that are not JSON Schema 2020-12, and the server refuses a tool whose
 * schema is not. Only the keywords a client needs to build a call are kept.
 */
public final class OperationTools {

	static final String BODY = "body";

	static final String CONFIRM = "confirm";

	static final int MAX_NAME_LENGTH = 64;

	private static final int MAX_DEPTH = 8;

	private static final Pattern NOT_A_NAME_CHARACTER = Pattern.compile("[^a-z0-9_-]+");

	private static final Pattern PATH_VARIABLE = Pattern.compile("\\{[^/}]+}");

	private static final Set<String> IGNORED_HEADERS = Set.of("accept", "content-type", "authorization");

	private static final Set<String> KEPT = Set.of("type", "description", "enum", "format", "default", "minimum",
			"maximum", "minLength", "maxLength", "pattern", "minItems", "maxItems");

	private OperationTools() {
	}

	/**
	 * The tools of a contract.
	 * @param service the service the contract documents, which prefixes every tool name
	 * @param contract the contract, the references to its own components resolved or not
	 * @param base the URL the operations are served under through the gateway
	 * @param writeEnabled whether the operations that change state become tools too
	 * @param confirmWrites whether those take a {@code confirm} argument the call must
	 * carry
	 * @return the tools, in contract order
	 */
	public static List<ApiTool> of(String service, OpenAPI contract, URI base, boolean writeEnabled,
			boolean confirmWrites) {
		List<ApiTool> tools = new ArrayList<>();
		if (contract.getPaths() == null) {
			return tools;
		}
		Set<String> names = new HashSet<>();
		Components components = (contract.getComponents() != null) ? contract.getComponents() : new Components();
		contract.getPaths().forEach((path, item) -> item.readOperationsMap().forEach((method, operation) -> {
			if (writeEnabled || isReadOnly(method)) {
				tools.add(tool(service, method, path, operation, base, names, confirmWrites, components));
			}
		}));
		return tools;
	}

	private static ApiTool tool(String service, PathItem.HttpMethod method, String path, Operation operation, URI base,
			Set<String> taken, boolean confirmWrites, Components components) {
		Map<String, Object> properties = new LinkedHashMap<>();
		List<String> required = new ArrayList<>();
		Map<String, ApiOperation.Location> locations = new LinkedHashMap<>();
		for (Parameter declared : (operation.getParameters() != null) ? operation.getParameters()
				: List.<Parameter>of()) {
			Parameter parameter = referenced(declared.get$ref(), "parameters", components.getParameters(), declared);
			ApiOperation.Location location = location(parameter.getIn());
			if (location == null || !StringUtils.hasText(parameter.getName())) {
				continue;
			}
			// OpenAPI has a contract's definition of these three ignored. As an argument,
			// Authorization would also join the caller's own in the request.
			if (location == ApiOperation.Location.HEADER
					&& IGNORED_HEADERS.contains(parameter.getName().toLowerCase(Locale.ROOT))) {
				continue;
			}
			locations.put(parameter.getName(), location);
			properties.put(parameter.getName(),
					schema(parameter.getSchema(), parameter.getDescription(), 0, components, new HashSet<>()));
			if (Boolean.TRUE.equals(parameter.getRequired()) || location == ApiOperation.Location.PATH) {
				required.add(parameter.getName());
			}
		}
		String bodyArgument = null;
		RequestBody body = operation.getRequestBody();
		if (body != null) {
			body = referenced(body.get$ref(), "requestBodies", components.getRequestBodies(), body);
		}
		Schema<?> bodySchema = jsonBody(body);
		if (bodySchema != null) {
			bodyArgument = locations.containsKey(BODY) ? "request_" + BODY : BODY;
			properties.put(bodyArgument, schema(bodySchema, body.getDescription(), 0, components, new HashSet<>()));
			if (Boolean.TRUE.equals(body.getRequired())) {
				required.add(bodyArgument);
			}
		}
		if (confirmWrites && !isReadOnly(method)) {
			properties.put(CONFIRM, Map.of("type", "boolean", "description",
					"true to make the call; without it the call is described and not made"));
		}
		Map<String, Object> inputSchema = new LinkedHashMap<>();
		inputSchema.put("type", "object");
		inputSchema.put("properties", properties);
		if (!required.isEmpty()) {
			inputSchema.put("required", required);
		}
		String name = uniqueName(service, method, path, operation, taken);
		Tool tool = Tool.builder(name)
			.title(operation.getSummary())
			.description(describe(service, method, path, operation))
			.inputSchema(inputSchema)
			.annotations(ToolAnnotations.builder()
				.readOnlyHint(isReadOnly(method))
				.destructiveHint(method == PathItem.HttpMethod.DELETE)
				.idempotentHint(
						isReadOnly(method) || method == PathItem.HttpMethod.PUT || method == PathItem.HttpMethod.DELETE)
				.openWorldHint(true)
				.build())
			.build();
		return new ApiTool(tool,
				new ApiOperation(service, method, join(base.toString(), path), locations, bodyArgument));
	}

	static boolean isReadOnly(PathItem.HttpMethod method) {
		return method == PathItem.HttpMethod.GET || method == PathItem.HttpMethod.HEAD;
	}

	static String uniqueName(String service, PathItem.HttpMethod method, String path, Operation operation,
			Set<String> taken) {
		String operationName = StringUtils.hasText(operation.getOperationId()) ? snake(operation.getOperationId())
				: snake(method.name() + " " + PATH_VARIABLE.matcher(path).replaceAll("by"));
		String prefix = sanitize(service) + "__";
		String name = prefix + operationName;
		if (name.length() > MAX_NAME_LENGTH) {
			name = name.substring(0, MAX_NAME_LENGTH);
		}
		String candidate = name;
		for (int i = 2; !taken.add(candidate); i++) {
			String suffix = "_" + i;
			candidate = name.substring(0, Math.min(name.length(), MAX_NAME_LENGTH - suffix.length())) + suffix;
		}
		return candidate;
	}

	static String snake(String text) {
		String spaced = text.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT);
		return sanitize(spaced.replaceAll("[^a-z0-9]+", "_"));
	}

	static String sanitize(String text) {
		String clean = NOT_A_NAME_CHARACTER.matcher(text.toLowerCase(Locale.ROOT)).replaceAll("_");
		clean = clean.replaceAll("^_+|_+$", "");
		return clean.isEmpty() ? "op" : clean;
	}

	private static String describe(String service, PathItem.HttpMethod method, String path, Operation operation) {
		StringBuilder description = new StringBuilder();
		if (StringUtils.hasText(operation.getSummary())) {
			description.append(operation.getSummary().strip()).append(' ');
		}
		if (StringUtils.hasText(operation.getDescription())
				&& !operation.getDescription().strip().equals(operation.getSummary())) {
			description.append(operation.getDescription().strip()).append(' ');
		}
		return description.append('[')
			.append(method.name())
			.append(' ')
			.append(path)
			.append(" of ")
			.append(service)
			.append(']')
			.toString();
	}

	private static ApiOperation.Location location(String in) {
		if (in == null) {
			return ApiOperation.Location.QUERY;
		}
		return switch (in) {
			case "path" -> ApiOperation.Location.PATH;
			case "query" -> ApiOperation.Location.QUERY;
			case "header" -> ApiOperation.Location.HEADER;
			case "cookie" -> ApiOperation.Location.COOKIE;
			default -> null;
		};
	}

	private static Schema<?> jsonBody(RequestBody body) {
		if (body == null || body.getContent() == null) {
			return null;
		}
		for (Map.Entry<String, MediaType> content : body.getContent().entrySet()) {
			if (content.getKey().toLowerCase(Locale.ROOT).contains("json") && content.getValue().getSchema() != null) {
				return content.getValue().getSchema();
			}
		}
		return null;
	}

	/**
	 * What a reference to a component of the contract points at.
	 * @param reference the reference, {@code null} when what holds it is the thing itself
	 * @param section the section of the components the reference is expected in
	 * @param components that section, {@code null} when the contract has none
	 * @param otherwise what to return when there is no reference to follow
	 * @param <T> the type of the component
	 * @return the component, or {@code otherwise}
	 */
	private static <T> T referenced(String reference, String section, Map<String, T> components, T otherwise) {
		String prefix = "#/components/" + section + "/";
		if (reference == null || components == null || !reference.startsWith(prefix)) {
			return otherwise;
		}
		return components.getOrDefault(reference.substring(prefix.length()), otherwise);
	}

	/**
	 * The JSON Schema of a contract schema, reduced to what a client needs.
	 * @param schema the contract schema, {@code null} for an untyped value
	 * @param description a description to carry when the schema has none
	 * @param depth how deep in the schema tree this is
	 * @param components the components of the contract, which its references point at
	 * @param following the references being followed above this schema
	 * @return the JSON Schema
	 */
	@SuppressWarnings({ "unchecked", "rawtypes" })
	static Map<String, Object> schema(Schema<?> schema, String description, int depth, Components components,
			Set<String> following) {
		Map<String, Object> result = new LinkedHashMap<>();
		if (schema == null || depth > MAX_DEPTH) {
			if (StringUtils.hasText(description)) {
				result.put("description", description);
			}
			return result;
		}
		if (schema.get$ref() != null) {
			Schema<?> target = referenced(schema.get$ref(), "schemas", components.getSchemas(), null);
			// A type that holds itself is written once. Followed again, it would be
			// written at every depth, each of its own references multiplying the next.
			if (target != null && following.add(schema.get$ref())) {
				result = schema(target, null, depth, components, following);
				following.remove(schema.get$ref());
			}
			// OpenAPI 3.1 lets a reference carry a description of its own.
			if (StringUtils.hasText(schema.getDescription())) {
				result.put("description", schema.getDescription());
			}
			else if (!result.containsKey("description") && StringUtils.hasText(description)) {
				result.put("description", description);
			}
			return result;
		}
		Map<String, Object> properties = new LinkedHashMap<>();
		Set<String> required = new LinkedHashSet<>();
		if (schema.getAllOf() != null) {
			for (Schema part : schema.getAllOf()) {
				Map<String, Object> inherited = schema(part, null, depth, components, following);
				if (inherited.remove("properties") instanceof Map<?, ?> theirs) {
					properties.putAll((Map<String, Object>) theirs);
				}
				if (inherited.remove("required") instanceof List<?> theirs) {
					required.addAll((List<String>) theirs);
				}
				result.putAll(inherited);
			}
		}
		// The 3.0 mapper leaves out what OpenAPI 3.1 added, the type of a 3.1 schema
		// among it.
		Map<String, Object> raw = ((schema.getSpecVersion() == SpecVersion.V31) ? Json31.mapper() : Json.mapper())
			.convertValue(schema, Map.class);
		for (String keyword : KEPT) {
			if (raw.get(keyword) != null) {
				result.put(keyword, plain(raw.get(keyword)));
			}
		}
		if (!result.containsKey("description") && StringUtils.hasText(description)) {
			result.put("description", description);
		}
		if (Boolean.TRUE.equals(raw.get("nullable")) && result.get("type") instanceof String type) {
			result.put("type", List.of(type, "null"));
		}
		if (schema.getItems() != null) {
			result.put("items", schema(schema.getItems(), null, depth + 1, components, following));
		}
		if (schema.getProperties() != null) {
			schema.getProperties()
				.forEach((name, property) -> properties.put(name,
						schema(property, null, depth + 1, components, following)));
			if (schema.getRequired() != null) {
				required.addAll(schema.getRequired());
			}
		}
		if (schema.getProperties() != null || !properties.isEmpty()) {
			result.put("properties", properties);
			if (!required.isEmpty()) {
				result.put("required", List.copyOf(required));
			}
		}
		return result;
	}

	private static Object plain(Object value) {
		// Swagger reads every bound as a BigDecimal; a client expects the JSON number.
		if (value instanceof BigDecimal decimal) {
			if (decimal.stripTrailingZeros().scale() > 0) {
				return decimal.doubleValue();
			}
			BigInteger integer = decimal.toBigInteger();
			return (integer.bitLength() < Long.SIZE) ? (Object) integer.longValue() : (Object) integer;
		}
		return value;
	}

	private static String join(String base, String path) {
		String left = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
		return left + (path.startsWith("/") ? path : "/" + path);
	}

}
