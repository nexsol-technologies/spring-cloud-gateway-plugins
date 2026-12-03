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

package ch.nexsol.gateway.commons.prometheus;

import ch.nexsol.gateway.commons.CodecLimits;

import org.springframework.util.StringUtils;
import org.springframework.util.unit.DataSize;
import org.springframework.web.reactive.function.client.WebClient;

/**
 * Builds the client a source reads a Prometheus-compatible server through.
 */
public final class PrometheusWebClients {

	private PrometheusWebClients() {
	}

	/**
	 * Builds a client for the given server.
	 * <p>
	 * Basic credentials win over the bearer token when both are set. The builder is
	 * modified in place: pass the application builder only where it is a prototype, as
	 * the one Spring Boot declares is.
	 * @param builder the web client builder
	 * @param url the base URL of the server
	 * @param maxResponseSize the largest answer read, {@code null} to keep the limit the
	 * builder already carries
	 * @param username the Basic user name, ignored when blank
	 * @param password the Basic password, sent empty when {@code null}
	 * @param token the bearer token, ignored when blank or when Basic credentials are set
	 * @return the client
	 */
	public static WebClient create(WebClient.Builder builder, String url, DataSize maxResponseSize, String username,
			String password, String token) {
		WebClient.Builder client = builder.baseUrl(url);
		if (maxResponseSize != null) {
			client = client.codecs(
					(codecs) -> codecs.defaultCodecs().maxInMemorySize(CodecLimits.maxInMemoryBytes(maxResponseSize)));
		}
		if (StringUtils.hasText(username)) {
			client = client
				.defaultHeaders((headers) -> headers.setBasicAuth(username, (password != null) ? password : ""));
		}
		else if (StringUtils.hasText(token)) {
			client = client.defaultHeaders((headers) -> headers.setBearerAuth(token));
		}
		return client.build();
	}

}
