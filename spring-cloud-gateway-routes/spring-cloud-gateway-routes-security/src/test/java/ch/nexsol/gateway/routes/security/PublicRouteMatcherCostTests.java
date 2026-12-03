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

package ch.nexsol.gateway.routes.security;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import org.springframework.cloud.gateway.event.RefreshRoutesEvent;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher.MatchResult;
import org.springframework.web.server.ServerWebExchange;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests how many route predicates {@link PublicRouteMatcher} evaluates for a request no
 * public route serves: about one per public route, whatever the number of routes ahead of
 * the last public one.
 */
class PublicRouteMatcherCostTests {

	private final AtomicInteger privateCalls = new AtomicInteger();

	private final AtomicInteger publicCalls = new AtomicInteger();

	@Test
	void evaluatesOnlyThePublicRoutesForARequestTheyDoNotServe() {
		PublicRouteMatcher matcher = matcher(tableEndingWithAPublicRoute());

		assertVerdict(matcher, "/private/7", false);
		assertVerdict(matcher, "/nowhere", false);

		assertThat(this.privateCalls).hasValue(0);
		assertThat(this.publicCalls).hasValue(2);
	}

	@Test
	void stillFindsThePublicRouteAtTheEndOfTheTable() {
		PublicRouteMatcher matcher = matcher(tableEndingWithAPublicRoute());

		assertVerdict(matcher, "/open/thing", true);
	}

	@Test
	void doesNotFailOnAThrowingPrivatePredicateWhenNoPublicRouteMatches() {
		List<Route> routes = List.of(route("private", (exchange) -> {
			throw new IllegalStateException("broken predicate");
		}, false), route("public", prefix("/open/"), true));
		PublicRouteMatcher matcher = matcher(routes);

		assertVerdict(matcher, "/nowhere", false);
	}

	private List<Route> tableEndingWithAPublicRoute() {
		List<Route> routes = new ArrayList<>();
		for (int i = 0; i < 50; i++) {
			routes.add(route("private-" + i, counting(this.privateCalls, prefix("/private/" + i)), false));
		}
		routes.add(route("public", counting(this.publicCalls, prefix("/open/")), true));
		return routes;
	}

	private PublicRouteMatcher matcher(List<Route> routes) {
		PublicRouteMatcher matcher = new PublicRouteMatcher(() -> Flux.fromIterable(routes));
		matcher.onApplicationEvent(new RefreshRoutesEvent(this));
		return matcher;
	}

	private static void assertVerdict(PublicRouteMatcher matcher, String path, boolean expected) {
		ServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get(path));
		StepVerifier.create(matcher.matches(exchange).map(MatchResult::isMatch)).expectNext(expected).verifyComplete();
	}

	private static Predicate<ServerWebExchange> prefix(String prefix) {
		return (exchange) -> exchange.getRequest().getPath().value().startsWith(prefix);
	}

	private static Predicate<ServerWebExchange> counting(AtomicInteger calls, Predicate<ServerWebExchange> predicate) {
		return (exchange) -> {
			calls.incrementAndGet();
			return predicate.test(exchange);
		};
	}

	private static Route route(String id, Predicate<ServerWebExchange> predicate, boolean isPublic) {
		return Route.async()
			.id(id)
			.uri("http://localhost:9000")
			.predicate(predicate)
			.metadata(PublicRouteMatcher.PUBLIC_METADATA_KEY, isPublic)
			.build();
	}

}
