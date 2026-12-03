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

import java.util.Comparator;

import ch.nexsol.gateway.commons.redis.InstanceIndex;
import ch.nexsol.gateway.commons.redis.InstancePayloadReader;
import ch.nexsol.gateway.metrics.InstanceMetric;
import ch.nexsol.gateway.metrics.InstanceMetricsSnapshot;
import ch.nexsol.gateway.metrics.InstanceMetricsSource;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Mono;

import org.springframework.data.redis.core.ReactiveStringRedisTemplate;

/**
 * Reads the technical figures every instance published to Redis.
 * <p>
 * An instance that stops fades out on its own when its key expires, which is what makes
 * the list of rows a list of live instances rather than of every instance that ever ran.
 */
public class RedisInstanceMetricsSource implements InstanceMetricsSource {

	private static final Logger LOG = LoggerFactory.getLogger(RedisInstanceMetricsSource.class);

	private final InstancePayloadReader<InstanceMetric> reader;

	/**
	 * Creates the source reading the published figures.
	 * @param redisTemplate the reactive Redis template
	 * @param properties the Redis configuration
	 * @param objectMapper the mapper reading the published figures
	 */
	public RedisInstanceMetricsSource(ReactiveStringRedisTemplate redisTemplate, RedisMetricsProperties properties,
			ObjectMapper objectMapper) {
		this.reader = new InstancePayloadReader<>(
				new InstanceIndex(redisTemplate, properties.getInstanceKeyPrefix(), properties.getTimeToLive()),
				properties.getTimeout(), (payload) -> objectMapper.readValue(payload, InstanceMetric.class),
				"instance metrics", LOG);
	}

	@Override
	public Mono<InstanceMetricsSnapshot> collect() {
		return this.reader.read(
				(published) -> new InstanceMetricsSnapshot(
						InstancePayloadReader.coverage(published.size(), "no instance published its figures yet"),
						published.stream().sorted(Comparator.comparing(InstanceMetric::instanceId)).toList()),
				InstanceMetricsSnapshot::empty);
	}

}
