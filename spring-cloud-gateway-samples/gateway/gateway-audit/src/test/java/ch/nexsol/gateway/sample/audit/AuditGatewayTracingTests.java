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

package ch.nexsol.gateway.sample.audit;

import ch.nexsol.gateway.sample.audit.AuditGatewayApplicationTests.CaptureConfiguration;
import ch.nexsol.gateway.sample.audit.AuditGatewayApplicationTests.CapturedEvents;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.reactive.server.WebTestClient;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The sample audits the trace group, so every event carries the trace id of its exchange,
 * which takes a tracer actually wired into the application.
 */
@SpringBootTest
@AutoConfigureWebTestClient
@Import(CaptureConfiguration.class)
class AuditGatewayTracingTests {

	@Autowired
	WebTestClient webTestClient;

	@Autowired
	CapturedEvents capturedEvents;

	@Test
	void shouldAuditTheTraceIdOfTheExchange() {
		this.capturedEvents.clear();

		this.webTestClient.get().uri("/audited/sample").exchange();

		assertThat(this.capturedEvents.attributes()).hasSize(1)
			.first()
			.satisfies((attributes) -> assertThat(attributes.get("trace.id")).matches("[0-9a-f]{16,32}"));
	}

}
