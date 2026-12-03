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

import org.slf4j.Logger;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import org.springframework.data.redis.core.ReactiveStringRedisTemplate;

/**
 * Publishes what this instance holds under a key of its own, on a fixed interval, and
 * registers that key in the {@link InstanceIndex} of its prefix so the other instances
 * can read it back with an {@link InstancePayloadReader}.
 * <p>
 * Each instance writes its own key and never touches the others', which is what keeps
 * concurrent writers from stepping on each other without any locking. The key carries a
 * time to live: an instance that stops publishing fades out on its own.
 */
public final class InstancePublisher {

	private final ReactiveStringRedisTemplate redisTemplate;

	private final String key;

	private final InstanceIndex index;

	private final Duration publishInterval;

	private final Duration timeToLive;

	private final Callable<String> payload;

	private final Logger log;

	private final String failure;

	private volatile Disposable subscription;

	/**
	 * Creates the publisher.
	 * @param redisTemplate the reactive Redis template
	 * @param keyPrefix the prefix of the key, to which the instance id is appended
	 * @param instanceId the id of the running instance
	 * @param publishInterval how often the payload is published
	 * @param timeToLive how long a published key survives
	 * @param payload renders what this instance publishes, called once per publication
	 * @param subject what is published, as the log messages name it, such as
	 * {@code "route metrics"}
	 * @param log the logger of the caller, so the messages keep the category they are
	 * filtered and alerted on
	 */
	public InstancePublisher(ReactiveStringRedisTemplate redisTemplate, String keyPrefix, String instanceId,
			Duration publishInterval, Duration timeToLive, Callable<String> payload, String subject, Logger log) {
		this.redisTemplate = redisTemplate;
		this.key = keyPrefix + instanceId;
		this.index = new InstanceIndex(redisTemplate, keyPrefix, timeToLive);
		this.publishInterval = publishInterval;
		this.timeToLive = timeToLive;
		this.payload = payload;
		this.log = log;
		this.failure = "Could not publish the " + subject + " of this instance to Redis: {}";
	}

	/**
	 * Publishes on every interval until {@link #stop()} is called.
	 */
	public void start() {
		// A tick that finds the previous publication still pending is dropped. An
		// interval
		// fails with an overflow error on a tick nobody asked for, which ends the flux
		// for
		// good: a Redis that stops answering for a while would stop the publication until
		// the gateway is restarted. The prefetch of one holds a single tick back while a
		// publication is pending, rather than a queue of them replayed in a burst.
		this.subscription = Flux.interval(this.publishInterval)
			.onBackpressureDrop()
			.concatMap((tick) -> publish(), 1)
			.subscribe();
	}

	/**
	 * Stops publishing.
	 */
	public void stop() {
		Disposable current = this.subscription;
		if (current != null) {
			current.dispose();
		}
	}

	/**
	 * Says whether the publication runs.
	 * @return whether {@link #start()} was called and {@link #stop()} was not since
	 */
	public boolean isRunning() {
		Disposable current = this.subscription;
		return current != null && !current.isDisposed();
	}

	/**
	 * Writes the payload under the key of this instance and registers the key in the
	 * index.
	 * <p>
	 * A failure is logged and swallowed: publishing must never take the gateway down, and
	 * the next tick will try again.
	 * @return a mono completing once the key is written
	 */
	public Mono<Void> publish() {
		return Mono.fromCallable(this.payload)
			.flatMap((rendered) -> this.redisTemplate.opsForValue().set(this.key, rendered, this.timeToLive))
			.then(Mono.defer(() -> this.index.register(this.key)))
			.onErrorResume((ex) -> {
				this.log.warn(this.failure, ex.getMessage());
				return Mono.empty();
			})
			.then();
	}

	/**
	 * The key this instance publishes under.
	 * @return the key prefix followed by the instance id
	 */
	public String key() {
		return this.key;
	}

}
