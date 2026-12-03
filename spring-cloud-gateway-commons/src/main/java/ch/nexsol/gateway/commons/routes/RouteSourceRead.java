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

import java.util.List;

import org.springframework.cloud.gateway.route.RouteDefinition;

/**
 * What one route definition source gave when it was read.
 *
 * @param name the name the source is shown under, see {@link RouteDefinitionSources#name}
 * @param definitions the definitions it declared, empty when it failed
 * @param failure why it could not be read, {@code null} when it answered
 */
public record RouteSourceRead(String name, List<RouteDefinition> definitions, Throwable failure) {

	/**
	 * Whether the source could not be read, in which case none of its routes are known.
	 * @return {@code true} when the source failed or did not answer in time
	 */
	public boolean failed() {
		return this.failure != null;
	}

}
