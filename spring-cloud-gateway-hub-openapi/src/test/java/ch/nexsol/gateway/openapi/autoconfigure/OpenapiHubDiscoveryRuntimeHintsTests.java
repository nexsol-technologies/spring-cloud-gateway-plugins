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

package ch.nexsol.gateway.openapi.autoconfigure;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;
import org.springframework.aot.hint.predicate.RuntimeHintsPredicates;
import org.springframework.beans.factory.aot.AotServices;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.gateway.event.RefreshRoutesResultEvent;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks that the module's classpath carries the hints its discovery routes are built and
 * followed with.
 * <p>
 * The discovery locator builds each route from SpEL expressions evaluated on the service
 * instance, {@code 'lb://'+serviceId} first: the property is looked up reflectively, on
 * whichever class the registry hands out. A registry that registers its own class, as
 * Eureka does, needs nothing more; the simple discovery client of Spring Cloud Commons
 * hands out {@link DefaultServiceInstance}, which nobody registers. Every registrar the
 * build would load is applied, as the build does.
 */
class OpenapiHubDiscoveryRuntimeHintsTests {

	private final RuntimeHints hints = new RuntimeHints();

	@BeforeEach
	void registerEveryHintOfTheClasspath() {
		ClassLoader classLoader = getClass().getClassLoader();
		for (RuntimeHintsRegistrar registrar : AotServices.factories(classLoader)
			.load(RuntimeHintsRegistrar.class)
			.asList()) {
			registrar.registerHints(this.hints, classLoader);
		}
	}

	@Test
	void registersTheServiceInstanceOfTheSimpleDiscoveryClient() {
		assertThat(RuntimeHintsPredicates.reflection().onMethodInvocation(DefaultServiceInstance.class, "getServiceId"))
			.accepts(this.hints);
	}

	@Test
	void registersTheRefreshResultTheDocumentListIsUpdatedOn() {
		// SpringDocOpenapiRoutes listens with condition = "#event.success": SpEL reads
		// the property reflectively, and a condition it cannot read fails the listener.
		assertThat(RuntimeHintsPredicates.reflection().onMethodInvocation(RefreshRoutesResultEvent.class, "isSuccess"))
			.accepts(this.hints);
	}

}
