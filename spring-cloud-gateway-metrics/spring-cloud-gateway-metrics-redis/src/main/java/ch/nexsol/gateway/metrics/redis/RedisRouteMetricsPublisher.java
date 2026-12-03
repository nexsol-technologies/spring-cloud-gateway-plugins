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

import ch.nexsol.gateway.commons.InstanceIdentity;
import ch.nexsol.gateway.commons.redis.InstancePublisher;
import ch.nexsol.gateway.metrics.LocalRouteMetricsSource;
import ch.nexsol.gateway.metrics.RouteMetricsAggregator;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Mono;

import org.springframework.context.SmartLifecycle;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;

/**
 * Publishes what this instance counted into Redis, so the other instances can read it.
 * <p>
 * Each instance writes its own key and never touches the others', which is what keeps
 * concurrent writers from stepping on each other without any locking. The key carries a
 * time to live: an instance that stops publishing fades out of the figures on its own,
 * which is how a replaced pod stops being counted.
 */
public class RedisRouteMetricsPublisher implements SmartLifecycle {

	private static final Logger LOG = LoggerFactory.getLogger(RedisRouteMetricsPublisher.class);

	private final InstancePublisher publisher;

	/**
	 * Creates the publisher.
	 * @param redisTemplate the reactive Redis template
	 * @param localSource the source reading this instance's meter registry
	 * @param properties the Redis configuration
	 * @param objectMapper the mapper rendering the figures
	 * @param identity the identity of the running instance
	 */
	public RedisRouteMetricsPublisher(ReactiveStringRedisTemplate redisTemplate, LocalRouteMetricsSource localSource,
			RedisMetricsProperties properties, ObjectMapper objectMapper, InstanceIdentity identity) {
		this.publisher = new InstancePublisher(redisTemplate, properties.getKeyPrefix(), identity.id(),
				properties.getPublishInterval(), properties.getTimeToLive(),
				() -> objectMapper.writeValueAsString(RouteMetricsAggregator.merge(localSource.read())),
				"route metrics", LOG);
	}

	@Override
	public void start() {
		this.publisher.start();
	}

	@Override
	public void stop() {
		this.publisher.stop();
	}

	@Override
	public boolean isRunning() {
		return this.publisher.isRunning();
	}

	/**
	 * Writes the figures of this instance under its own key.
	 * <p>
	 * A failure is logged and swallowed: publishing metrics must never take the gateway
	 * down, and the next tick will try again.
	 * @return a mono completing once the key is written
	 */
	public Mono<Void> publish() {
		return this.publisher.publish();
	}

	/**
	 * @return the key this instance publishes under
	 */
	public String key() {
		return this.publisher.key();
	}

}
