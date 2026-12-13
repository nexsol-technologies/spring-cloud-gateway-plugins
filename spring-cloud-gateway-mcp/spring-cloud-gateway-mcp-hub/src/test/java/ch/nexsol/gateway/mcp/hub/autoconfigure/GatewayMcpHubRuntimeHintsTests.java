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

import java.util.List;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.callbacks.Callback;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.media.TimeSchema;
import io.swagger.v3.oas.models.parameters.Parameter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.aot.hint.MemberCategory;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;
import org.springframework.aot.hint.TypeReference;
import org.springframework.aot.hint.predicate.RuntimeHintsPredicates;
import org.springframework.beans.factory.aot.AotServices;
import org.springframework.cloud.gateway.event.RefreshRoutesResultEvent;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks that the hub's classpath alone carries the hints its contract reading needs.
 * <p>
 * Every registrar the build would load is applied, as the build does. springdoc, which
 * the OpenAPI hub brings, registers most of the OpenAPI model but not all of it: the
 * classes below that it leaves out are ones the parser builds from an ordinary contract.
 */
class GatewayMcpHubRuntimeHintsTests {

	private final RuntimeHints hints = new RuntimeHints();

	@BeforeEach
	void registerEveryHintOfTheClasspath() {
		ClassLoader classLoader = getClass().getClassLoader();
		for (RuntimeHintsRegistrar registrar : AotServices.factories(classLoader)
			.load(RuntimeHintsRegistrar.class)
			.asList()) {
			registrar.registerHints(this.hints, classLoader);
		}
	}

	@Test
	void registersTheOpenapiModelTheParserBuilds() {
		// A 'format: time' string, a callback and a parameter style: springdoc registers
		// none of the three.
		for (Class<?> modelClass : List.of(OpenAPI.class, Components.class, PathItem.class, Content.class, Schema.class,
				StringSchema.class, ArraySchema.class, ObjectSchema.class, TimeSchema.class, Callback.class,
				Parameter.StyleEnum.class)) {
			assertThat(RuntimeHintsPredicates.reflection()
				.onType(modelClass)
				.withMemberCategories(MemberCategory.ACCESS_DECLARED_FIELDS, MemberCategory.INVOKE_DECLARED_METHODS,
						MemberCategory.INVOKE_DECLARED_CONSTRUCTORS))
				.as("%s is not registered", modelClass.getName())
				.accepts(this.hints);
		}
	}

	@Test
	void registersTheRefreshResultTheToolsAreSyncedOn() {
		// HubToolRegistrar listens with condition = "#event.success": SpEL reads the
		// property reflectively, and a condition it cannot read fails the listener.
		assertThat(RuntimeHintsPredicates.reflection().onMethodInvocation(RefreshRoutesResultEvent.class, "isSuccess"))
			.accepts(this.hints);
	}

	@Test
	void registersTheMixInsTheMappersApply() {
		// Json.mapper() and Json31.mapper() decorate the model through these; Jackson
		// reads the annotations off the mix-in class, which needs a hint of its own.
		for (String mixIn : List.of("io.swagger.v3.core.jackson.mixin.SchemaMixin",
				"io.swagger.v3.core.jackson.mixin.Schema31Mixin",
				"io.swagger.v3.core.jackson.mixin.DiscriminatorMixin")) {
			assertThat(RuntimeHintsPredicates.reflection()
				.onType(TypeReference.of(mixIn))
				.withMemberCategory(MemberCategory.INVOKE_DECLARED_METHODS)).as("%s is not registered", mixIn)
				.accepts(this.hints);
		}
	}

}
