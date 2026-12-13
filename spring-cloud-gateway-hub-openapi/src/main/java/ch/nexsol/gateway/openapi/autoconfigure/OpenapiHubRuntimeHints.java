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

import ch.nexsol.gateway.openapi.hub.filter.OpenapiModifyResponseBodyGatewayFilterFactory;

import org.springframework.aot.hint.MemberCategory;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.gateway.event.RefreshRoutesResultEvent;

/**
 * Registers, for a native image, the reflection this module's filter factory and its
 * discovery routes are read through.
 * <p>
 * Spring Cloud Gateway contributes the same hints for its own factories from
 * {@code ConfigurableHintsRegistrationProcessor}, but that processor scans the
 * {@code org.springframework.cloud.gateway} package only: a factory declared anywhere
 * else is invisible to it and its {@code Config} has to be registered here, or the
 * shortcut arguments of every route using it fail to bind once the image is built.
 * <p>
 * The discovery locator builds each route from SpEL expressions evaluated on the service
 * instance, {@code 'lb://'+serviceId} first, which looks the property up reflectively on
 * whichever class the registry hands out. Eureka registers its own; the simple discovery
 * client of Spring Cloud Commons hands out {@link DefaultServiceInstance}, which nobody
 * else registers, and without it no route of the gateway is built at all.
 * <p>
 * The list of documents follows the route table through an {@code @EventListener} whose
 * condition, {@code #event.success}, SpEL reads reflectively off
 * {@link RefreshRoutesResultEvent}: a condition it cannot read fails the listener, and
 * the list is never updated.
 * <p>
 * The rewritten document itself needs nothing: it is read into a map and written back,
 * never bound to the OpenAPI model classes.
 */
class OpenapiHubRuntimeHints implements RuntimeHintsRegistrar {

	@Override
	public void registerHints(RuntimeHints hints, ClassLoader classLoader) {
		hints.reflection()
			.registerType(OpenapiModifyResponseBodyGatewayFilterFactory.Config.class,
					MemberCategory.ACCESS_DECLARED_FIELDS, MemberCategory.INVOKE_DECLARED_METHODS,
					MemberCategory.INVOKE_DECLARED_CONSTRUCTORS);
		hints.reflection().registerType(DefaultServiceInstance.class, MemberCategory.INVOKE_PUBLIC_METHODS);
		hints.reflection().registerType(RefreshRoutesResultEvent.class, MemberCategory.INVOKE_PUBLIC_METHODS);
	}

}
