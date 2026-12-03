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

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import ch.nexsol.gateway.servicegraph.GraphEdge;
import ch.nexsol.gateway.servicegraph.ServiceGraphSnapshot;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;

import org.springframework.data.domain.Range;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.ReactiveValueOperations;
import org.springframework.data.redis.core.ReactiveZSetOperations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Tests that {@link RedisServiceGraphSource} leaves the thread the Redis reply arrives
 * on, and gives up on a Redis that never answers.
 */
class RedisServiceGraphSourceReadOffTheConnectionTests {

	private static final String REPLY_THREAD = "fake-lettuce-event-loop";

	private final ThreadRecordingObjectMapper objectMapper = new ThreadRecordingObjectMapper();

	private Scheduler replyThread;

	private ReactiveStringRedisTemplate redisTemplate;

	private ReactiveValueOperations<String, String> valueOperations;

	private ReactiveZSetOperations<String, String> zSetOperations;

	@BeforeEach
	@SuppressWarnings("unchecked")
	void setUp() {
		this.replyThread = Schedulers.newSingle(REPLY_THREAD);
		this.redisTemplate = mock(ReactiveStringRedisTemplate.class);
		this.valueOperations = mock(ReactiveValueOperations.class);
		this.zSetOperations = mock(ReactiveZSetOperations.class);
		when(this.redisTemplate.opsForValue()).thenReturn(this.valueOperations);
		when(this.redisTemplate.opsForZSet()).thenReturn(this.zSetOperations);
	}

	@AfterEach
	void tearDown() {
		this.replyThread.dispose();
	}

	@Test
	void parsesTheEdgesOffTheThreadTheReplyArrivedOn() throws Exception {
		Map<String, String> byKey = Map.of("gateway:service-graph:pod-a", new ObjectMapper()
			.writeValueAsString(List.of(new GraphEdge("web", "orders", "orders-route", 3, 0, 1))));
		when(this.zSetOperations.rangeByScore(anyString(), any(Range.class)))
			.thenReturn(Flux.fromIterable(byKey.keySet()));
		// Lettuce delivers a reply on its connection's event loop.
		when(this.valueOperations.multiGet(any())).thenAnswer((invocation) -> Mono
			.just(invocation.<Collection<String>>getArgument(0).stream().map(byKey::get).toList())
			.publishOn(this.replyThread));

		ServiceGraphSnapshot snapshot = source().collect().block(Duration.ofSeconds(5));

		assertThat(snapshot.edges()).hasSize(1);
		assertThat(this.objectMapper.threads).isNotEmpty().noneMatch((name) -> name.startsWith(REPLY_THREAD));
	}

	@Test
	void reportsRedisUnavailableWhenTheEdgesNeverArrive() {
		when(this.zSetOperations.rangeByScore(anyString(), any(Range.class))).thenReturn(Flux.never());

		StepVerifier.withVirtualTime(() -> source().collect())
			.expectSubscription()
			.expectNoEvent(Duration.ofMillis(4900))
			.thenAwait(Duration.ofMillis(100))
			.assertNext((snapshot) -> {
				assertThat(snapshot.edges()).isEmpty();
				assertThat(snapshot.coverage()).isEqualTo("Redis unavailable");
			})
			.expectComplete()
			.verify(Duration.ofSeconds(5));
	}

	private RedisServiceGraphSource source() {
		return new RedisServiceGraphSource(this.redisTemplate, new RedisServiceGraphProperties(), this.objectMapper);
	}

	/**
	 * Records the thread every payload was parsed on.
	 */
	@SuppressWarnings("serial")
	private static final class ThreadRecordingObjectMapper extends ObjectMapper {

		private final Set<String> threads = ConcurrentHashMap.newKeySet();

		@Override
		public <T> T readValue(String content, TypeReference<T> valueTypeRef) throws JsonProcessingException {
			this.threads.add(Thread.currentThread().getName());
			return super.readValue(content, valueTypeRef);
		}

	}

}
