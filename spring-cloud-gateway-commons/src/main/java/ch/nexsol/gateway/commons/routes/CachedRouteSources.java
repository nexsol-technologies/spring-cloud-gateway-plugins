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

package ch.nexsol.gateway.commons.routes;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import reactor.core.publisher.Mono;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cloud.gateway.event.RefreshRoutesEvent;
import org.springframework.cloud.gateway.route.RouteDefinitionLocator;
import org.springframework.context.ApplicationListener;

/**
 * The read of every route definition source, kept until the gateway refreshes its routes:
 * the gateway itself reads its sources on a {@link RefreshRoutesEvent} only, and a read
 * is a database query, a registry walk or probes of the services.
 * <p>
 * Callers arriving while a read runs share it. A refresh landing during a read leaves it
 * to the callers already waiting on it, and the next caller starts a new one. A read
 * missing a source is kept for {@link #RETRY_UNREADABLE} only, then the sources are read
 * again.
 * <p>
 * Nothing is kept until a first {@link RefreshRoutesEvent} has been received, which the
 * gateway publishes once its context is refreshed: an instance that is not a bean is told
 * of no change and reads the sources on every call.
 */
public class CachedRouteSources implements ApplicationListener<RefreshRoutesEvent> {

	/**
	 * How long a read missing a source is served before the sources are read again. A
	 * source that does not answer holds each read for the whole
	 * {@link RouteDefinitionSources#SOURCE_TIMEOUT}; with no delay, every caller would
	 * wait that long and query every other source again while it is down.
	 */
	public static final Duration RETRY_UNREADABLE = Duration.ofSeconds(10);

	// This exact value is the one Reactor reads as "never expires"; any other is a delay
	// it schedules.
	private static final Duration FOREVER = Duration.ofMillis(Long.MAX_VALUE);

	private final ObjectProvider<RouteDefinitionLocator> locators;

	private final AtomicReference<Mono<List<RouteSourceRead>>> read = new AtomicReference<>();

	private volatile boolean toldOfRouteChanges;

	/**
	 * Creates the cache over every route definition source in the context.
	 * @param locators the provider over every {@link RouteDefinitionLocator} bean
	 */
	public CachedRouteSources(ObjectProvider<RouteDefinitionLocator> locators) {
		this.locators = locators;
	}

	/**
	 * What each source gave, in locator order, read once per state of the routes.
	 * @return the read of every source
	 */
	public Mono<List<RouteSourceRead>> read() {
		return Mono.defer(() -> {
			if (!this.toldOfRouteChanges) {
				return readSources();
			}
			return this.read.updateAndGet((cached) -> (cached != null) ? cached
					: readSources().cache((reads) -> complete(reads) ? FOREVER : RETRY_UNREADABLE,
							(ex) -> Duration.ZERO, () -> Duration.ZERO));
		});
	}

	@Override
	public void onApplicationEvent(RefreshRoutesEvent event) {
		this.toldOfRouteChanges = true;
		this.read.set(null);
	}

	private Mono<List<RouteSourceRead>> readSources() {
		return RouteDefinitionSources.readAll(this.locators).collectList();
	}

	private static boolean complete(List<RouteSourceRead> reads) {
		return reads.stream().noneMatch(RouteSourceRead::failed);
	}

}
