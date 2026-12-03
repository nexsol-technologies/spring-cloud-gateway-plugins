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

import java.util.List;

import ch.nexsol.gateway.commons.redis.InstanceIndex;
import ch.nexsol.gateway.commons.redis.InstancePayloadReader;
import ch.nexsol.gateway.servicegraph.GraphEdge;
import ch.nexsol.gateway.servicegraph.ServiceGraphSnapshot;
import ch.nexsol.gateway.servicegraph.ServiceGraphSource;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Mono;

import org.springframework.data.redis.core.ReactiveStringRedisTemplate;

/**
 * Consolidates the edges every instance published into Redis.
 * <p>
 * Reading is cheap and needs no instance to be reachable: an instance that is busy, or
 * behind a closed network, still counts through what it last published. The graph lags by
 * at most one publish interval, which is the trade for not calling anyone.
 * <p>
 * The keys are read from the index the instances register in &mdash; see
 * {@link InstanceIndex} &mdash; so what else Redis holds costs a reading nothing.
 */
public class RedisServiceGraphSource implements ServiceGraphSource {

	private static final Logger LOG = LoggerFactory.getLogger(RedisServiceGraphSource.class);

	private static final TypeReference<List<GraphEdge>> EDGE_LIST = new TypeReference<>() {
	};

	private final InstancePayloadReader<List<GraphEdge>> reader;

	/**
	 * Creates the source reading the published edges.
	 * @param redisTemplate the reactive Redis template
	 * @param properties the Redis configuration
	 * @param objectMapper the mapper reading the published edges
	 */
	public RedisServiceGraphSource(ReactiveStringRedisTemplate redisTemplate, RedisServiceGraphProperties properties,
			ObjectMapper objectMapper) {
		this.reader = new InstancePayloadReader<>(
				new InstanceIndex(redisTemplate, properties.getKeyPrefix(), properties.getTimeToLive()),
				properties.getTimeout(), (payload) -> objectMapper.readValue(payload, EDGE_LIST), "service graph", LOG);
	}

	@Override
	public Mono<ServiceGraphSnapshot> collect() {
		return this.reader.read((published) -> ServiceGraphSnapshot.of(
				InstancePayloadReader.coverage(published.size(), "no instance published its graph yet"),
				published.stream().flatMap(List::stream).toList()), ServiceGraphSnapshot::empty);
	}

}
