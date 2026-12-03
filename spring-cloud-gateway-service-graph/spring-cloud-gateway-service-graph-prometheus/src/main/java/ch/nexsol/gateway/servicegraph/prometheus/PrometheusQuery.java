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

package ch.nexsol.gateway.servicegraph.prometheus;

import java.time.Duration;
import java.util.List;

import ch.nexsol.gateway.commons.prometheus.PrometheusQueries;
import ch.nexsol.gateway.servicegraph.prometheus.PrometheusQueryResponse.Sample;
import reactor.core.publisher.Mono;

import org.springframework.web.reactive.function.client.WebClient;

/**
 * Runs instant queries against a Prometheus-compatible server and returns the vector they
 * answered with, decoded into this module's {@link PrometheusQueryResponse}.
 * <p>
 * Shared by every source reading series rather than counting them itself: the graph this
 * gateway publishes, and the graph a tracing backend derives from spans, are read the
 * same way and differ only in the series they ask for.
 */
public class PrometheusQuery {

	private final WebClient webClient;

	private final Duration timeout;

	/**
	 * Creates the query runner.
	 * @param webClient the client querying the server, carrying its base URL and
	 * credentials
	 * @param timeout how long to wait for an answer
	 */
	public PrometheusQuery(WebClient webClient, Duration timeout) {
		this.webClient = webClient;
		this.timeout = timeout;
	}

	/**
	 * Runs one instant query.
	 * @param expression the PromQL expression
	 * @return the samples it answered with
	 */
	public Mono<List<Sample>> run(String expression) {
		return PrometheusQueries.run(this.webClient, expression, PrometheusQueryResponse.class, this.timeout)
			.map((response) -> (response.data() != null && response.data().result() != null) ? response.data().result()
					: List.<Sample>of());
	}

	/**
	 * Names why a reading failed.
	 * @param ex the failure
	 * @return a short reason, ready to be shown next to the coverage
	 * @see PrometheusQueries#reason(Throwable)
	 */
	public static String reason(Throwable ex) {
		return PrometheusQueries.reason(ex);
	}

	/**
	 * Builds a series selector.
	 * @param metric the metric name
	 * @param selector the configured label matchers, without the braces
	 * @return the selector
	 * @see PrometheusQueries#series(String, String)
	 */
	public static String series(String metric, String selector) {
		return PrometheusQueries.series(metric, selector);
	}

}
