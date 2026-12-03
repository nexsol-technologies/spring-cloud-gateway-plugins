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
import java.util.Map;

import ch.nexsol.gateway.openapi.hub.OpenapiService.OpenapiDiscover;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.ReactiveDiscoveryClient;
import org.springframework.cloud.gateway.route.RouteDefinition;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Verifies how long a service stays in the hub on the word of a document found earlier: a
 * registry that keeps listing instances that stopped for good &mdash; a static list, or
 * one that does not filter on health &mdash; must not keep their service in the hub for
 * ever.
 */
class OpenapiServiceKnownDocumentRetentionTests {

	private static final ServiceInstance FIRST = new DefaultServiceInstance("service-a-1", "service-a", "first.example",
			8080, false, Map.of());

	private static final ServiceInstance SECOND = new DefaultServiceInstance("service-a-2", "service-a",
			"second.example", 8080, false, Map.of());

	private final ReactiveDiscoveryClient discoveryClient = mock(ReactiveDiscoveryClient.class);

	private final WebClient webClient = WebClient.builder().exchangeFunction((request) -> {
		String url = request.url().toString();
		if (url.startsWith("http://second.example")) {
			return Mono.error(new IllegalStateException("connection timed out"));
		}
		return Mono.just(ClientResponse.create(HttpStatus.OK).build());
	}).build();

	@Test
	@SuppressWarnings("unchecked")
	void leavesOutAServiceWhoseDocumentWasNotFoundAgainForTheTimeItIsKept() throws InterruptedException {
		OpenapiService openapiService = service(Duration.ofMinutes(5), Duration.ofMillis(300));
		when(this.discoveryClient.getInstances("service-a")).thenReturn(Flux.just(FIRST), Flux.just(SECOND));
		StepVerifier.create(discover(openapiService)).expectNextCount(1).verifyComplete();

		// Asked about on every refresh, as a registry still listing it has the hub do.
		Thread.sleep(100);
		StepVerifier.create(discover(openapiService)).expectNextCount(1).verifyComplete();
		Thread.sleep(100);
		StepVerifier.create(discover(openapiService)).expectNextCount(1).verifyComplete();
		Thread.sleep(250);

		StepVerifier.create(discover(openapiService)).verifyComplete();
	}

	@Test
	@SuppressWarnings("unchecked")
	void keepsAServiceWhoseDocumentIsFoundAgainInTheMeantime() throws InterruptedException {
		// No cache of the probes, so that the instance serving the document is probed
		// again: only a document actually found counts, not one remembered.
		OpenapiService openapiService = service(Duration.ZERO, Duration.ofMillis(300));
		when(this.discoveryClient.getInstances("service-a")).thenReturn(Flux.just(FIRST), Flux.just(FIRST),
				Flux.just(SECOND));
		StepVerifier.create(discover(openapiService)).expectNextCount(1).verifyComplete();
		Thread.sleep(200);
		StepVerifier.create(discover(openapiService)).expectNextCount(1).verifyComplete();
		Thread.sleep(200);

		StepVerifier.create(discover(openapiService)).expectNextCount(1).verifyComplete();
	}

	private OpenapiService service(Duration cacheTtl, Duration knownFor) {
		return new OpenapiService(this.discoveryClient, this.webClient, cacheTtl, Duration.ofSeconds(30), knownFor);
	}

	private static Mono<OpenapiDiscover> discover(OpenapiService openapiService) {
		return openapiService.discoverOpenapiUrl("service-a", new RouteDefinition());
	}

}
