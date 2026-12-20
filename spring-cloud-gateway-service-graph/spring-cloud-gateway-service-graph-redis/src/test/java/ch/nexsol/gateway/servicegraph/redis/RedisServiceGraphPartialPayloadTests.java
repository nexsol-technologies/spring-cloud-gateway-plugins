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

package ch.nexsol.gateway.servicegraph.redis;

import ch.nexsol.gateway.commons.redis.FakeRedis;
import ch.nexsol.gateway.servicegraph.GraphEdge;
import ch.nexsol.gateway.servicegraph.ServiceGraphSnapshot;
import ch.nexsol.gateway.servicegraph.autoconfigure.ServiceGraphAutoConfiguration;
import ch.nexsol.gateway.servicegraph.redis.autoconfigure.RedisServiceGraphAutoConfiguration;
import org.junit.jupiter.api.Test;

import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reads, with the source the auto-configuration builds, what an instance of another
 * version published: the instances of a fleet being upgraded share one Redis, and an edge
 * written before a figure existed does not carry it.
 */
class RedisServiceGraphPartialPayloadTests {

	private static final String PREFIX = "gateway:service-graph:";

	private final FakeRedis redis = new FakeRedis();

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
		.withConfiguration(
				AutoConfigurations.of(RedisServiceGraphAutoConfiguration.class, ServiceGraphAutoConfiguration.class))
		.withBean(ReactiveStringRedisTemplate.class, () -> this.redis.template)
		.withPropertyValues("spring.cloud.gateway.server.webflux.service-graph.provider=redis");

	@Test
	void publishesWithoutAJackson2MapperBean() {
		this.runner.run((context) -> assertThat(context).hasSingleBean(RedisServiceGraphPublisher.class));
	}

	@Test
	void readsAnEdgeWithoutOneOfItsFiguresAsZero() {
		this.redis.strings.put(PREFIX + "pod-old", """
				[{"from":"web","to":"orders","routeId":"orders-route","calls":3,"errors":1}]""");
		this.redis.registered(PREFIX + "@index", PREFIX + "pod-old", System.currentTimeMillis());

		this.runner.run((context) -> {
			ServiceGraphSnapshot snapshot = context.getBean(RedisServiceGraphSource.class).collect().block();

			assertThat(snapshot.edges()).containsExactly(new GraphEdge("web", "orders", "orders-route", 3, 0, 1));
		});
	}

	@Test
	void readsAnEdgeCarryingAFigureItDoesNotKnow() {
		this.redis.strings.put(PREFIX + "pod-new", """
				[{"from":"web","to":"orders","routeId":"orders-route","calls":3,"clientErrors":2,"errors":1,
				"timeouts":4}]""");
		this.redis.registered(PREFIX + "@index", PREFIX + "pod-new", System.currentTimeMillis());

		this.runner.run((context) -> {
			ServiceGraphSnapshot snapshot = context.getBean(RedisServiceGraphSource.class).collect().block();

			assertThat(snapshot.edges()).containsExactly(new GraphEdge("web", "orders", "orders-route", 3, 2, 1));
		});
	}

}
