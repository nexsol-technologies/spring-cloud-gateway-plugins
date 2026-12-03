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

package ch.nexsol.gateway.openapi.hub;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.discovery.ReactiveDiscoveryClient;
import org.springframework.cloud.gateway.route.RouteDefinition;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Tests that a service answering a server error on every candidate path is left alone for
 * {@code failure-cache-ttl}, the way an unreachable one is: every route refresh, and
 * every reader of the route sources, would otherwise probe all its paths again.
 */
class OpenapiServiceUnansweredCacheTests {

	private static final String JSON_URL = "http://service-a.example:8080/v3/api-docs.json";

	private static final String YAML_URL = "http://service-a.example:8080/v3/api-docs.yaml";

	private static final String PLAIN_URL = "http://service-a.example:8080/v3/api-docs";

	private final ReactiveDiscoveryClient discoveryClient = mock(ReactiveDiscoveryClient.class);

	private final List<String> probedUrls = new CopyOnWriteArrayList<>();

	private Function<String, HttpStatus> answer = (url) -> HttpStatus.SERVICE_UNAVAILABLE;

	private final WebClient webClient = WebClient.builder().exchangeFunction((request) -> {
		this.probedUrls.add(request.url().toString());
		return Mono.just(ClientResponse.create(this.answer.apply(request.url().toString())).build());
	}).build();

	@BeforeEach
	void givenInstance() {
		when(this.discoveryClient.getInstances("service-a")).thenReturn(Flux
			.just(new DefaultServiceInstance("service-a-1", "service-a", "service-a.example", 8080, false, Map.of())));
	}

	@Test
	void leavesAServiceAnsweringServerErrorsAloneForTheFailureTtl() {
		OpenapiService service = service(Duration.ofSeconds(30));

		StepVerifier.create(discover(service)).verifyComplete();
		StepVerifier.create(discover(service)).verifyComplete();

		assertThat(this.probedUrls).containsExactly(JSON_URL, YAML_URL, PLAIN_URL);
	}

	@Test
	void aRefusalOnAnyPathIsStillProbedOnEveryRefresh() {
		this.answer = (url) -> url.equals(JSON_URL) ? HttpStatus.SERVICE_UNAVAILABLE
				: url.equals(YAML_URL) ? HttpStatus.UNAUTHORIZED : HttpStatus.NOT_FOUND;
		OpenapiService service = service(Duration.ofSeconds(30));

		StepVerifier.create(discover(service)).verifyComplete();
		StepVerifier.create(discover(service)).verifyComplete();

		assertThat(this.probedUrls).containsExactly(JSON_URL, YAML_URL, PLAIN_URL, JSON_URL, YAML_URL, PLAIN_URL);
	}

	@Test
	void probesItAgainOnceTheFailureTtlIsOverAndAddsItWhenItAnswers() throws InterruptedException {
		OpenapiService service = service(Duration.ofMillis(1));

		StepVerifier.create(discover(service)).verifyComplete();
		Thread.sleep(20);
		this.answer = (url) -> url.equals(PLAIN_URL) ? HttpStatus.OK : HttpStatus.NOT_FOUND;

		StepVerifier.create(discover(service))
			.assertNext((discovered) -> assertThat(discovered.path()).isEqualTo("/v3/api-docs"))
			.verifyComplete();
		assertThat(this.probedUrls).containsExactly(JSON_URL, YAML_URL, PLAIN_URL, JSON_URL, YAML_URL, PLAIN_URL);
	}

	@Test
	void aZeroFailureTtlProbesItOnEveryRefresh() {
		OpenapiService service = service(Duration.ZERO);

		StepVerifier.create(discover(service)).verifyComplete();
		StepVerifier.create(discover(service)).verifyComplete();

		assertThat(this.probedUrls).containsExactly(JSON_URL, YAML_URL, PLAIN_URL, JSON_URL, YAML_URL, PLAIN_URL);
	}

	@Test
	void aServerErrorIsNotRememberedForTheLongTtl() throws InterruptedException {
		// The document cache keeps an entry for minutes; a service that failed must not
		// stay out of the hub that long.
		OpenapiService service = new OpenapiService(this.discoveryClient, this.webClient, Duration.ofMinutes(5),
				Duration.ofMillis(1));

		StepVerifier.create(discover(service)).verifyComplete();
		Thread.sleep(20);
		StepVerifier.create(discover(service)).verifyComplete();

		assertThat(this.probedUrls).hasSize(6);
	}

	private OpenapiService service(Duration failureCacheTtl) {
		return new OpenapiService(this.discoveryClient, this.webClient, Duration.ofMinutes(5), failureCacheTtl);
	}

	private static Mono<OpenapiService.OpenapiDiscover> discover(OpenapiService service) {
		return service.discoverOpenapiUrl("service-a", new RouteDefinition());
	}

}
