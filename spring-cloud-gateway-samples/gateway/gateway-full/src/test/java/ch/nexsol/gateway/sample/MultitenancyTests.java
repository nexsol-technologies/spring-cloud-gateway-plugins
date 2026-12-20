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

package ch.nexsol.gateway.sample;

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
 * The multi-tenant resource server of the routed traffic: a token is validated against
 * the tenant that issued it, so the second tenant's tokens are accepted as well as the
 * first's, and a token of an issuer that is not a tenant is refused.
 */
@SpringBootTest
@AutoConfigureWebTestClient
class MultitenancyTests {

	static final StubIssuer FIRST_TENANT = new StubIssuer();

	static final StubIssuer SECOND_TENANT = new StubIssuer();

	static final StubIssuer STRANGER = new StubIssuer();

	@Autowired
	WebTestClient webTestClient;

	@DynamicPropertySource
	static void tenants(DynamicPropertyRegistry registry) {
		registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", FIRST_TENANT::uri);
		registry.add("spring.security.oauth2.resourceserver.multitenant[0].id", () -> "first");
		registry.add("spring.security.oauth2.resourceserver.multitenant[0].issuer-uri", FIRST_TENANT::uri);
		registry.add("spring.security.oauth2.resourceserver.multitenant[1].id", () -> "second");
		registry.add("spring.security.oauth2.resourceserver.multitenant[1].issuer-uri", SECOND_TENANT::uri);
	}

	@AfterAll
	static void stopIssuers() {
		FIRST_TENANT.stop();
		SECOND_TENANT.stop();
		STRANGER.stop();
	}

	@Test
	void shouldAcceptATokenOfTheSecondTenant() {
		this.webTestClient.get()
			.uri("/test-authorization-token/sample")
			.headers((headers) -> headers.setBearerAuth(SECOND_TENANT.token("user", List.of("READ"))))
			.exchange()
			.expectStatus()
			.value((status) -> assertThat(status).isNotIn(HttpStatus.UNAUTHORIZED.value(),
					HttpStatus.FORBIDDEN.value()));
	}

	@Test
	void shouldRefuseATokenOfAnIssuerThatIsNotATenant() {
		this.webTestClient.get()
			.uri("/test-authorization-token/sample")
			.headers((headers) -> headers.setBearerAuth(STRANGER.token("user", List.of("READ"))))
			.exchange()
			.expectStatus()
			.isUnauthorized();
	}

}
