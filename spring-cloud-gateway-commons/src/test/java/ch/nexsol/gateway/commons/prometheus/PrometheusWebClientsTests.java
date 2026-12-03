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

package ch.nexsol.gateway.commons.prometheus;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;
import reactor.test.StepVerifier;

import org.springframework.core.NestedExceptionUtils;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.http.HttpHeaders;
import org.springframework.util.unit.DataSize;
import org.springframework.web.reactive.function.client.WebClient;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests for {@link PrometheusWebClients}, against a real server so the codec ceiling is
 * the one the built client actually decodes with.
 */
class PrometheusWebClientsTests {

	private static final int ANSWER_SIZE = 300 * 1024;

	private final AtomicReference<String> path = new AtomicReference<>();

	private final AtomicReference<String> authorization = new AtomicReference<>();

	private DisposableServer server;

	@BeforeEach
	void startServer() {
		String answer = "x".repeat(ANSWER_SIZE);
		this.server = HttpServer.create().port(0).handle((request, response) -> {
			this.path.set(request.uri());
			this.authorization.set(request.requestHeaders().get(HttpHeaders.AUTHORIZATION));
			return response.header(HttpHeaders.CONTENT_TYPE, "text/plain").sendString(Mono.just(answer));
		}).bindNow();
	}

	@AfterEach
	void stopServer() {
		this.server.disposeNow();
	}

	@Test
	void sendsTheRequestsToTheBaseUrl() {
		read(PrometheusWebClients.create(WebClient.builder(), url() + "/prometheus", DataSize.ofMegabytes(1), null,
				null, null));

		assertThat(this.path.get()).isEqualTo("/prometheus/api/v1/query");
	}

	@Test
	void sendsBasicCredentials() {
		read(client("reader", "secret", null));

		assertThat(this.authorization.get()).isEqualTo("Basic " + base64("reader:secret"));
	}

	@Test
	void sendsAnEmptyPasswordWhenOnlyTheUserNameIsSet() {
		read(client("reader", null, null));

		assertThat(this.authorization.get()).isEqualTo("Basic " + base64("reader:"));
	}

	@Test
	void sendsTheBearerTokenWhenNoUserNameIsSet() {
		read(client(null, null, "t0ken"));

		assertThat(this.authorization.get()).isEqualTo("Bearer t0ken");
	}

	@Test
	void sendsTheBearerTokenWhenTheUserNameIsBlank() {
		read(client("  ", "secret", "t0ken"));

		assertThat(this.authorization.get()).isEqualTo("Bearer t0ken");
	}

	@Test
	void prefersBasicCredentialsOverTheBearerToken() {
		read(client("reader", "secret", "t0ken"));

		assertThat(this.authorization.get()).isEqualTo("Basic " + base64("reader:secret"));
	}

	@Test
	void sendsNoCredentialsWhenNoneAreSet() {
		read(client(null, null, "  "));

		assertThat(this.authorization.get()).isNull();
	}

	@Test
	void readsAnAnswerAboveTheDefaultCeilingWhenAMaximumIsConfigured() {
		WebClient client = PrometheusWebClients.create(WebClient.builder(), url(), DataSize.ofMegabytes(1), null, null,
				null);

		StepVerifier.create(query(client)).assertNext((body) -> assertThat(body).hasSize(ANSWER_SIZE)).verifyComplete();
	}

	@Test
	void refusesAnAnswerLargerThanTheConfiguredMaximum() {
		WebClient client = PrometheusWebClients.create(WebClient.builder(), url(), DataSize.ofKilobytes(64), null, null,
				null);

		StepVerifier.create(query(client))
			.verifyErrorSatisfies((ex) -> assertThat(NestedExceptionUtils.getMostSpecificCause(ex))
				.isInstanceOf(DataBufferLimitException.class));
	}

	@Test
	void keepsTheCeilingOfTheBuilderWhenNoMaximumIsConfigured() {
		// A plain builder stops at the 256 KB the codecs default to, below the answer.
		WebClient client = PrometheusWebClients.create(WebClient.builder(), url(), null, null, null, null);

		StepVerifier.create(query(client))
			.verifyErrorSatisfies((ex) -> assertThat(NestedExceptionUtils.getMostSpecificCause(ex))
				.isInstanceOf(DataBufferLimitException.class));
	}

	private WebClient client(String username, String password, String token) {
		return PrometheusWebClients.create(WebClient.builder(), url(), DataSize.ofMegabytes(1), username, password,
				token);
	}

	private String url() {
		return "http://localhost:" + this.server.port();
	}

	private static void read(WebClient client) {
		query(client).block(Duration.ofSeconds(10));
	}

	private static Mono<String> query(WebClient client) {
		return client.get().uri("/api/v1/query").retrieve().bodyToMono(String.class);
	}

	private static String base64(String credentials) {
		return Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
	}

}
