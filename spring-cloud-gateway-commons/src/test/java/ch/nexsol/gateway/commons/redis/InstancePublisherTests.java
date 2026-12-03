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
import java.util.concurrent.Callable;

import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.test.scheduler.VirtualTimeScheduler;

import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.ReactiveValueOperations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tests for {@link InstancePublisher}.
 */
class InstancePublisherTests {

	private static final String PREFIX = "gateway:things:";

	private static final Duration INTERVAL = Duration.ofSeconds(10);

	private static final Duration TIME_TO_LIVE = Duration.ofSeconds(45);

	private final FakeRedis redis = new FakeRedis();

	private final Logger log = mock(Logger.class);

	@Test
	void writesThePayloadUnderTheKeyOfThisInstanceAndRegistersIt() {
		InstancePublisher publisher = publisher(this.redis.template, () -> "payload");

		publisher.publish().block();

		assertThat(publisher.key()).isEqualTo("gateway:things:pod-a");
		assertThat(this.redis.strings).containsEntry("gateway:things:pod-a", "payload");
		assertThat(this.redis.sortedSets.get("gateway:things:@index")).containsKey("gateway:things:pod-a");
	}

	@Test
	@SuppressWarnings("unchecked")
	void writesWithTheConfiguredTimeToLive() {
		ReactiveStringRedisTemplate template = mock(ReactiveStringRedisTemplate.class);
		ReactiveValueOperations<String, String> values = mock(ReactiveValueOperations.class);
		when(template.opsForValue()).thenReturn(values);
		when(values.set(anyString(), anyString(), any(Duration.class))).thenReturn(Mono.just(true));

		publisher(template, () -> "payload").publish().block();

		verify(values).set("gateway:things:pod-a", "payload", TIME_TO_LIVE);
	}

	@Test
	void swallowsAPayloadThatCannotBeRenderedAndSaysSo() {
		InstancePublisher publisher = publisher(this.redis.template, () -> {
			throw new IllegalStateException("cannot render");
		});

		publisher.publish().block();

		assertThat(this.redis.strings).isEmpty();
		verify(this.log).warn("Could not publish the things of this instance to Redis: {}", "cannot render");
	}

	@Test
	@SuppressWarnings("unchecked")
	void swallowsARedisThatRefusesTheWrite() {
		ReactiveStringRedisTemplate template = mock(ReactiveStringRedisTemplate.class);
		ReactiveValueOperations<String, String> values = mock(ReactiveValueOperations.class);
		when(template.opsForValue()).thenReturn(values);
		when(values.set(anyString(), anyString(), any(Duration.class)))
			.thenReturn(Mono.error(new IllegalStateException("connection refused")));

		publisher(template, () -> "payload").publish().block();

		verify(this.log).warn("Could not publish the things of this instance to Redis: {}", "connection refused");
	}

	@Test
	void runsBetweenStartAndStop() {
		InstancePublisher publisher = publisher(this.redis.template, () -> "payload");
		assertThat(publisher.isRunning()).isFalse();

		publisher.start();
		assertThat(publisher.isRunning()).isTrue();

		publisher.stop();
		assertThat(publisher.isRunning()).isFalse();
	}

	@Test
	void stoppingBeforeStartingIsHarmless() {
		InstancePublisher publisher = publisher(this.redis.template, () -> "payload");

		publisher.stop();

		assertThat(publisher.isRunning()).isFalse();
	}

	@Test
	@SuppressWarnings("unchecked")
	void dropsTheTicksThatFindAPublicationPendingRatherThanStopping() {
		VirtualTimeScheduler clock = VirtualTimeScheduler.getOrSet();
		try {
			ReactiveStringRedisTemplate template = mock(ReactiveStringRedisTemplate.class);
			ReactiveValueOperations<String, String> values = mock(ReactiveValueOperations.class);
			when(template.opsForValue()).thenReturn(values);
			Sinks.One<Boolean> pending = Sinks.one();
			when(values.set(anyString(), anyString(), any(Duration.class))).thenReturn(pending.asMono(),
					Mono.just(true));
			InstancePublisher publisher = publisher(template, () -> "payload");

			publisher.start();
			try {
				clock.advanceTimeBy(INTERVAL.multipliedBy(40));
				assertThat(publisher.isRunning()).isTrue();

				pending.tryEmitValue(true);
				verify(values, times(2)).set(anyString(), anyString(), any(Duration.class));

				clock.advanceTimeBy(INTERVAL);
				verify(values, times(3)).set(anyString(), anyString(), any(Duration.class));
			}
			finally {
				publisher.stop();
			}
		}
		finally {
			VirtualTimeScheduler.reset();
		}
	}

	private InstancePublisher publisher(ReactiveStringRedisTemplate template, Callable<String> payload) {
		return new InstancePublisher(template, PREFIX, "pod-a", INTERVAL, TIME_TO_LIVE, payload, "things", this.log);
	}

}
