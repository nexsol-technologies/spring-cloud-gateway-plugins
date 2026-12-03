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

package ch.nexsol.gateway.commons.redis;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;

import org.springframework.data.domain.Range;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.ReactiveValueOperations;
import org.springframework.data.redis.core.ReactiveZSetOperations;
import org.springframework.util.function.ThrowingFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tests for {@link InstancePayloadReader}.
 */
class InstancePayloadReaderTests {

	private static final String PREFIX = "gateway:things:";

	private static final Duration TIME_TO_LIVE = Duration.ofSeconds(45);

	private static final Duration TIMEOUT = Duration.ofSeconds(5);

	private final FakeRedis redis = new FakeRedis();

	private final Logger log = mock(Logger.class);

	@Test
	void handsEveryReadablePayloadToTheConsolidation() {
		published("pod-a", "1");
		published("pod-b", "2");

		List<Integer> read = reader(Integer::valueOf).read((payloads) -> payloads, (coverage) -> List.<Integer>of())
			.block();

		assertThat(read).containsExactlyInAnyOrder(1, 2);
	}

	@Test
	void skipsAnUnreadablePayloadAndSaysSo() {
		published("pod-a", "1");
		published("pod-b", "not a number");

		List<Integer> read = reader(Integer::valueOf).read((payloads) -> payloads, (coverage) -> List.<Integer>of())
			.block();

		assertThat(read).containsExactly(1);
		verify(this.log).warn("Ignoring an unreadable things entry: {}", "For input string: \"not a number\"");
	}

	@Test
	void skipsAPayloadThatParsesToNothing() {
		published("pod-a", "1");
		published("pod-b", "null");

		List<Integer> read = reader((payload) -> "null".equals(payload) ? null : Integer.valueOf(payload))
			.read((payloads) -> payloads, (coverage) -> List.<Integer>of())
			.block();

		assertThat(read).containsExactly(1);
	}

	@Test
	void reportsRedisUnavailableRatherThanFailing() {
		this.redis.indexDenied = true;

		String coverage = reader(Integer::valueOf).read((payloads) -> "read", (unavailable) -> unavailable).block();

		assertThat(coverage).isEqualTo("Redis unavailable");
		verify(this.log).warn(eq("Could not read the things from Redis: {}"), anyString());
	}

	@Test
	void reportsAFailingConsolidationAsRedisUnavailable() {
		published("pod-a", "1");

		String coverage = reader(Integer::valueOf).read((payloads) -> {
			throw new IllegalStateException("merge failed");
		}, (unavailable) -> unavailable).block();

		assertThat(coverage).isEqualTo("Redis unavailable");
	}

	@Test
	@SuppressWarnings("unchecked")
	void givesUpOnARedisThatNeverAnswersOnceTheTimeoutPassed() {
		ReactiveStringRedisTemplate template = mock(ReactiveStringRedisTemplate.class);
		ReactiveZSetOperations<String, String> sets = mock(ReactiveZSetOperations.class);
		when(template.opsForZSet()).thenReturn(sets);
		when(sets.rangeByScore(anyString(), any(Range.class))).thenReturn(Flux.never());
		InstancePayloadReader<Integer> reader = new InstancePayloadReader<>(
				new InstanceIndex(template, PREFIX, TIME_TO_LIVE), TIMEOUT, Integer::valueOf, "things", this.log);

		StepVerifier.withVirtualTime(() -> reader.read((payloads) -> "read", (unavailable) -> unavailable))
			.expectSubscription()
			.expectNoEvent(TIMEOUT.minusMillis(1))
			.thenAwait(Duration.ofMillis(1))
			.expectNext("Redis unavailable")
			.expectComplete()
			.verify(Duration.ofSeconds(5));
	}

	@Test
	@SuppressWarnings("unchecked")
	void parsesAndConsolidatesOffTheThreadTheReplyArrivedOn() {
		Scheduler replyThread = Schedulers.newSingle("fake-lettuce-event-loop");
		try {
			ReactiveStringRedisTemplate template = mock(ReactiveStringRedisTemplate.class);
			ReactiveZSetOperations<String, String> sets = mock(ReactiveZSetOperations.class);
			ReactiveValueOperations<String, String> values = mock(ReactiveValueOperations.class);
			when(template.opsForZSet()).thenReturn(sets);
			when(template.opsForValue()).thenReturn(values);
			when(sets.rangeByScore(anyString(), any(Range.class))).thenReturn(Flux.just(PREFIX + "pod-a"));
			when(values.multiGet(any())).thenAnswer(
					(call) -> Mono.just(call.<Collection<String>>getArgument(0).stream().map((key) -> "1").toList())
						.publishOn(replyThread));
			Set<String> threads = ConcurrentHashMap.newKeySet();
			InstancePayloadReader<Integer> reader = new InstancePayloadReader<>(
					new InstanceIndex(template, PREFIX, TIME_TO_LIVE), TIMEOUT, (payload) -> {
						threads.add(Thread.currentThread().getName());
						return Integer.valueOf(payload);
					}, "things", this.log);

			String consolidatedOn = reader.read((payloads) -> Thread.currentThread().getName(), (unavailable) -> "")
				.block(Duration.ofSeconds(5));

			assertThat(threads).isNotEmpty().noneMatch((name) -> name.startsWith("fake-lettuce-event-loop"));
			assertThat(consolidatedOn).doesNotStartWith("fake-lettuce-event-loop");
		}
		finally {
			replyThread.dispose();
		}
	}

	@Test
	void namesTheInstancesItCovers() {
		assertThat(InstancePayloadReader.coverage(0, "nothing yet")).isEqualTo("nothing yet");
		assertThat(InstancePayloadReader.coverage(1, "nothing yet")).isEqualTo("1 instance, via Redis");
		assertThat(InstancePayloadReader.coverage(3, "nothing yet")).isEqualTo("3 instances, via Redis");
	}

	private void published(String instanceId, String payload) {
		this.redis.strings.put(PREFIX + instanceId, payload);
		this.redis.registered(PREFIX + "@index", PREFIX + instanceId, System.currentTimeMillis());
	}

	private InstancePayloadReader<Integer> reader(ThrowingFunction<String, Integer> parser) {
		return new InstancePayloadReader<>(new InstanceIndex(this.redis.template, PREFIX, TIME_TO_LIVE), TIMEOUT,
				parser, "things", this.log);
	}

}
