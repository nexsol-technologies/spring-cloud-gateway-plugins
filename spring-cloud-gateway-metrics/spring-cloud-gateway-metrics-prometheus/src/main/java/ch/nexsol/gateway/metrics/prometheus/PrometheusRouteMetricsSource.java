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

package ch.nexsol.gateway.metrics.prometheus;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import ch.nexsol.gateway.commons.prometheus.PrometheusQueries;
import ch.nexsol.gateway.commons.routes.RouteExclusions;
import ch.nexsol.gateway.metrics.MetricsProperties;
import ch.nexsol.gateway.metrics.RouteMetric;
import ch.nexsol.gateway.metrics.RouteMetricsAggregator;
import ch.nexsol.gateway.metrics.RouteMetricsSnapshot;
import ch.nexsol.gateway.metrics.RouteMetricsSource;
import ch.nexsol.gateway.metrics.prometheus.PrometheusQueryResponse.Sample;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Mono;

import org.springframework.web.reactive.function.client.WebClient;

/**
 * Reads the per-route figures from Prometheus, so the traffic view shows the whole
 * gateway rather than the instance that answered.
 * <p>
 * This is the only source that survives an instance being replaced: the series outlive
 * the JVM that produced them, so a rolling restart does not reset the figures the way a
 * meter registry does.
 * <p>
 * Three instant queries are issued concurrently &mdash; the request count, the total time
 * and the slowest request &mdash; because Prometheus answers one expression per call. The
 * count and the total are kept split per status so the 4xx and 5xx shares can be counted
 * without a fourth round trip.
 */
public class PrometheusRouteMetricsSource implements RouteMetricsSource {

	private static final Logger LOG = LoggerFactory.getLogger(PrometheusRouteMetricsSource.class);

	private static final String ROUTE_ID = "routeId";

	private static final String ROUTE_URI = "routeUri";

	private static final String STATUS = "httpStatusCode";

	private final WebClient webClient;

	private final PrometheusMetricsProperties properties;

	private final RouteExclusions excludedRoutes;

	private final String coverage;

	/**
	 * Creates the source querying the configured Prometheus.
	 * @param webClient the client used to query Prometheus
	 * @param properties the Prometheus configuration
	 * @param metricsProperties the shared metrics configuration, holding the exclusions
	 */
	public PrometheusRouteMetricsSource(WebClient webClient, PrometheusMetricsProperties properties,
			MetricsProperties metricsProperties) {
		this.webClient = webClient;
		this.properties = properties;
		this.excludedRoutes = new RouteExclusions("metrics", metricsProperties.getExcludedRoutes());
		this.coverage = "every instance, from Prometheus";
	}

	@Override
	public Mono<RouteMetricsSnapshot> collect() {
		Mono<List<Sample>> counts = query(
				"sum by (" + ROUTE_ID + ", " + ROUTE_URI + ", " + STATUS + ") (" + series("_count") + ")");
		Mono<List<Sample>> totals = query(
				"sum by (" + ROUTE_ID + ", " + ROUTE_URI + ", " + STATUS + ") (" + series("_sum") + ")");
		Mono<List<Sample>> maxima = query("max by (" + ROUTE_ID + ") (" + series("_max") + ")");
		return Mono.zip(counts, totals, maxima)
			.map((results) -> new RouteMetricsSnapshot(this.coverage,
					toMetrics(results.getT1(), results.getT2(), results.getT3())))
			.onErrorResume((ex) -> {
				LOG.warn("Could not read the route metrics from Prometheus at {}: {}", this.properties.getUrl(),
						ex.getMessage());
				return Mono.just(RouteMetricsSnapshot.empty(this.coverage + " — " + PrometheusQueries.reason(ex)));
			});
	}

	/**
	 * Builds the selector of one of the three series.
	 */
	private String series(String suffix) {
		return PrometheusQueries.series(this.properties.getMeter() + suffix, this.properties.getSelector());
	}

	private Mono<List<Sample>> query(String expression) {
		return PrometheusQueries
			.run(this.webClient, expression, PrometheusQueryResponse.class, this.properties.getTimeout())
			.map((response) -> (response.data() != null && response.data().result() != null) ? response.data().result()
					: List.<Sample>of());
	}

	/**
	 * Rebuilds one figure per route from the three vectors. The count and the total share
	 * the same series, so they are joined on the route and status labels; the slowest
	 * request is per route and applied once the parts are merged.
	 */
	private List<RouteMetric> toMetrics(List<Sample> counts, List<Sample> totals, List<Sample> maxima) {
		Map<String, Double> totalsByKey = new HashMap<>();
		for (Sample total : totals) {
			totalsByKey.put(key(total), total.doubleValue());
		}
		List<RouteMetric> partials = new ArrayList<>();
		for (Sample sample : counts) {
			String routeId = sample.label(ROUTE_ID);
			if (this.excludedRoutes.excludes(routeId)) {
				continue;
			}
			long count = Math.round(sample.doubleValue());
			// Prometheus keeps durations in seconds; the view reads milliseconds.
			double totalMs = totalsByKey.getOrDefault(key(sample), 0.0) * 1000.0;
			String status = sample.label(STATUS);
			long clientErrors = isStatusClass(status, '4') ? count : 0;
			long serverErrors = isStatusClass(status, '5') ? count : 0;
			partials.add(new RouteMetric(routeId, sample.label(ROUTE_URI), count, (count > 0) ? totalMs / count : 0.0,
					0.0, clientErrors, (count > 0) ? (double) clientErrors / count : 0.0, serverErrors,
					(count > 0) ? (double) serverErrors / count : 0.0));
		}
		Map<String, Double> maxByRoute = new HashMap<>();
		for (Sample max : maxima) {
			maxByRoute.put(max.label(ROUTE_ID), max.doubleValue() * 1000.0);
		}
		return RouteMetricsAggregator.merge(partials)
			.stream()
			.map((metric) -> withMax(metric, maxByRoute.getOrDefault(metric.routeId(), 0.0)))
			.toList();
	}

	private static RouteMetric withMax(RouteMetric metric, double maxMs) {
		return new RouteMetric(metric.routeId(), metric.uri(), metric.count(), metric.avgMs(), maxMs,
				metric.clientErrorCount(), metric.clientErrorRate(), metric.errorCount(), metric.errorRate());
	}

	private static String key(Sample sample) {
		return sample.label(ROUTE_ID) + '\u0000' + sample.label(STATUS);
	}

	private static boolean isStatusClass(String httpStatusCode, char leadingDigit) {
		return httpStatusCode != null && httpStatusCode.length() == 3 && httpStatusCode.charAt(0) == leadingDigit;
	}

}
