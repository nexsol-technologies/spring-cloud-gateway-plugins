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

package ch.nexsol.gateway.sample.filters;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.test.web.reactive.server.WebTestClient;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The {@code CorrelationId} web filter the sample enables writes the trace id of the
 * exchange on the response, which takes a tracer actually wired into the application.
 */
@SpringBootTest
@AutoConfigureWebTestClient
class FiltersGatewayTracingTests {

	@Autowired
	WebTestClient webTestClient;

	@Test
	void shouldAnswerWithTheTraceIdOfTheExchange() {
		this.webTestClient.get()
			.uri("/authorization/sample")
			.headers((headers) -> headers.setBasicAuth("user", "user"))
			.exchange()
			.expectHeader()
			.value("x-correlation-id", (value) -> assertThat(value).matches("[0-9a-f]{16,32}"));
	}

}
