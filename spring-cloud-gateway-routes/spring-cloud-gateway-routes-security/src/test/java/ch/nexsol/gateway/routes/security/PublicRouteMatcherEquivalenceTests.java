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

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.webflux.autoconfigure.WebFluxProperties;
import org.springframework.cloud.gateway.event.RefreshRoutesEvent;
import org.springframework.cloud.gateway.event.RefreshRoutesResultEvent;
import org.springframework.cloud.gateway.handler.AsyncPredicate;
import org.springframework.cloud.gateway.handler.predicate.MethodRoutePredicateFactory;
import org.springframework.cloud.gateway.handler.predicate.PathRoutePredicateFactory;
import org.springframework.cloud.gateway.handler.predicate.ReadBodyRoutePredicateFactory;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher.MatchResult;
import org.springframework.web.reactive.HandlerMapping;
import org.springframework.web.server.ServerWebExchange;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the verdict of {@link PublicRouteMatcher} on every shape of route table, and what
 * it leaves on the exchange. They hold whichever order the matcher evaluates the routes
 * in: the verdict must remain the one of the first route matching the request, the one
 * the gateway routes to.
 */
class PublicRouteMatcherEquivalenceTests {

	private static final Predicate<ServerWebExchange> ALWAYS = (exchange) -> true;

	private static final Predicate<ServerWebExchange> NEVER = (exchange) -> false;

	private static final AsyncPredicate<ServerWebExchange> FAILING = (exchange) -> Mono
		.error(new IllegalStateException("broken predicate"));

	private static final Predicate<ServerWebExchange> THROWING = (exchange) -> {
		throw new IllegalStateException("broken predicate");
	};

	private final PathRoutePredicateFactory paths = new PathRoutePredicateFactory(new WebFluxProperties());

	@Test
	void matchesWhenThePublicRouteComesFirst() {
		assertVerdict(matcher(route("public", ALWAYS, true), route("private", ALWAYS, false)), true);
	}

	@Test
	void doesNotMatchWhenAnEarlierPrivateRouteShadowsAPublicOne() {
		assertVerdict(matcher(route("private", ALWAYS, false), route("public", ALWAYS, true)), false);
	}

	@Test
	void doesNotMatchWhenAPrivateRouteShadowsAPublicOneFurtherDown() {
		assertVerdict(matcher(route("other", NEVER, false), route("private", ALWAYS, false),
				route("unrelated", NEVER, false), route("public", ALWAYS, true)), false);
	}

	@Test
	void matchesWhenAPublicRouteShadowsALaterPrivateOne() {
		assertVerdict(matcher(route("private-other", NEVER, false), route("public", ALWAYS, true),
				route("private", ALWAYS, false)), true);
	}

	@Test
	void matchesWhenTheSecondOfTwoPublicRoutesIsTheOneMatching() {
		assertVerdict(matcher(route("public-1", NEVER, true), route("public-2", ALWAYS, true)), true);
	}

	@Test
	void matchesWhenBothPublicRoutesMatch() {
		assertVerdict(matcher(route("public-1", ALWAYS, true), route("public-2", ALWAYS, true)), true);
	}

	@Test
	void doesNotMatchWhenAPrivateRouteSitsBetweenTwoPublicRoutes() {
		assertVerdict(matcher(route("public-1", NEVER, true), route("private", ALWAYS, false),
				route("public-2", ALWAYS, true)), false);
	}

	@Test
	void doesNotMatchWhenNoRouteMatches() {
		assertVerdict(matcher(route("private", NEVER, false), route("public", NEVER, true)), false);
	}

	@Test
	void doesNotMatchWhenOnlyAPrivateRouteMatches() {
		assertVerdict(matcher(route("public", NEVER, true), route("private", ALWAYS, false)), false);
	}

	@Test
	void doesNotMatchAnEmptyRouteTable() {
		assertVerdict(matcher(), false);
	}

	@Test
	void doesNotMatchWhenNoRouteIsPublic() {
		assertVerdict(matcher(route("private-1", ALWAYS, false), route("private-2", ALWAYS, false)), false);
	}

	@Test
	void evaluatesNothingWhenNoRouteIsPublicOnceToldOfTheRoutes() {
		AtomicInteger calls = new AtomicInteger();
		PublicRouteMatcher matcher = matcher(route("private", counting(calls, ALWAYS), false));
		matcher.onApplicationEvent(new RefreshRoutesEvent(this));

		assertVerdict(matcher, false);
		assertThat(calls).hasValue(0);
	}

	@Test
	void treatsAPredicateSignallingAnErrorAsNotMatching() {
		assertVerdict(matcher(asyncRoute("private", FAILING, false), route("public", ALWAYS, true)), true);
		assertVerdict(matcher(asyncRoute("public-1", FAILING, true), route("public-2", ALWAYS, true)), true);
		assertVerdict(matcher(asyncRoute("public", FAILING, true)), false);
		assertVerdict(matcher(asyncRoute("public", FAILING, true), route("private", ALWAYS, false)), false);
	}

	@Test
	void failsWhenAPredicateThrowsBeforeAnyRouteMatches() {
		// Thrown, not signalled: it escapes the error handling of the route evaluation.
		assertFails(matcher(route("public", THROWING, true)));
		assertFails(matcher(route("public", THROWING, true), route("other", ALWAYS, true)));
		assertFails(matcher(route("private", THROWING, false), route("public", ALWAYS, true)));
	}

	@Test
	void ignoresAThrowingPredicateBehindTheMatchingRoute() {
		assertVerdict(matcher(route("private", ALWAYS, false), route("public", THROWING, true)), false);
		assertVerdict(matcher(route("public", ALWAYS, true), route("other", THROWING, true)), true);
	}

	@Test
	void doesNotMatchARequestALocalHandlerServes() {
		HandlerMapping local = (exchange) -> Mono.just(new Object());
		PublicRouteMatcher matcher = new PublicRouteMatcher(locator(route("public", ALWAYS, true)), mappings(local));

		assertVerdict(matcher, false);
	}

	@Test
	void doesNotMatchARequestALocalHandlerRefuses() {
		HandlerMapping refusing = (exchange) -> Mono.error(new IllegalStateException("method not allowed"));
		PublicRouteMatcher matcher = new PublicRouteMatcher(locator(route("public", ALWAYS, true)), mappings(refusing));

		assertVerdict(matcher, false);
	}

	@Test
	void matchesARequestNoLocalHandlerServes() {
		HandlerMapping elsewhere = (exchange) -> Mono.empty();
		PublicRouteMatcher matcher = new PublicRouteMatcher(locator(route("public", ALWAYS, true)),
				mappings(elsewhere));

		assertVerdict(matcher, true);
	}

	@Test
	void doesNotMatchAShadowedPublicRouteEvenWhenNoLocalHandlerServesIt() {
		HandlerMapping elsewhere = (exchange) -> Mono.empty();
		PublicRouteMatcher matcher = new PublicRouteMatcher(
				locator(route("private", ALWAYS, false), route("public", ALWAYS, true)), mappings(elsewhere));

		assertVerdict(matcher, false);
	}

	@Test
	void readsTheRouteTableOnEveryRequestUntilToldOfRouteChanges() {
		Routes routes = new Routes(route("public", ALWAYS, true));
		PublicRouteMatcher matcher = new PublicRouteMatcher(routes);

		assertVerdict(matcher, true);
		routes.declare(route("private", ALWAYS, false), route("public", ALWAYS, true));
		assertVerdict(matcher, false);

		assertThat(routes.reads).hasValue(2);
	}

	@Test
	void keepsTheRoutesItWasToldOfUntilTheNextRefresh() {
		Routes routes = new Routes(route("public", ALWAYS, true));
		PublicRouteMatcher matcher = new PublicRouteMatcher(routes);
		matcher.onApplicationEvent(new RefreshRoutesEvent(this));

		assertVerdict(matcher, true);
		routes.declare(route("private", ALWAYS, false), route("public", ALWAYS, true));
		assertVerdict(matcher, true);
		assertThat(routes.reads).hasValue(1);

		matcher.onApplicationEvent(new RefreshRoutesResultEvent(this));
		assertVerdict(matcher, false);
		assertVerdict(matcher, false);
		assertThat(routes.reads).hasValue(2);

		routes.declare(route("public", ALWAYS, true));
		matcher.onApplicationEvent(new RefreshRoutesEvent(this));
		assertVerdict(matcher, true);
		assertThat(routes.reads).hasValue(3);
	}

	@Test
	void forgetsARouteTableReadWhileTheRoutesWereRefreshed() {
		Routes routes = new Routes(route("public", ALWAYS, true));
		PublicRouteMatcher matcher = new PublicRouteMatcher(routes);
		matcher.onApplicationEvent(new RefreshRoutesEvent(this));
		// The refresh lands once the read has taken the old table, before it completes.
		routes.duringNextRead = () -> {
			routes.declare(route("private", ALWAYS, false), route("public", ALWAYS, true));
			matcher.onApplicationEvent(new RefreshRoutesEvent(this));
		};

		assertVerdict(matcher, true);
		assertVerdict(matcher, false);
		assertVerdict(matcher, false);

		assertThat(routes.reads).hasValue(2);
	}

	@Test
	void leavesTheTemplateVariablesOfTheRouteServingTheRequest() {
		// The private route serves /items/42; the public one behind it would match too.
		PublicRouteMatcher matcher = matcher(pathRoute("private", false, "/items/{id}"),
				pathRoute("public", true, "/{tenant}/**"));
		ServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/items/42"));

		assertVerdict(matcher, exchange, false);

		assertThat(ServerWebExchangeUtils.getUriTemplateVariables(exchange)).isEqualTo(Map.of("id", "42"));
		assertThat((String) exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_PREDICATE_MATCHED_PATH_ATTR))
			.isEqualTo("/items/{id}");
	}

	@Test
	void leavesNothingOfAPublicRouteThatOnlyPartlyMatches() {
		// Its path matches and writes its variables, its method does not.
		Route partlyMatching = Route.async()
			.id("public")
			.uri("http://localhost:9000")
			.asyncPredicate(AsyncPredicate.from(path("/{tenant}/{rest}")).and(AsyncPredicate.from(post())))
			.metadata(PublicRouteMatcher.PUBLIC_METADATA_KEY, true)
			.build();
		PublicRouteMatcher matcher = matcher(pathRoute("private", false, "/items/{id}"), partlyMatching);
		ServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/items/42"));

		assertVerdict(matcher, exchange, false);

		assertThat(ServerWebExchangeUtils.getUriTemplateVariables(exchange)).doesNotContainKeys("tenant", "rest");
		assertThat((String) exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_PREDICATE_MATCHED_PATH_ATTR))
			.isNotEqualTo("/{tenant}/{rest}");
	}

	@Test
	void doesNotReadTheBodyForAPublicRouteTheRequestNeverReaches() {
		AtomicInteger bodyReads = new AtomicInteger();
		PublicRouteMatcher matcher = matcher(pathRoute("private", false, "/upload/**"),
				readBodyRoute("public", (body) -> true));
		ServerWebExchange exchange = postWithBody("/upload/file", "payload", bodyReads);

		assertVerdict(matcher, exchange, false);

		assertThat(bodyReads).hasValue(0);
		assertThat((Object) exchange.getAttribute(ServerWebExchangeUtils.CACHED_REQUEST_BODY_ATTR)).isNull();
		assertThat((Object) exchange.getAttribute(ServerWebExchangeUtils.CACHED_SERVER_HTTP_REQUEST_DECORATOR_ATTR))
			.isNull();
	}

	@Test
	void readsAndCachesTheBodyForAPublicRouteDecidingOnIt() {
		AtomicInteger bodyReads = new AtomicInteger();
		PublicRouteMatcher matcher = matcher(pathRoute("private", false, "/upload/**"),
				readBodyRoute("public", "open"::equals));
		ServerWebExchange exchange = postWithBody("/open", "open", bodyReads);

		assertVerdict(matcher, exchange, true);

		assertThat(bodyReads).hasValue(1);
		assertThat((Object) exchange.getAttribute(ServerWebExchangeUtils.CACHED_SERVER_HTTP_REQUEST_DECORATOR_ATTR))
			.isNotNull();
	}

	@Test
	void doesNotMatchWhenThePublicRouteRejectsTheBody() {
		AtomicInteger bodyReads = new AtomicInteger();
		PublicRouteMatcher matcher = matcher(readBodyRoute("public", "open"::equals), route("private", ALWAYS, false));
		ServerWebExchange exchange = postWithBody("/closed", "closed", bodyReads);

		assertVerdict(matcher, exchange, false);

		assertThat(bodyReads).hasValue(1);
	}

	@Test
	void doesNotReadTheFormForAPublicRouteTheRequestNeverReaches() {
		AtomicInteger bodyReads = new AtomicInteger();
		PublicRouteMatcher matcher = matcher(pathRoute("private", false, "/upload/**"), formRoute("public", "open"));
		ServerWebExchange exchange = postForm("/upload/file", "open=1", bodyReads);

		assertVerdict(matcher, exchange, false);

		assertThat(bodyReads).hasValue(0);
	}

	@Test
	void readsTheFormForAPublicRouteDecidingOnIt() {
		AtomicInteger bodyReads = new AtomicInteger();
		PublicRouteMatcher matcher = matcher(pathRoute("private", false, "/upload/**"), formRoute("public", "open"));
		ServerWebExchange exchange = postForm("/login", "open=1", bodyReads);

		assertVerdict(matcher, exchange, true);

		assertThat(bodyReads).hasValue(1);
		StepVerifier.create(exchange.getFormData())
			.expectNextMatches((form) -> form.containsKey("open"))
			.verifyComplete();
		assertThat(bodyReads).hasValue(1);
	}

	private static void assertVerdict(PublicRouteMatcher matcher, boolean expected) {
		assertVerdict(matcher, exchange(), expected);
	}

	private static void assertVerdict(PublicRouteMatcher matcher, ServerWebExchange exchange, boolean expected) {
		StepVerifier.create(matcher.matches(exchange).map(MatchResult::isMatch)).expectNext(expected).verifyComplete();
	}

	private static void assertFails(PublicRouteMatcher matcher) {
		StepVerifier.create(matcher.matches(exchange())).verifyError(IllegalStateException.class);
	}

	private static ServerWebExchange exchange() {
		return MockServerWebExchange.from(MockServerHttpRequest.get("/anything"));
	}

	private static ServerWebExchange postWithBody(String path, String body, AtomicInteger reads) {
		Flux<DataBuffer> content = Flux
			.defer(() -> Flux
				.<DataBuffer>just(DefaultDataBufferFactory.sharedInstance.wrap(body.getBytes(StandardCharsets.UTF_8))))
			.doOnSubscribe((subscription) -> reads.incrementAndGet());
		return MockServerWebExchange.from(MockServerHttpRequest.post(path).body(content));
	}

	private static ServerWebExchange postForm(String path, String form, AtomicInteger reads) {
		Flux<DataBuffer> content = Flux
			.defer(() -> Flux
				.<DataBuffer>just(DefaultDataBufferFactory.sharedInstance.wrap(form.getBytes(StandardCharsets.UTF_8))))
			.doOnSubscribe((subscription) -> reads.incrementAndGet());
		return MockServerWebExchange
			.from(MockServerHttpRequest.post(path).contentType(MediaType.APPLICATION_FORM_URLENCODED).body(content));
	}

	private static PublicRouteMatcher matcher(Route... routes) {
		return new PublicRouteMatcher(locator(routes));
	}

	private static RouteLocator locator(Route... routes) {
		return () -> Flux.just(routes);
	}

	private static ObjectProvider<HandlerMapping> mappings(HandlerMapping mapping) {
		StaticListableBeanFactory beans = new StaticListableBeanFactory();
		beans.addBean("local", mapping);
		return beans.getBeanProvider(HandlerMapping.class);
	}

	private static Predicate<ServerWebExchange> counting(AtomicInteger calls, Predicate<ServerWebExchange> predicate) {
		return (exchange) -> {
			calls.incrementAndGet();
			return predicate.test(exchange);
		};
	}

	private static Route route(String id, Predicate<ServerWebExchange> predicate, boolean isPublic) {
		return asyncRoute(id, AsyncPredicate.from(predicate), isPublic);
	}

	private static Route asyncRoute(String id, AsyncPredicate<ServerWebExchange> predicate, boolean isPublic) {
		return Route.async()
			.id(id)
			.uri("http://localhost:9000")
			.asyncPredicate(predicate)
			.metadata(PublicRouteMatcher.PUBLIC_METADATA_KEY, isPublic)
			.build();
	}

	private Route pathRoute(String id, boolean isPublic, String pattern) {
		return route(id, path(pattern), isPublic);
	}

	private Predicate<ServerWebExchange> path(String pattern) {
		return this.paths.apply(new PathRoutePredicateFactory.Config().setPatterns(List.of(pattern)));
	}

	private static Predicate<ServerWebExchange> post() {
		MethodRoutePredicateFactory.Config config = new MethodRoutePredicateFactory.Config();
		config.setMethods(HttpMethod.POST);
		return new MethodRoutePredicateFactory().apply(config);
	}

	private static Route formRoute(String id, String field) {
		return asyncRoute(id, (exchange) -> exchange.getFormData().map((form) -> form.containsKey(field)), true);
	}

	private static Route readBodyRoute(String id, Predicate<String> body) {
		return asyncRoute(id, new ReadBodyRoutePredicateFactory()
			.applyAsync(new ReadBodyRoutePredicateFactory.Config().setPredicate(String.class, body)), true);
	}

	/**
	 * A route table that can change between requests, counting how often it is read.
	 */
	static class Routes implements RouteLocator {

		final AtomicInteger reads = new AtomicInteger();

		final List<Route> current = new CopyOnWriteArrayList<>();

		volatile Runnable duringNextRead;

		Routes(Route... routes) {
			declare(routes);
		}

		void declare(Route... routes) {
			this.current.clear();
			this.current.addAll(List.of(routes));
		}

		@Override
		public Flux<Route> getRoutes() {
			return Flux.defer(() -> {
				this.reads.incrementAndGet();
				List<Route> read = List.copyOf(this.current);
				Runnable during = this.duringNextRead;
				this.duringNextRead = null;
				if (during != null) {
					during.run();
				}
				return Flux.fromIterable(read);
			});
		}

	}

}
