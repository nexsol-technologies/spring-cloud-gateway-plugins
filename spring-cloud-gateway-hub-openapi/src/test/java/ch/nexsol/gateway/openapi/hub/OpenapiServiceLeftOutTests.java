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
import java.util.function.Function;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.discovery.ReactiveDiscoveryClient;
import org.springframework.cloud.gateway.route.RouteDefinition;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Verifies two things about a service the hub leaves out: that the reason it logs is the
 * one that keeps the service out, and that what it remembers of the instances it could
 * not read does not pile up as they come and go.
 */
@ExtendWith(OutputCaptureExtension.class)
class OpenapiServiceLeftOutTests {

	private final ReactiveDiscoveryClient discoveryClient = mock(ReactiveDiscoveryClient.class);

	private Function<String, Mono<ClientResponse>> exchange = (url) -> Mono
		.error(new IllegalStateException("connection refused"));

	private final WebClient webClient = WebClient.builder()
		.exchangeFunction((request) -> this.exchange.apply(request.url().toString()))
		.build();

	@Test
	void reportsTheRefusalRatherThanTheServerErrorAnotherPathAnswered(CapturedOutput output) {
		givenInstance("service-a.example");
		this.exchange = (url) -> Mono.just(ClientResponse.create(url.endsWith(".json") ? HttpStatus.SERVICE_UNAVAILABLE
				: url.endsWith(".yaml") ? HttpStatus.FORBIDDEN : HttpStatus.NOT_FOUND)
			.build());
		OpenapiService openapiService = new OpenapiService(this.discoveryClient, this.webClient, Duration.ofMinutes(5),
				Duration.ofSeconds(30));

		StepVerifier.create(openapiService.discoverOpenapiUrl("service-a", new RouteDefinition())).verifyComplete();

		// The refusal is what keeps the service out: a server error alone would have left
		// it to the next probe.
		assertThat(output.getOut().lines()).anyMatch((line) -> line.contains("WARN") && line.contains("403 FORBIDDEN")
				&& line.contains("Its document is protected"));
	}

	@Test
	void forgetsTheInstancesItCouldNotReadOnceTheirTimeIsOver() throws InterruptedException {
		// No cache of the probes: nothing else comes by to clear what expired.
		OpenapiService openapiService = new OpenapiService(this.discoveryClient, this.webClient, Duration.ZERO,
				Duration.ofMillis(50));
		givenInstance("pod-1.example");
		StepVerifier.create(openapiService.discoverOpenapiUrl("service-a", new RouteDefinition())).verifyComplete();
		Thread.sleep(150);

		// The pod was replaced: its address never comes back.
		givenInstance("pod-2.example");
		StepVerifier.create(openapiService.discoverOpenapiUrl("service-a", new RouteDefinition())).verifyComplete();

		assertThat((Map<?, ?>) ReflectionTestUtils.getField(openapiService, "cache")).hasSize(1);
	}

	private void givenInstance(String host) {
		when(this.discoveryClient.getInstances("service-a"))
			.thenReturn(Flux.just(new DefaultServiceInstance(host, "service-a", host, 8080, false, Map.of())));
	}

}
