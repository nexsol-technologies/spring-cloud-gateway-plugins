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

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests for {@link PrometheusQueries}.
 */
class PrometheusQueriesTests {

	private static final Duration TIMEOUT = Duration.ofSeconds(5);

	@Test
	void sendsTheExpressionToTheQueryEndpointAndDecodesTheAnswer() {
		AtomicReference<URI> sent = new AtomicReference<>();
		WebClient client = client((request) -> {
			sent.set(request.url());
			return Mono.just(json(HttpStatus.OK, "{\"status\":\"success\"}"));
		});

		StepVerifier.create(PrometheusQueries.run(client, "sum(up{job=\"gateway\"})", Answer.class, TIMEOUT))
			.expectNext(new Answer("success"))
			.verifyComplete();

		assertThat(sent.get().getPath()).isEqualTo("/prometheus/api/v1/query");
		// Braces in the expression reach the server as a value, not as a URI template.
		assertThat(URLDecoder.decode(sent.get().getRawQuery(), StandardCharsets.UTF_8))
			.isEqualTo("query=sum(up{job=\"gateway\"})");
	}

	@Test
	void failsWithTheStatusOfAnErrorAnswer() {
		WebClient client = client((request) -> Mono.just(json(HttpStatus.SERVICE_UNAVAILABLE, "{}")));

		StepVerifier.create(PrometheusQueries.run(client, "up", Answer.class, TIMEOUT))
			.verifyErrorSatisfies((ex) -> assertThat(ex).isInstanceOf(WebClientResponseException.class)
				.satisfies((error) -> assertThat(PrometheusQueries.reason(error)).isEqualTo("refused with 503")));
	}

	@Test
	void namesRefusedCredentialsApartFromOtherRefusals() {
		for (HttpStatus status : new HttpStatus[] { HttpStatus.UNAUTHORIZED, HttpStatus.FORBIDDEN }) {
			WebClient client = client((request) -> Mono.just(json(status, "{}")));

			StepVerifier.create(PrometheusQueries.run(client, "up", Answer.class, TIMEOUT))
				.verifyErrorSatisfies((ex) -> assertThat(PrometheusQueries.reason(ex))
					.isEqualTo("authentication refused (" + status.value() + ")"));
		}
	}

	@Test
	void givesUpAfterTheTimeout() {
		WebClient client = client((request) -> Mono.never());

		StepVerifier.withVirtualTime(() -> PrometheusQueries.run(client, "up", Answer.class, Duration.ofSeconds(3)))
			.expectSubscription()
			.thenAwait(Duration.ofSeconds(3))
			.verifyErrorSatisfies((ex) -> {
				assertThat(ex).isInstanceOf(TimeoutException.class);
				assertThat(PrometheusQueries.reason(ex)).isEqualTo("unreachable");
			});
	}

	@Test
	void reportsAFailureWithNoAnswerAsUnreachable() {
		WebClient client = client((request) -> Mono.error(new IOException("connection refused")));

		StepVerifier.create(PrometheusQueries.run(client, "up", Answer.class, TIMEOUT))
			.verifyErrorSatisfies((ex) -> assertThat(PrometheusQueries.reason(ex)).isEqualTo("unreachable"));
	}

	@Test
	void buildsASeriesSelectorWithTheConfiguredMatchers() {
		assertThat(PrometheusQueries.series("calls_total", "job=\"gateway\""))
			.isEqualTo("calls_total{job=\"gateway\"}");
		assertThat(PrometheusQueries.series("calls_total", "")).isEqualTo("calls_total{}");
	}

	@Test
	void buildsAnEmptySelectorRatherThanSendingNullWhenTheMatchersAreUnset() {
		assertThat(PrometheusQueries.series("calls_total", null)).isEqualTo("calls_total{}");
	}

	private static WebClient client(ExchangeFunction exchangeFunction) {
		return WebClient.builder()
			.baseUrl("http://prometheus:9090/prometheus")
			.exchangeFunction(exchangeFunction)
			.build();
	}

	private static ClientResponse json(HttpStatus status, String body) {
		return ClientResponse.create(status)
			.header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
			.body(body)
			.build();
	}

	record Answer(String status) {
	}

}
