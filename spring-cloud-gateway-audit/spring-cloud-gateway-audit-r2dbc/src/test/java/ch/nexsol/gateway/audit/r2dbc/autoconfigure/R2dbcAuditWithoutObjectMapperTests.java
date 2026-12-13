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

package ch.nexsol.gateway.audit.r2dbc.autoconfigure;

import ch.nexsol.gateway.audit.autoconfigure.AuditAutoConfiguration;
import ch.nexsol.gateway.audit.r2dbc.R2dbcAuditEventPublisher;
import org.junit.jupiter.api.Test;

import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.r2dbc.autoconfigure.R2dbcAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Spring Boot 4 declares a Jackson 3 mapper only: a Jackson 2 {@code ObjectMapper} bean
 * is there when {@code spring-boot-jackson2} is, which nothing but an unrelated starter
 * brings.
 */
class R2dbcAuditWithoutObjectMapperTests {

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
		.withConfiguration(AutoConfigurations.of(R2dbcAutoConfiguration.class, AuditAutoConfiguration.class,
				R2dbcAuditAutoConfiguration.class))
		.withPropertyValues("spring.r2dbc.url=r2dbc:h2:mem:///audit",
				"spring.cloud.gateway.server.webflux.audit.provider=r2dbc");

	@Test
	void registersTheR2dbcPublisherWithoutAJackson2MapperBean() {
		this.runner.run((context) -> assertThat(context).hasSingleBean(R2dbcAuditEventPublisher.class));
	}

}
