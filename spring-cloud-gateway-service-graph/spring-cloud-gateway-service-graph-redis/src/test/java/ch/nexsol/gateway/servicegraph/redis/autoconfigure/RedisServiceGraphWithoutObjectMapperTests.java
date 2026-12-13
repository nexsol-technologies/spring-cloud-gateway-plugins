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

package ch.nexsol.gateway.servicegraph.redis.autoconfigure;

import ch.nexsol.gateway.servicegraph.autoconfigure.ServiceGraphAutoConfiguration;
import ch.nexsol.gateway.servicegraph.redis.RedisServiceGraphPublisher;
import ch.nexsol.gateway.servicegraph.redis.RedisServiceGraphSource;
import org.junit.jupiter.api.Test;

import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.data.redis.autoconfigure.DataRedisReactiveAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Spring Boot 4 declares a Jackson 3 mapper only: a Jackson 2 {@code ObjectMapper} bean
 * is there when {@code spring-boot-jackson2} is, which nothing but an unrelated starter
 * brings.
 */
class RedisServiceGraphWithoutObjectMapperTests {

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
		.withConfiguration(AutoConfigurations.of(DataRedisReactiveAutoConfiguration.class,
				RedisServiceGraphAutoConfiguration.class, ServiceGraphAutoConfiguration.class))
		.withBean(ReactiveRedisConnectionFactory.class, () -> mock(ReactiveRedisConnectionFactory.class))
		.withPropertyValues("spring.cloud.gateway.server.webflux.service-graph.provider=redis");

	@Test
	void registersTheRedisSourceAndPublisherWithoutAJackson2MapperBean() {
		this.runner.run((context) -> assertThat(context).hasSingleBean(RedisServiceGraphSource.class)
			.hasSingleBean(RedisServiceGraphPublisher.class));
	}

}
