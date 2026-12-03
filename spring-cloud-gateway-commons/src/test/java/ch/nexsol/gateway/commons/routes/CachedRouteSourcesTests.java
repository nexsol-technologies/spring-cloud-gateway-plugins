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
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.test.scheduler.VirtualTimeScheduler;

import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.cloud.gateway.event.RefreshRoutesEvent;
import org.springframework.cloud.gateway.route.RouteDefinition;
import org.springframework.cloud.gateway.route.RouteDefinitionLocator;

import static org.assertj.core.api.Assertions.assertThat;

class CachedRouteSourcesTests {

	private static final Duration TIMEOUT = Duration.ofSeconds(5);

	private final CountingRouteDefinitionLocator source = new CountingRouteDefinitionLocator();

	private final CachedRouteSources cache = cache(this.source);

	@Test
	void readsOnEveryCallUntilToldOfARouteChange() {
		read();
		read();
		assertThat(this.source.reads()).isEqualTo(2);
	}

	@Test
	void readsOncePerRefreshOfTheRoutes() {
		this.cache.onApplicationEvent(new RefreshRoutesEvent(this));
		assertThat(ids(read())).containsExactly("books");
		read();
		this.source.declare(Mono.just(List.of("orders")));
		this.cache.onApplicationEvent(new RefreshRoutesEvent(this));
		assertThat(ids(read())).containsExactly("orders");
		read();
		assertThat(this.source.reads()).isEqualTo(2);
	}

	@Test
	void callersArrivingDuringAReadShareIt() {
		Sinks.One<List<String>> answer = Sinks.one();
		this.source.declare(answer.asMono());
		this.cache.onApplicationEvent(new RefreshRoutesEvent(this));
		Mono<List<RouteSourceRead>> first = this.cache.read().cache();
		Mono<List<RouteSourceRead>> second = this.cache.read().cache();
		first.subscribe();
		second.subscribe();
		answer.tryEmitValue(List.of("books"));
		assertThat(ids(first.block(TIMEOUT))).containsExactly("books");
		assertThat(ids(second.block(TIMEOUT))).containsExactly("books");
		assertThat(this.source.reads()).isEqualTo(1);
	}

	@Test
	void doesNotKeepAReadThatARefreshOvertook() {
		Sinks.One<List<String>> answer = Sinks.one();
		this.source.declare(answer.asMono());
		this.cache.onApplicationEvent(new RefreshRoutesEvent(this));
		Mono<List<RouteSourceRead>> overtaken = this.cache.read().cache();
		overtaken.subscribe();
		this.source.declare(Mono.just(List.of("orders")));
		this.cache.onApplicationEvent(new RefreshRoutesEvent(this));
		answer.tryEmitValue(List.of("books"));
		assertThat(ids(overtaken.block(TIMEOUT))).containsExactly("books");
		assertThat(ids(read())).containsExactly("orders");
		assertThat(ids(read())).containsExactly("orders");
		assertThat(this.source.reads()).isEqualTo(2);
	}

	@Test
	void readsAnUnreadableSourceAgainOnceTheRetryDelayIsOver() {
		VirtualTimeScheduler clock = VirtualTimeScheduler.getOrSet();
		try {
			this.source.declare(Mono.error(new IllegalStateException("database down")));
			this.cache.onApplicationEvent(new RefreshRoutesEvent(this));
			assertThat(read()).singleElement().satisfies((read) -> assertThat(read.failed()).isTrue());
			this.source.declare(Mono.just(List.of("books")));
			clock.advanceTimeBy(CachedRouteSources.RETRY_UNREADABLE.minusMillis(1));
			assertThat(read()).singleElement().satisfies((read) -> assertThat(read.failed()).isTrue());
			assertThat(this.source.reads()).isEqualTo(1);
			clock.advanceTimeBy(Duration.ofMillis(1));
			assertThat(ids(read())).containsExactly("books");
			clock.advanceTimeBy(Duration.ofDays(1));
			read();
			assertThat(this.source.reads()).isEqualTo(2);
		}
		finally {
			VirtualTimeScheduler.reset();
		}
	}

	private List<RouteSourceRead> read() {
		return this.cache.read().block(TIMEOUT);
	}

	private static List<String> ids(List<RouteSourceRead> reads) {
		return reads.stream().flatMap((read) -> read.definitions().stream()).map(RouteDefinition::getId).toList();
	}

	private static CachedRouteSources cache(RouteDefinitionLocator source) {
		StaticListableBeanFactory beanFactory = new StaticListableBeanFactory();
		beanFactory.addBean("source", source);
		return new CachedRouteSources(beanFactory.getBeanProvider(RouteDefinitionLocator.class));
	}

	static class CountingRouteDefinitionLocator implements RouteDefinitionLocator {

		private final AtomicInteger reads = new AtomicInteger();

		private volatile Mono<List<String>> ids = Mono.just(List.of("books"));

		@Override
		public Flux<RouteDefinition> getRouteDefinitions() {
			return Flux.defer(() -> {
				this.reads.incrementAndGet();
				return this.ids.flatMapIterable((ids) -> ids).map(CountingRouteDefinitionLocator::definition);
			});
		}

		void declare(Mono<List<String>> ids) {
			this.ids = ids;
		}

		int reads() {
			return this.reads.get();
		}

		private static RouteDefinition definition(String id) {
			RouteDefinition definition = new RouteDefinition();
			definition.setId(id);
			return definition;
		}

	}

}
