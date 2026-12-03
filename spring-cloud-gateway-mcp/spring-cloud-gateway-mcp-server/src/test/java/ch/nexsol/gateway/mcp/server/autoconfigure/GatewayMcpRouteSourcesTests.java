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

package ch.nexsol.gateway.mcp.server.autoconfigure;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import ch.nexsol.gateway.mcp.server.resources.GatewayResources;
import ch.nexsol.gateway.mcp.server.routes.RouteMatchTools;
import ch.nexsol.gateway.mcp.server.routes.RouteTools;
import ch.nexsol.gateway.mcp.server.routes.RouteTools.RouteDescription;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ReactiveWebApplicationContextRunner;
import org.springframework.cloud.gateway.event.RefreshRoutesEvent;
import org.springframework.cloud.gateway.route.RouteDefinition;
import org.springframework.cloud.gateway.route.RouteDefinitionLocator;
import org.springframework.cloud.gateway.route.RouteLocator;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * How often the route tools of a running server read the route sources: once per state of
 * the route table, whatever the number of calls.
 */
class GatewayMcpRouteSourcesTests {

	private static final Duration TIMEOUT = Duration.ofSeconds(5);

	private final CountingRouteDefinitionLocator source = new CountingRouteDefinitionLocator();

	private final ReactiveWebApplicationContextRunner runner = new ReactiveWebApplicationContextRunner()
		.withConfiguration(AutoConfigurations.of(GatewayMcpAutoConfiguration.class))
		.withPropertyValues("spring.cloud.gateway.server.webflux.mcp.enabled=true")
		.withBean("countingSource", RouteDefinitionLocator.class, () -> this.source)
		.withBean("routeTable", RouteLocator.class, () -> Flux::empty);

	@Test
	void getRouteCalledOverAndOverReadsTheSourcesOnce() {
		this.runner.run((context) -> {
			context.publishEvent(new RefreshRoutesEvent(this));
			RouteTools tools = context.getBean(RouteTools.class);
			for (int i = 0; i < 5; i++) {
				StepVerifier.create(tools.getRoute("books"))
					.assertNext((route) -> assertThat(route.routeId()).isEqualTo("books"))
					.expectComplete()
					.verify(TIMEOUT);
			}
			assertThat(this.source.reads()).isEqualTo(1);
		});
	}

	@Test
	void theToolsTheResourcesAndTheRouteTesterShareThatRead() {
		this.runner.run((context) -> {
			context.publishEvent(new RefreshRoutesEvent(this));
			StepVerifier.create(context.getBean(RouteTools.class).listRoutes())
				.assertNext((inventory) -> assertThat(inventory.routes()).extracting(RouteDescription::routeId)
					.containsExactly("books"))
				.expectComplete()
				.verify(TIMEOUT);
			GatewayResources resources = context.getBean(GatewayResources.class);
			StepVerifier.create(resources.routes()).expectNextCount(1).expectComplete().verify(TIMEOUT);
			StepVerifier.create(resources.route("books")).expectNextCount(1).expectComplete().verify(TIMEOUT);
			StepVerifier.create(context.getBean(RouteMatchTools.class).matchRequest(null, "/books", null))
				.expectNextCount(1)
				.expectComplete()
				.verify(TIMEOUT);
			assertThat(this.source.reads()).isEqualTo(1);
		});
	}

	@Test
	void readsTheSourcesAgainOnceTheRoutesAreRefreshed() {
		this.runner.run((context) -> {
			RouteTools tools = context.getBean(RouteTools.class);
			context.publishEvent(new RefreshRoutesEvent(this));
			tools.listRoutes().block(TIMEOUT);
			tools.listRoutes().block(TIMEOUT);
			this.source.declare("orders");
			context.publishEvent(new RefreshRoutesEvent(this));
			StepVerifier.create(tools.getRoute("orders")).expectNextCount(1).expectComplete().verify(TIMEOUT);
			tools.listRoutes().block(TIMEOUT);
			assertThat(this.source.reads()).isEqualTo(2);
		});
	}

	@Test
	void concurrentCallersShareTheReadInFlight() {
		this.source.answerAfter(Duration.ofMillis(200));
		this.runner.run((context) -> {
			context.publishEvent(new RefreshRoutesEvent(this));
			RouteTools tools = context.getBean(RouteTools.class);
			StepVerifier.create(Flux.merge(tools.listRoutes(), tools.listRoutes(), tools.getRoute("books")))
				.expectNextCount(3)
				.expectComplete()
				.verify(TIMEOUT);
			assertThat(this.source.reads()).isEqualTo(1);
		});
	}

	static class CountingRouteDefinitionLocator implements RouteDefinitionLocator {

		private final AtomicInteger reads = new AtomicInteger();

		private volatile List<String> ids = List.of("books");

		private volatile Duration delay = Duration.ZERO;

		@Override
		public Flux<RouteDefinition> getRouteDefinitions() {
			return Flux.defer(() -> {
				this.reads.incrementAndGet();
				return Flux.fromIterable(this.ids).map(CountingRouteDefinitionLocator::definition);
			}).delaySubscription(this.delay);
		}

		void declare(String... ids) {
			this.ids = List.of(ids);
		}

		void answerAfter(Duration delay) {
			this.delay = delay;
		}

		int reads() {
			return this.reads.get();
		}

		private static RouteDefinition definition(String id) {
			RouteDefinition definition = new RouteDefinition();
			definition.setId(id);
			definition.setUri(URI.create("http://" + id));
			return definition;
		}

	}

}
