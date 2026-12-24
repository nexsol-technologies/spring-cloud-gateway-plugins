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

package ch.nexsol.gateway.sample.secured;

import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The {@code Authorization} filter of {@code /secured-read} reads the authorities the
 * resource server mapped out of the token: a token whose {@code roles} claim holds
 * {@code READ} is let through to the backend, one without it is refused.
 */
@SpringBootTest
@AutoConfigureWebTestClient
class SecuredGatewayAuthoritiesTests {

	static final StubIssuer ISSUER = new StubIssuer();

	@Autowired
	WebTestClient webTestClient;

	@DynamicPropertySource
	static void issuer(DynamicPropertyRegistry registry) {
		registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", ISSUER::uri);
	}

	@AfterAll
	static void stopIssuer() {
		ISSUER.stop();
	}

	@Test
	void shouldLetATokenCarryingTheReadRoleThroughTheAuthorizationFilter() {
		this.webTestClient.get()
			.uri("/secured-read/sample")
			.headers((headers) -> headers.setBearerAuth(ISSUER.token("user", List.of("READ"))))
			.exchange()
			.expectStatus()
			.value((status) -> assertThat(status).isNotIn(HttpStatus.UNAUTHORIZED.value(),
					HttpStatus.FORBIDDEN.value()));
	}

	@Test
	void shouldRefuseATokenWithoutTheReadRole() {
		this.webTestClient.get()
			.uri("/secured-read/sample")
			.headers((headers) -> headers.setBearerAuth(ISSUER.token("admin", List.of("ADMIN"))))
			.exchange()
			.expectStatus()
			.isForbidden();
	}

}
