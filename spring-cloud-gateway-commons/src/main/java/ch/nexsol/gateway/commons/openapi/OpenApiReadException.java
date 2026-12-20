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

package ch.nexsol.gateway.commons.openapi;

/**
 * A contract that could not be reached, or that is not an OpenAPI 3 document.
 */
public class OpenApiReadException extends RuntimeException {

	public OpenApiReadException(String message) {
		super(message);
	}

	public OpenApiReadException(String message, Throwable cause) {
		super(message, cause);
	}

}
