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
import java.util.concurrent.TimeoutException;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.cloud.gateway.route.CompositeRouteDefinitionLocator;
import org.springframework.cloud.gateway.route.RouteDefinition;
import org.springframework.cloud.gateway.route.RouteDefinitionLocator;

import static org.assertj.core.api.Assertions.assertThat;

class RouteDefinitionSourcesReadAllTests {

	@Test
	void readsEverySourceUnderItsNameInLocatorOrderWhateverOrderTheyAnswerIn() {
		RouteDefinitionLocator slow = new FilesRouteDefinitionLocator(Duration.ofMillis(200), route("slow"));
		RouteDefinitionLocator fast = () -> Flux.just(route("fast"));
		StepVerifier.create(RouteDefinitionSources.readAll(List.of(slow, fast)).collectList()).assertNext((reads) -> {
			assertThat(reads).extracting(RouteSourceRead::name).containsExactly("Files", "Custom");
			assertThat(reads.get(0).definitions()).extracting(RouteDefinition::getId).containsExactly("slow");
			assertThat(reads.get(1).definitions()).extracting(RouteDefinition::getId).containsExactly("fast");
			assertThat(reads).noneMatch(RouteSourceRead::failed);
		}).expectComplete().verify(Duration.ofSeconds(5));
	}

	@Test
	void reportsTheSourceThatFailsAndKeepsTheOthers() {
		RouteDefinitionLocator broken = () -> Flux.error(new IllegalStateException("database down"));
		RouteDefinitionLocator files = new FilesRouteDefinitionLocator(Duration.ZERO, route("books"));
		StepVerifier.create(RouteDefinitionSources.readAll(List.of(broken, files))).assertNext((read) -> {
			assertThat(read.failed()).isTrue();
			assertThat(read.failure()).hasMessage("database down");
			assertThat(read.definitions()).isEmpty();
		})
			.assertNext((read) -> assertThat(read.definitions()).extracting(RouteDefinition::getId)
				.containsExactly("books"))
			.verifyComplete();
	}

	@Test
	void reportsALocatorThatThrowsInsteadOfSignallingAsOneFailedSource() {
		RouteDefinitionLocator throwing = () -> {
			throw new IllegalStateException("not ready");
		};
		RouteDefinitionLocator files = new FilesRouteDefinitionLocator(Duration.ZERO, route("books"));
		StepVerifier.create(RouteDefinitionSources.readAll(List.of(throwing, files)))
			.assertNext((read) -> assertThat(read.failure()).hasMessage("not ready"))
			.assertNext((read) -> assertThat(read.failed()).isFalse())
			.verifyComplete();
	}

	@Test
	void givesUpOnASourceThatDoesNotAnswerInTime() {
		RouteDefinitionLocator hanging = Flux::never;
		StepVerifier.withVirtualTime(() -> RouteDefinitionSources.readAll(List.of(hanging)))
			.thenAwait(RouteDefinitionSources.SOURCE_TIMEOUT)
			.assertNext((read) -> assertThat(read.failure()).isInstanceOf(TimeoutException.class))
			.verifyComplete();
	}

	@Test
	void leavesTheCompositeOut() {
		RouteDefinitionLocator files = new FilesRouteDefinitionLocator(Duration.ZERO, route("books"));
		RouteDefinitionLocator composite = new CompositeRouteDefinitionLocator(Flux.just(files));
		StepVerifier.create(RouteDefinitionSources.readAll(List.of(composite, files)))
			.assertNext((read) -> assertThat(read.name()).isEqualTo("Files"))
			.verifyComplete();
	}

	@Test
	void resolvesTheLocatorsOfTheContextOnEachRead() {
		StaticListableBeanFactory beanFactory = new StaticListableBeanFactory();
		Flux<RouteSourceRead> reads = RouteDefinitionSources
			.readAll(beanFactory.getBeanProvider(RouteDefinitionLocator.class));
		StepVerifier.create(reads).verifyComplete();
		beanFactory.addBean("files", new FilesRouteDefinitionLocator(Duration.ZERO, route("books")));
		StepVerifier.create(reads).assertNext((read) -> assertThat(read.name()).isEqualTo("Files")).verifyComplete();
	}

	private static RouteDefinition route(String id) {
		RouteDefinition definition = new RouteDefinition();
		definition.setId(id);
		return definition;
	}

	static class FilesRouteDefinitionLocator implements RouteDefinitionLocator {

		private final Duration delay;

		private final List<RouteDefinition> definitions;

		FilesRouteDefinitionLocator(Duration delay, RouteDefinition... definitions) {
			this.delay = delay;
			this.definitions = List.of(definitions);
		}

		@Override
		public Flux<RouteDefinition> getRouteDefinitions() {
			return Flux.fromIterable(this.definitions).delaySubscription(this.delay);
		}

	}

}
