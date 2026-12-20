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

package ch.nexsol.gateway.metrics.redis;

import java.util.List;

import ch.nexsol.gateway.commons.redis.FakeRedis;
import ch.nexsol.gateway.metrics.InstanceMetric;
import ch.nexsol.gateway.metrics.InstanceMetric.InstanceInstrumentation;
import ch.nexsol.gateway.metrics.InstanceMetric.JvmStats;
import ch.nexsol.gateway.metrics.InstanceMetric.NettyStats;
import ch.nexsol.gateway.metrics.InstanceMetric.SystemStats;
import ch.nexsol.gateway.metrics.InstanceMetricsSnapshot;
import ch.nexsol.gateway.metrics.RouteMetric;
import ch.nexsol.gateway.metrics.RouteMetricsSnapshot;
import ch.nexsol.gateway.metrics.autoconfigure.MetricsAutoConfiguration;
import ch.nexsol.gateway.metrics.redis.autoconfigure.RedisMetricsAutoConfiguration;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reads, with the sources the auto-configuration builds, what an instance of another
 * version published: the instances of a fleet being upgraded share one Redis, and figures
 * written before one of them existed do not carry it.
 */
class RedisMetricsPartialPayloadTests {

	private static final String ROUTES = "gateway:metrics:";

	private static final String INSTANCES = "gateway:instances:";

	private final FakeRedis redis = new FakeRedis();

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
		.withConfiguration(AutoConfigurations.of(RedisMetricsAutoConfiguration.class, MetricsAutoConfiguration.class))
		.withBean(ReactiveStringRedisTemplate.class, () -> this.redis.template)
		.withPropertyValues("spring.cloud.gateway.server.webflux.metrics.provider=redis");

	@Test
	void publishesWithoutAJackson2MapperBean() {
		this.runner.run((context) -> assertThat(context).hasSingleBean(RedisRouteMetricsPublisher.class)
			.hasSingleBean(RedisInstanceMetricsPublisher.class));
	}

	@Test
	void readsRouteFiguresWithoutOneOfThemAsZero() {
		this.redis.strings.put(ROUTES + "pod-old", """
				[{"routeId":"orders-route","uri":"lb://orders","count":4,"avgMs":12.5,"maxMs":40.0,"errorCount":1,
				"errorRate":0.25}]""");
		this.redis.registered(ROUTES + "@index", ROUTES + "pod-old", System.currentTimeMillis());

		this.runner.run((context) -> {
			RouteMetricsSnapshot snapshot = context.getBean(RedisRouteMetricsSource.class).collect().block();

			assertThat(snapshot.metrics())
				.containsExactly(new RouteMetric("orders-route", "lb://orders", 4, 12.5, 40.0, 0, 0.0, 1, 0.25));
		});
	}

	@Test
	void readsInstanceFiguresWithoutOneOfThemAsZero() {
		JsonMapper mapper = JsonMapper.builder().build();
		ObjectNode published = mapper.valueToTree(new InstanceMetric("pod-old", null, 180,
				new JvmStats(1000, 4000, 50, 0.01, 12.0, 3, 40, 55, 20), new SystemStats(0.2, 0.4, 1.5, 8, 100, 1024),
				new NettyStats(0, 8), List.of(), new InstanceInstrumentation(true, true)));
		published.remove("uptimeSeconds");
		((ObjectNode) published.get("jvm")).remove("gcPauseCount");
		((ObjectNode) published.get("instrumentation")).remove("httpClient");
		this.redis.strings.put(INSTANCES + "pod-old", mapper.writeValueAsString(published));
		this.redis.registered(INSTANCES + "@index", INSTANCES + "pod-old", System.currentTimeMillis());

		this.runner.run((context) -> {
			InstanceMetricsSnapshot snapshot = context.getBean(RedisInstanceMetricsSource.class).collect().block();

			assertThat(snapshot.instances()).filteredOn((instance) -> "pod-old".equals(instance.instanceId()))
				.containsExactly(
						new InstanceMetric("pod-old", null, 0, new JvmStats(1000, 4000, 50, 0.01, 12.0, 0, 40, 55, 20),
								new SystemStats(0.2, 0.4, 1.5, 8, 100, 1024), new NettyStats(0, 8), List.of(),
								new InstanceInstrumentation(true, false)));
		});
	}

}
