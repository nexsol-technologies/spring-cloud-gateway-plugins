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

package ch.nexsol.gateway.audit;

import java.net.ConnectException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import ch.nexsol.gateway.audit.factory.AuditGatewayFilterFactory;
import ch.nexsol.gateway.audit.webfilter.AuditWebFilter;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests that an exchange is audited once whichever of the global web filter and the
 * {@code Audit} route filter are in front of it, and by which of them: the web filter
 * wraps the whole exchange, and the route filter runs inside it, on the request the route
 * transmits.
 */
class AuditedOnceTests {

	private final AuditEventFactory eventFactory = new AuditEventFactory(new AuditProperties());

	private final List<AuditEvent> events = new CopyOnWriteArrayList<>();

	private final AuditEventPublisher publisher = this.events::add;

	@Test
	void publishesOneEventWhenTheWebFilterAndTheRouteFilterAreBothActive() {
		MockServerWebExchange exchange = exchange("/book");

		StepVerifier.create(serve(webFilter(List.of()), routeFilter(), exchange, succeeding())).verifyComplete();

		assertThat(this.events).singleElement()
			.satisfies((event) -> assertThat(event.attributes()).containsEntry(AuditAttributes.RESPONSE_STATUS, "OK"));
	}

	@Test
	void publishesOneEventForAFailingUpstreamWhenBothAreActive() {
		MockServerWebExchange exchange = exchange("/book");
		ConnectException failure = new ConnectException("connection refused");

		StepVerifier.create(serve(webFilter(List.of()), routeFilter(), exchange, Mono.error(failure)))
			.verifyErrorMatches((ex) -> ex == failure);

		assertThat(this.events).singleElement()
			.satisfies((event) -> assertThat(event.attributes()).containsEntry(AuditAttributes.RESPONSE_STATUS,
					"INTERNAL_SERVER_ERROR"));
	}

	@Test
	void keepsTheEventOfTheRouteFilterWhichSeesTheRequestTheRouteTransmits() {
		MockServerWebExchange exchange = exchange("/book/1");
		GatewayFilter routeFilter = routeFilter();
		// A filter declared ahead of Audit on the route rewrote the path, as StripPrefix
		// or RewritePath do: the route filter is handed the request the upstream gets.
		GatewayFilter behindARewrite = (routed, chain) -> routeFilter
			.filter(routed.mutate().request((request) -> request.path("/1")).build(), chain);

		StepVerifier.create(serve(webFilter(List.of()), behindARewrite, exchange, succeeding())).verifyComplete();

		assertThat(this.events).singleElement()
			.satisfies((event) -> assertThat(event.attributes()).containsEntry(AuditAttributes.REQUEST_PATH, "/1"));
	}

	@Test
	void theWebFilterAuditsTheExchangeARouteFilterNeverSaw() {
		MockServerWebExchange exchange = exchange("/book/1");
		ConnectException failure = new ConnectException("refused ahead of the Audit filter");
		// A filter ahead of Audit ended the exchange: the route filter was never reached.
		GatewayFilter neverReached = (routed, chain) -> Mono.error(failure);

		StepVerifier.create(serve(webFilter(List.of()), neverReached, exchange, succeeding()))
			.verifyErrorMatches((ex) -> ex == failure);

		assertThat(this.events).singleElement()
			.satisfies(
					(event) -> assertThat(event.attributes()).containsEntry(AuditAttributes.REQUEST_PATH, "/book/1"));
	}

	@Test
	void publishesOneEventWithTheRouteFilterAlone() {
		StepVerifier.create(serve(null, routeFilter(), exchange("/book"), succeeding())).verifyComplete();

		assertThat(this.events).hasSize(1);
	}

	@Test
	void publishesOneEventWithTheWebFilterAlone() {
		StepVerifier.create(serve(webFilter(List.of()), null, exchange("/book"), succeeding())).verifyComplete();

		assertThat(this.events).hasSize(1);
	}

	@Test
	void theRouteFilterStillAuditsAPathTheWebFilterExcludes() {
		StepVerifier.create(serve(webFilter(List.of("/book/**")), routeFilter(), exchange("/book/1"), succeeding()))
			.verifyComplete();

		assertThat(this.events).singleElement()
			.satisfies(
					(event) -> assertThat(event.attributes()).containsEntry(AuditAttributes.REQUEST_PATH, "/book/1"));
	}

	@Test
	void theWebFilterAloneStillPublishesNothingForAnExcludedPath() {
		StepVerifier.create(serve(webFilter(List.of("/book/**")), null, exchange("/book/1"), succeeding()))
			.verifyComplete();

		assertThat(this.events).isEmpty();
	}

	/**
	 * Serve the exchange the way the gateway nests the two filters: the web filter around
	 * the handler, the route filter inside the handler, in front of the upstream.
	 */
	private static Mono<Void> serve(AuditWebFilter webFilter, GatewayFilter routeFilter, ServerWebExchange exchange,
			Mono<Void> upstream) {
		if (webFilter == null) {
			return route(routeFilter, exchange, upstream);
		}
		return webFilter.filter(exchange, (filtered) -> route(routeFilter, filtered, upstream));
	}

	private static Mono<Void> route(GatewayFilter routeFilter, ServerWebExchange exchange, Mono<Void> upstream) {
		if (routeFilter == null) {
			return upstream;
		}
		return routeFilter.filter(exchange, (filtered) -> upstream);
	}

	private AuditWebFilter webFilter(List<String> excludePaths) {
		return new AuditWebFilter(this.eventFactory, this.publisher, excludePaths);
	}

	private GatewayFilter routeFilter() {
		return new AuditGatewayFilterFactory(this.eventFactory, this.publisher)
			.apply(new AuditGatewayFilterFactory.Config());
	}

	private static MockServerWebExchange exchange(String path) {
		MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get(path).build());
		exchange.getResponse().setStatusCode(HttpStatus.OK);
		return exchange;
	}

	private static Mono<Void> succeeding() {
		return Mono.empty();
	}

}
