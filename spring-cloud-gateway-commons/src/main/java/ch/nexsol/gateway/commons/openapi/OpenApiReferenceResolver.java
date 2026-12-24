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

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.MissingNode;
import tools.jackson.databind.node.ObjectNode;

import org.springframework.util.StringUtils;

/**
 * Resolves the references of a contract on its tree, before it is read into the model.
 * <p>
 * A schema found outside the contract becomes one of its components, which is what lets
 * it hold itself; anything else is written in place of the reference. A reference that
 * cannot be followed is left as it is.
 */
class OpenApiReferenceResolver {

	private static final Logger LOG = LoggerFactory.getLogger(OpenApiReferenceResolver.class);

	private static final String REF = "$ref";

	private static final String SCHEMAS = "schemas";

	private static final String PARAMETERS = "parameters";

	private static final Set<String> METHODS = Set.of("get", "put", "post", "delete", "options", "head", "patch",
			"trace");

	private static final Set<String> PARAMETER_LOCATIONS = Set.of("path", "query", "header", "cookie");

	private static final Set<String> SCHEMA_KEYWORDS = Set.of("items", "additionalProperties", "not", "contains",
			"propertyNames", "if", "then", "else", "unevaluatedItems", "unevaluatedProperties", "contentSchema");

	private static final Set<String> SCHEMA_LIST_KEYWORDS = Set.of("allOf", "anyOf", "oneOf", "prefixItems");

	private static final Set<String> SCHEMAS_BY_NAME_KEYWORDS = Set.of("properties", "patternProperties", "definitions",
			"$defs", "dependentSchemas");

	private final ObjectNode root;

	private final String location;

	private final Map<String, JsonNode> documents = new HashMap<>();

	private final Map<Target, String> imported = new HashMap<>();

	private final Set<Target> following = new HashSet<>();

	/**
	 * Create a resolver.
	 * @param root the contract, which is modified
	 * @param location where it was read from, {@code null} when unknown
	 */
	OpenApiReferenceResolver(ObjectNode root, String location) {
		this.root = root;
		this.location = location;
	}

	void resolve() {
		if (this.root.get("components") instanceof ObjectNode components) {
			for (String section : names(components)) {
				if (SCHEMAS.equals(section)) {
					components.get(section).forEach((schema) -> schema(schema, this.location));
				}
				else {
					components.set(section, resolved(components.get(section), this.location));
				}
			}
		}
		if (this.root.get("paths") instanceof ObjectNode paths) {
			for (String path : names(paths)) {
				JsonNode item = resolved(paths.get(path), this.location);
				paths.set(path, item);
				if (item instanceof ObjectNode object) {
					handParametersToOperations(object);
				}
			}
		}
		if (this.root.has("webhooks")) {
			this.root.set("webhooks", resolved(this.root.get("webhooks"), this.location));
		}
	}

	private JsonNode resolved(JsonNode node, String document) {
		if (node instanceof ArrayNode array) {
			for (int i = 0; i < array.size(); i++) {
				array.set(i, resolved(array.get(i), document));
			}
			return array;
		}
		if (!(node instanceof ObjectNode object)) {
			return node;
		}
		if (object.path(REF).isString()) {
			return referenced(object, document);
		}
		for (String name : names(object)) {
			if ("schema".equals(name)) {
				schema(object.get(name), document);
			}
			else if ("examples".equals(name)) {
				examples(object.get(name), document);
			}
			else if (!"example".equals(name) && !name.startsWith("x-")) {
				object.set(name, resolved(object.get(name), document));
			}
		}
		return object;
	}

	private JsonNode referenced(ObjectNode reference, String document) {
		Target target = target(reference.path(REF).asString(), document);
		if (target == null) {
			return reference;
		}
		if (isRoot(target)) {
			return reference.put(REF, "#" + target.fragment());
		}
		JsonNode found = find(target);
		// Followed again from within itself, a path item holding a callback to itself
		// would be written without end.
		if (found.isMissingNode() || !this.following.add(target)) {
			return reference;
		}
		JsonNode resolved = resolved(found.deepCopy(), target.document());
		this.following.remove(target);
		return resolved;
	}

	// What an example holds is data, in which a '$ref' means nothing.
	private void examples(JsonNode examples, String document) {
		if (examples instanceof ObjectNode object) {
			for (String name : names(object)) {
				if (object.get(name) instanceof ObjectNode example && example.path(REF).isString()) {
					object.set(name, referenced(example, document));
				}
			}
		}
	}

	private void schema(JsonNode node, String document) {
		if (!(node instanceof ObjectNode schema)) {
			return;
		}
		if (schema.path(REF).isString()) {
			schemaReference(schema, document);
		}
		for (String keyword : names(schema)) {
			JsonNode value = schema.get(keyword);
			if (SCHEMA_KEYWORDS.contains(keyword)) {
				schema(value, document);
			}
			else if ((SCHEMA_LIST_KEYWORDS.contains(keyword) && value.isArray())
					|| (SCHEMAS_BY_NAME_KEYWORDS.contains(keyword) && value.isObject())) {
				value.forEach((child) -> schema(child, document));
			}
		}
	}

	private void schemaReference(ObjectNode schema, String document) {
		String reference = schema.path(REF).asString();
		// The bare name of a component, which the model completes by itself.
		if (!StringUtils.hasText(reference) || !reference.matches(".*[#./].*")) {
			return;
		}
		Target target = target(reference, document);
		if (target == null) {
			return;
		}
		if (isRoot(target)) {
			schema.put(REF, "#" + target.fragment());
			return;
		}
		String name = importSchema(target);
		if (name != null) {
			schema.put(REF, "#/components/schemas/" + name);
		}
	}

	private String importSchema(Target target) {
		String known = this.imported.get(target);
		if (known != null) {
			return known;
		}
		JsonNode found = find(target);
		if (found.isMissingNode()) {
			return null;
		}
		ObjectNode schemas = this.root.withObjectProperty("components").withObjectProperty(SCHEMAS);
		String name = target.name();
		for (int i = 1; schemas.has(name); i++) {
			name = target.name() + "_" + i;
		}
		this.imported.put(target, name);
		JsonNode schema = found.deepCopy();
		// Set before its own references are followed, so that none takes its name.
		schemas.set(name, schema);
		schema(schema, target.document());
		return name;
	}

	private void handParametersToOperations(ObjectNode item) {
		JsonNode shared = item.remove(PARAMETERS);
		List<JsonNode> inherited = new ArrayList<>();
		if (shared instanceof ArrayNode parameters) {
			parameters.forEach((parameter) -> inherited.add(parameter(parameter)));
		}
		for (String method : names(item)) {
			if (!METHODS.contains(method) || !(item.get(method) instanceof ObjectNode operation)) {
				continue;
			}
			List<JsonNode> own = new ArrayList<>();
			if (operation.get(PARAMETERS) instanceof ArrayNode parameters) {
				parameters.forEach((parameter) -> own.add(parameter(parameter)));
			}
			List<JsonNode> merged = new ArrayList<>(inherited);
			merged.removeIf((parameter) -> own.stream().anyMatch((other) -> isSame(parameter, other)));
			merged.addAll(own);
			// The model reads a parameter located nowhere it knows as null.
			merged.removeIf((parameter) -> !parameter.has(REF)
					&& !PARAMETER_LOCATIONS.contains(parameter.path("in").asString("")));
			if (!merged.isEmpty()) {
				ArrayNode parameters = operation.putArray(PARAMETERS);
				merged.forEach((parameter) -> parameters.add(withExplode(parameter.deepCopy())));
			}
		}
	}

	private JsonNode parameter(JsonNode declared) {
		JsonNode parameter = declared;
		Set<String> followed = new HashSet<>();
		while (parameter.path(REF).isString() && followed.add(parameter.path(REF).asString())) {
			Target target = target(parameter.path(REF).asString(), this.location);
			JsonNode found = (target != null) ? find(target) : MissingNode.getInstance();
			if (found.isMissingNode()) {
				return declared;
			}
			parameter = found;
		}
		return parameter;
	}

	// The specification has the default of 'explode' depend on the style, itself given by
	// the location of the parameter: the model leaves both unset.
	private static JsonNode withExplode(JsonNode parameter) {
		if (parameter instanceof ObjectNode object && !object.has(REF) && !object.has("explode")) {
			String in = object.path("in").asString("");
			boolean form = object.has("style") ? "form".equals(object.path("style").asString(""))
					: "query".equals(in) || "cookie".equals(in);
			object.put("explode", form);
		}
		return parameter;
	}

	private static boolean isSame(JsonNode parameter, JsonNode other) {
		return parameter.has("name") && parameter.path("name").equals(other.path("name"))
				&& parameter.path("in").equals(other.path("in"));
	}

	private boolean isRoot(Target target) {
		return Objects.equals(target.document(), this.location);
	}

	private Target target(String reference, String document) {
		int hash = reference.indexOf('#');
		String file = (hash < 0) ? reference : reference.substring(0, hash);
		String fragment = (hash < 0) ? "" : reference.substring(hash + 1);
		if (file.isEmpty()) {
			return new Target(document, fragment);
		}
		if (OpenApiDocumentReader.isRemote(file)) {
			return new Target(file, fragment);
		}
		// A contract read from a service must not have the gateway read its own files.
		if (document == null) {
			return null;
		}
		if (OpenApiDocumentReader.isRemote(document)) {
			try {
				String resolved = URI.create(document).resolve(file).toString();
				return OpenApiDocumentReader.isRemote(resolved) ? new Target(resolved, fragment) : null;
			}
			catch (IllegalArgumentException ex) {
				return null;
			}
		}
		boolean absolute = file.startsWith("/") || file.startsWith("file:") || file.startsWith("classpath:");
		return new Target(absolute ? file : StringUtils.cleanPath(StringUtils.applyRelativePath(document, file)),
				fragment);
	}

	private JsonNode find(Target target) {
		JsonNode document = isRoot(target) ? this.root
				: this.documents.computeIfAbsent(target.document(), OpenApiReferenceResolver::load);
		if (target.fragment().isEmpty()) {
			return document;
		}
		try {
			return document.at(StringUtils.uriDecode(target.fragment(), StandardCharsets.UTF_8));
		}
		catch (IllegalArgumentException ex) {
			return MissingNode.getInstance();
		}
	}

	private static JsonNode load(String document) {
		try {
			return OpenApiDocumentReader.tree(OpenApiDocumentReader.contents(document));
		}
		catch (OpenApiReadException ex) {
			LOG.warn("What an OpenAPI contract refers to at {} is left unresolved: {}", document, ex.getMessage());
			return MissingNode.getInstance();
		}
	}

	private static List<String> names(JsonNode object) {
		return List.copyOf(object.propertyNames());
	}

	/**
	 * What a reference points at.
	 *
	 * @param document the location of the document, {@code null} for a contract whose
	 * location is unknown
	 * @param fragment the JSON pointer in that document, empty for the whole of it
	 */
	private record Target(String document, String fragment) {

		String name() {
			String path = this.fragment.isEmpty() ? StringUtils.stripFilenameExtension(this.document) : this.fragment;
			return path.substring(path.lastIndexOf('/') + 1).replaceAll("[^A-Za-z0-9._-]", "_");
		}

	}

}
