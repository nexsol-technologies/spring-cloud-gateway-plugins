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

package ch.nexsol.gateway.oauth2.autoconfigure;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the granted-authorities converter {@link ResourceServerAutoConfiguration}
 * registers &mdash; one, whatever is declared &mdash; and which claims it reads: the
 * paths declared the way the README documents them are added to the ones read by default,
 * unless those are switched off.
 */
class GrantedAuthoritiesConverterSelectionTests {

	private static final String MAPPING = "spring.security.oauth2.resourceserver.granted-authorities-mapping";

	private static final String DEFAULT = "defaultJwtGrantedAuthoritiesConverter";

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
		.withConfiguration(AutoConfigurations.of(ConfigurationPropertiesAutoConfiguration.class,
				ResourceServerAutoConfiguration.class))
		.withPropertyValues("spring.application.name=book-service");

	@Test
	void theDocumentedMappingAddsItsPathsToTheOnesReadByDefault() {
		this.runner.withPropertyValues(MAPPING + ".json-path[0]=$.my-custom-roles").run((context) -> {
			assertThat(context).hasNotFailed();
			assertThat(converterNames(context.getBeanNamesForType(Converter.class))).containsExactly(DEFAULT);
			assertThat(authorities(context.getBean(DEFAULT, Converter.class))).contains("custom", "realm", "client",
					"permission", "role", "SCOPE_read");
		});
	}

	@Test
	void theDefaultPathsCanBeSwitchedOffNextToAMapping() {
		this.runner.withPropertyValues(MAPPING + ".json-path[0]=$.my-custom-roles", MAPPING + ".default.enable=false")
			.run((context) -> {
				assertThat(context).hasNotFailed();
				assertThat(converterNames(context.getBeanNamesForType(Converter.class))).containsExactly(DEFAULT);
				assertThat(authorities(context.getBean(DEFAULT, Converter.class))).containsExactlyInAnyOrder("custom",
						"SCOPE_read");
			});
	}

	@Test
	void switchingTheDefaultPathsOffWithNoMappingLeavesTheScopesAlone() {
		this.runner.withPropertyValues(MAPPING + ".default.enable=false").run((context) -> {
			assertThat(context).hasNotFailed();
			assertThat(converterNames(context.getBeanNamesForType(Converter.class))).containsExactly(DEFAULT);
			assertThat(authorities(context.getBean(DEFAULT, Converter.class))).containsExactly("SCOPE_read");
		});
	}

	@Test
	void theDefaultPathsAreReadWhenTheSwitchIsLeftOn() {
		this.runner.withPropertyValues(MAPPING + ".default.enable=true").run((context) -> {
			assertThat(context).hasNotFailed();
			assertThat(converterNames(context.getBeanNamesForType(Converter.class))).containsExactly(DEFAULT);
			assertThat(authorities(context.getBean(DEFAULT, Converter.class))).contains("realm", "client", "permission",
					"role");
		});
	}

	@Test
	void noMappingReadsTheDefaultPaths() {
		this.runner.run((context) -> {
			assertThat(context).hasNotFailed();
			assertThat(converterNames(context.getBeanNamesForType(Converter.class))).containsExactly(DEFAULT);
			assertThat(authorities(context.getBean(DEFAULT, Converter.class))).contains("realm")
				.doesNotContain("custom");
		});
	}

	@Test
	void anEmptyMappingReadsTheDefaultPaths() {
		this.runner.withPropertyValues(MAPPING + ".json-path=").run((context) -> {
			assertThat(context).hasNotFailed();
			assertThat(converterNames(context.getBeanNamesForType(Converter.class))).containsExactly(DEFAULT);
		});
	}

	@Test
	void aMappingWrittenAsAListIsNotReadAndLeavesTheDefaultPaths() {
		// The properties class holds a single mapping, and binds nothing from this form.
		this.runner.withPropertyValues(MAPPING + "[0].json-path[0]=$.my-custom-roles").run((context) -> {
			assertThat(context).hasNotFailed();
			assertThat(converterNames(context.getBeanNamesForType(Converter.class))).containsExactly(DEFAULT);
		});
	}

	private static List<String> converterNames(String[] names) {
		return Arrays.stream(names).filter((name) -> name.endsWith("JwtGrantedAuthoritiesConverter")).toList();
	}

	@SuppressWarnings("unchecked")
	private static List<String> authorities(Converter<?, ?> converter) {
		Jwt jwt = Jwt.withTokenValue("token")
			.header("alg", "none")
			.subject("alice")
			.claim("scope", "read")
			.claim("realm_access", Map.of("roles", List.of("realm")))
			.claim("resource_access", Map.of("book-service", Map.of("roles", List.of("client"))))
			.claim("permissions", List.of("permission"))
			.claim("roles", List.of("role"))
			.claim("my-custom-roles", List.of("custom"))
			.build();
		AbstractAuthenticationToken token = ((Converter<Jwt, AbstractAuthenticationToken>) converter).convert(jwt);
		return token.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
	}

}
