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
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

import org.slf4j.Logger;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import org.springframework.util.function.ThrowingFunction;

/**
 * Reads back what every instance published with an {@link InstancePublisher}: the
 * payloads the {@link InstanceIndex} lists, parsed, then consolidated into one result.
 * <p>
 * A payload that cannot be parsed is skipped with a warning rather than costing what
 * every other instance published. A Redis that fails, or does not answer within the
 * timeout, is reported through the result built for an unavailable Redis rather than as
 * an error.
 *
 * @param <T> what one instance publishes
 */
public final class InstancePayloadReader<T> {

	/**
	 * What a reading says in place of its coverage when Redis could not be read.
	 */
	public static final String UNAVAILABLE = "Redis unavailable";

	private final InstanceIndex index;

	private final Duration timeout;

	private final ThrowingFunction<String, T> parser;

	private final Logger log;

	private final String readFailure;

	private final String unreadable;

	/**
	 * Creates the reader.
	 * @param index the index the instances register their keys in
	 * @param timeout how long to wait for Redis before reporting it unavailable
	 * @param parser reads the payload one instance published
	 * @param subject what is read, as the log messages name it, such as
	 * {@code "route metrics"}
	 * @param log the logger of the caller, so the messages keep the category they are
	 * filtered and alerted on
	 */
	public InstancePayloadReader(InstanceIndex index, Duration timeout, ThrowingFunction<String, T> parser,
			String subject, Logger log) {
		this.index = index;
		this.timeout = timeout;
		this.parser = parser;
		this.log = log;
		this.readFailure = "Could not read the " + subject + " from Redis: {}";
		this.unreadable = "Ignoring an unreadable " + subject + " entry: {}";
	}

	/**
	 * Reads what every instance published and consolidates it.
	 * @param <R> the consolidated result
	 * @param consolidate builds the result from the payloads that could be parsed, one
	 * per instance
	 * @param unavailable builds the result reported when Redis could not be read, from
	 * the coverage to show
	 * @return the consolidated result, never an error
	 */
	public <R> Mono<R> read(Function<List<T>, R> consolidate, Function<String, R> unavailable) {
		return this.index.values()
			.timeout(this.timeout)
			// Parsing and merging every instance's payload is CPU work, and anything done
			// above this line runs on the Lettuce connection's event loop, delaying every
			// other Redis command the gateway issues on it: the payloads are collected as
			// the text they arrive as, and only parsed below.
			.publishOn(Schedulers.boundedElastic())
			.map((payloads) -> consolidate.apply(parse(payloads)))
			.onErrorResume((ex) -> {
				this.log.warn(this.readFailure, ex.getMessage());
				return Mono.just(unavailable.apply(UNAVAILABLE));
			});
	}

	/**
	 * Names how many instances a consolidated result covers.
	 * @param instances the number of instances whose payload could be read
	 * @param noneYet what to say when there is none
	 * @return {@code noneYet}, or the number of instances followed by {@code via Redis}
	 */
	public static String coverage(int instances, String noneYet) {
		if (instances == 0) {
			return noneYet;
		}
		return instances + ((instances == 1) ? " instance" : " instances") + ", via Redis";
	}

	private List<T> parse(List<String> payloads) {
		List<T> parsed = new ArrayList<>(payloads.size());
		for (String payload : payloads) {
			try {
				parsed.add(Objects.requireNonNull(this.parser.applyWithException(payload), "the entry is null"));
			}
			catch (Exception ex) {
				// A key written by an older version, or by something else entirely, must
				// not
				// cost what every other instance published.
				this.log.warn(this.unreadable, ex.getMessage());
			}
		}
		return parsed;
	}

}
