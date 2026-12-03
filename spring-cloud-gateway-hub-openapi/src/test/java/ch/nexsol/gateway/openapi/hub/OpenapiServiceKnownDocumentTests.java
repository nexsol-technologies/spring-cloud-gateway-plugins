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

import ch.nexsol.gateway.openapi.hub.OpenapiService.OpenapiDiscover;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.test.StepVerifier;

import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.ReactiveDiscoveryClient;
import org.springframework.cloud.gateway.route.RouteDefinition;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Verifies that a service whose document was found stays in the hub when a later probe
 * says nothing about that document. A registry such as Eureka hands the instances of a
 * service in a different order after each fetch, so the instance probed on a refresh is
 * seldom the one the document was found on: one that is starting, slow to answer or
 * already gone used to take the service out of the hub until a later refresh found it
 * again.
 */
class OpenapiServiceKnownDocumentTests {

	private static final ServiceInstance FIRST = new DefaultServiceInstance("service-a-1", "service-a", "first.example",
			8080, false, Map.of());

	private static final ServiceInstance SECOND = new DefaultServiceInstance("service-a-2", "service-a",
			"second.example", 8080, false, Map.of());

	private static final String FIRST_PLAIN_URL = "http://first.example:8080/v3/api-docs";

	private static final String SECOND_JSON_URL = "http://second.example:8080/v3/api-docs.json";

	private final ReactiveDiscoveryClient discoveryClient = mock(ReactiveDiscoveryClient.class);

	private final List<String> probedUrls = new CopyOnWriteArrayList<>();

	private Function<String, Mono<ClientResponse>> second = (url) -> Mono
		.error(new IllegalStateException("connection timed out"));

	private final WebClient webClient = WebClient.builder().exchangeFunction((request) -> {
		String url = request.url().toString();
		this.probedUrls.add(url);
		if (url.startsWith("http://second.example")) {
			return this.second.apply(url);
		}
		return Mono.just(answer(url.equals(FIRST_PLAIN_URL) ? HttpStatus.OK : HttpStatus.NOT_FOUND));
	}).build();

	private final OpenapiService openapiService = new OpenapiService(this.discoveryClient, this.webClient,
			Duration.ofMinutes(5), Duration.ofSeconds(30));

	@Test
	void keepsTheDocumentWhenAnotherInstanceOfTheServiceCannotBeReached() {
		givenTheFirstInstanceThenTheSecond();
		StepVerifier.create(discover()).expectNextCount(1).verifyComplete();

		StepVerifier.create(discover())
			.assertNext((discovered) -> assertThat(discovered.path()).isEqualTo("/v3/api-docs"))
			.verifyComplete();
	}

	@Test
	void keepsTheDocumentWhenAnotherInstanceOfTheServiceAnswersServerErrors() {
		givenTheFirstInstanceThenTheSecond();
		this.second = (url) -> Mono.just(answer(HttpStatus.SERVICE_UNAVAILABLE));
		StepVerifier.create(discover()).expectNextCount(1).verifyComplete();

		StepVerifier.create(discover())
			.assertNext((discovered) -> assertThat(discovered.path()).isEqualTo("/v3/api-docs"))
			.verifyComplete();
	}

	@Test
	void keepsTheDocumentOnTheRefreshesThatLeaveThatInstanceAlone() {
		givenTheFirstInstanceThenTheSecond();
		StepVerifier.create(discover()).expectNextCount(1).verifyComplete();
		StepVerifier.create(discover()).expectNextCount(1).verifyComplete();

		StepVerifier.create(discover())
			.assertNext((discovered) -> assertThat(discovered.path()).isEqualTo("/v3/api-docs"))
			.verifyComplete();
		// Out of reach, it is left alone for the failure TTL: one probe, not one a
		// refresh.
		assertThat(this.probedUrls).filteredOn((url) -> url.startsWith("http://second.example"))
			.containsExactly(SECOND_JSON_URL);
	}

	@Test
	void aProbeThatFailsDoesNotEraseTheDocumentAnotherReaderJustFound() {
		when(this.discoveryClient.getInstances("service-a")).thenReturn(Flux.just(SECOND));
		Sinks.One<ClientResponse> answerToTheFirstReader = Sinks.one();
		Sinks.One<ClientResponse> answerToTheSecondReader = Sinks.one();
		List<Sinks.One<ClientResponse>> answers = new CopyOnWriteArrayList<>(
				List.of(answerToTheFirstReader, answerToTheSecondReader));
		this.second = (url) -> answers.isEmpty() ? Mono.just(answer(HttpStatus.NOT_FOUND)) : answers.remove(0).asMono();
		List<OpenapiDiscover> found = new CopyOnWriteArrayList<>();

		// The gateway and the console read the route sources at the same time: both find
		// the instance unprobed, and both probe it.
		discover().subscribe(found::add);
		discover().subscribe(found::add);
		answerToTheFirstReader.tryEmitValue(answer(HttpStatus.OK));
		answerToTheSecondReader.tryEmitError(new IllegalStateException("connection timed out"));

		assertThat(found).extracting(OpenapiDiscover::path).containsExactly("/v3/api-docs.json", "/v3/api-docs.json");
		StepVerifier.create(discover())
			.assertNext((discovered) -> assertThat(discovered.path()).isEqualTo("/v3/api-docs.json"))
			.verifyComplete();
	}

	@Test
	void forgetsTheDocumentOnceAnInstanceAnswersThatThereIsNone() {
		givenTheFirstInstanceThenTheSecond();
		this.second = (url) -> Mono.just(answer(HttpStatus.NOT_FOUND));
		StepVerifier.create(discover()).expectNextCount(1).verifyComplete();

		StepVerifier.create(discover()).verifyComplete();
	}

	@Test
	void leavesOutAServiceThatNowRefusesItsDocument() {
		givenTheFirstInstanceThenTheSecond();
		this.second = (url) -> Mono.just(answer(HttpStatus.UNAUTHORIZED));
		StepVerifier.create(discover()).expectNextCount(1).verifyComplete();

		StepVerifier.create(discover()).verifyComplete();
	}

	@Test
	void stillLeavesOutAServiceThatWasNeverFound() {
		when(this.discoveryClient.getInstances("service-a")).thenReturn(Flux.just(SECOND));

		StepVerifier.create(discover()).verifyComplete();
		StepVerifier.create(discover()).verifyComplete();
	}

	@SuppressWarnings("unchecked")
	private void givenTheFirstInstanceThenTheSecond() {
		when(this.discoveryClient.getInstances("service-a")).thenReturn(Flux.just(FIRST), Flux.just(SECOND, FIRST));
	}

	private Mono<OpenapiDiscover> discover() {
		return this.openapiService.discoverOpenapiUrl("service-a", new RouteDefinition());
	}

	private static ClientResponse answer(HttpStatus status) {
		return ClientResponse.create(status).build();
	}

}
