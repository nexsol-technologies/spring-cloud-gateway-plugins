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

package ch.nexsol.gateway.commons.security;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import org.springframework.http.HttpMethod;
import org.springframework.http.server.PathContainer;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher.MatchResult;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatchers;
import org.springframework.web.util.pattern.PathPatternParser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Tests that {@link PathPatternIndexMatcher} gives the verdict of
 * {@link ServerWebExchangeMatchers#pathMatchers(String...)}, and {@link PathPatternIndex}
 * the verdict of a scan over the patterns parsed as written, for the patterns the plugins
 * declare and for request paths written to fool a lookup by first segment.
 */
class PathPatternIndexEquivalenceTests {

	private static final Map<String, List<String>> PATTERNS = Map
		.of("console",
				List.of("/ui", "/ui/routes", "/ui/routes/list", "/ui/routes/reload", "/ui/routes/test", "/ui/routes/db",
						"/ui/routes/db/list", "/ui/routes/db/new", "/ui/routes/db/{id}", "/ui/routes/db/{id}/edit",
						"/ui/routes/db/element-args/{kind}/{index}", "/ui/routes/db/filter-row",
						"/ui/routes/db/predicate-row", "/ui/audit", "/ui/audit/events", "/ui/insights/",
						"/ui/insights/loggers/**", "/ui/metrics", "/ui/metrics/data", "/ui/metrics/instances",
						"/ui/metrics/instances/data", "/ui/openapi", "/ui/passive-scan", "/ui/passive-scan/findings",
						"/ui/service-graph", "/ui/service-graph/data", "/ui/login", "/ui/logout", "/ui/forbidden",
						"/css/bootstrap.min.css", "/css/gateway-ui.css", "/js/gateway-ui.js", "/js/echarts.min.js",
						"/img/logo.png", "/oauth2/authorization/**", "/login/oauth2/code/**", "/api/gateway/routes",
						"/api/gateway/routes/{id}", "/api/gateway/routes/available-filters/{filter}/args",
						"/passive-scan/findings", "/passive-scan/findings/clear", "/v3/api-docs", "/v3/api-docs/*",
						"/swagger-ui.html", "/swagger-ui/**", "/webjars/swagger-ui/**", "/mcp", "/sse", "/mcp/message"),
				"routes",
				List.of("/api/gateway/routes", "/api/gateway/routes/{id}", "/api/gateway/routes/available-predicates",
						"/api/gateway/routes/available-predicates/{predicate}/args",
						"/api/gateway/routes/available-filters", "/api/gateway/routes/available-filters/{filter}/args"),
				"passive-scan",
				List.of("/passive-scan/findings", "/passive-scan/summary", "/passive-scan/coverage",
						"/passive-scan/routes", "/passive-scan/export", "/passive-scan/findings/clear"),
				"mcp", List.of("/mcp", "/sse", "/mcp/message"), "hub",
				List.of("/v3/api-docs", "/v3/api-docs.json", "/v3/api-docs.yaml", "/v3/api-docs/swagger-config",
						"/swagger-ui.html", "/v3/api-docs/*", "/swagger-ui/**", "/webjars/swagger-ui/**"),
				"adversarial",
				List.of("/{tenant}/admin", "/*.js", "/u?/routes", "/ui{suffix}/x", "/UI/Upper", "/%75i/encoded",
						"/ui;a=b/params", "noleadingslash/x", "", "/", "//ui", "/a/**", "/**/tail"),
				"catch-all", List.of("/ui/routes", "/**"), "capture-all", List.of("/{*rest}"), "one-segment",
				List.of("/*"));

	private static final List<String> PATHS = List.of("", "/", "//", "/ui", "/ui/", "/uix", "/u", "/ui/routes",
			"/ui/routes/", "/ui//routes", "//ui/routes", "/ui;x=y/routes", "/ui;x=y", "/%75i/routes", "/u%69/routes",
			"/%75%69", "/UI/routes", "/Ui/Routes", "/UI/Upper", "/ui%2Froutes", "/ui/routes?x=1", "/ui/routes/db/42",
			"/ui/routes/db/42/", "/ui/routes/db/42/edit", "/ui/routes/db/42;v=1/edit", "/ui/routes/db/%34%32/edit",
			"/ui/routes/db/element-args/predicate/0", "/ui/insights", "/ui/insights/", "/ui/insights/loggers",
			"/ui/insights/loggers/a/b", "/ui/login", "/ui/find_pwd", "/css/gateway-ui.css", "/js/echarts.min.js",
			"/js/other.js", "/x.js", "/js", "/img/logo.png", "/oauth2/authorization/keycloak",
			"/login/oauth2/code/keycloak", "/api/gateway/routes", "/api/gateway/routes/", "/api/gateway/routes/abc",
			"/api/gateway/routes/a/b", "/api/gateway/routes/available-filters/StripPrefix/args",
			"/passive-scan/findings", "/passive-scan/findings/clear", "/passive-scan/findings/clear/",
			"/passive-scan/other", "/mcp", "/mcp/", "/mcp/message", "/MCP", "/sse", "/v3/api-docs", "/v3/api-docs.json",
			"/v3/api-docs/service-a", "/v3/api-docs/a/b", "/v3/api-docs/", "/swagger-ui.html", "/swagger-ui/index.html",
			"/swagger-ui", "/webjars/swagger-ui/x.css", "/tenant/admin", "/a", "/a/b/c", "/ua/routes", "/ui/x",
			"/uiv/x", "/%2575i/encoded", "/%75i/encoded", "/ui;a=b/params", "/ui/params", "/noleadingslash/x",
			"/b/tail", "/tail", "/x/y/tail", "/ui/routes/anything");

	private static final List<String[]> UNDER_CONTEXT_PATH = List.<String[]>of(new String[] { "/ctx", "/ctx" },
			new String[] { "/ctx/", "/ctx" }, new String[] { "/ctx/ui", "/ctx" },
			new String[] { "/ctx/ui/routes", "/ctx" }, new String[] { "/ctx/uix", "/ctx" },
			new String[] { "/ctx/ui;x=y/routes", "/ctx" }, new String[] { "/ui/ui/routes", "/ui" },
			new String[] { "/ui/routes", "/ui" });

	@Test
	void givesTheVerdictOfPathMatchers() {
		List<String> differences = new ArrayList<>();
		PATTERNS.forEach((name, patterns) -> {
			ServerWebExchangeMatcher expected = ServerWebExchangeMatchers.pathMatchers(patterns.toArray(String[]::new));
			ServerWebExchangeMatcher actual = new PathPatternIndexMatcher(patterns);
			for (MockServerHttpRequest request : requests()) {
				boolean before = isMatch(expected, request);
				boolean after = isMatch(actual, request);
				if (before != after) {
					differences.add(name + " " + request.getPath() + " (context " + request.getPath().contextPath()
							+ "): pathMatchers=" + before + ", index=" + after);
				}
			}
		});
		assertThat(differences).isEmpty();
	}

	@Test
	void givesTheVerdictOfAScanOverThePatternsParsedAsWritten() {
		List<String> differences = new ArrayList<>();
		PATTERNS.forEach((name, patterns) -> {
			PathPatternIndex index = new PathPatternIndex(patterns);
			for (MockServerHttpRequest request : requests()) {
				PathContainer path = request.getPath().pathWithinApplication();
				boolean before = patterns.stream()
					.map(PathPatternParser.defaultInstance::parse)
					.anyMatch((pattern) -> pattern.matches(path));
				boolean after = index.matches(path);
				if (before != after) {
					differences.add(name + " " + request.getPath() + ": scan=" + before + ", index=" + after);
				}
			}
		});
		assertThat(differences).isEmpty();
	}

	@Test
	void matchesAndMissesAsTheConsoleExpects() {
		PathPatternIndexMatcher matcher = new PathPatternIndexMatcher(PATTERNS.get("console"));

		StepVerifier.create(matcher.matches(exchange("/%75i/routes")))
			.expectNextMatches(MatchResult::isMatch)
			.verifyComplete();
		StepVerifier.create(matcher.matches(exchange("/ui/find_pwd")))
			.expectNextMatches((result) -> !result.isMatch())
			.verifyComplete();
		StepVerifier.create(matcher.matches(exchange("/anything/else")))
			.expectNextMatches((result) -> !result.isMatch())
			.verifyComplete();
	}

	@Test
	void anEmptyIndexMatchesNothing() {
		PathPatternIndex index = new PathPatternIndex(List.of());

		assertThat(index.matches(PathContainer.parsePath("/ui"))).isFalse();
		assertThat(index.matches(PathContainer.parsePath(""))).isFalse();
	}

	@Test
	void refusesToBuildOverNoPatternAsPathMatchersDoes() {
		assertThatIllegalArgumentException().isThrownBy(() -> ServerWebExchangeMatchers.pathMatchers(new String[0]));
		assertThatIllegalArgumentException().isThrownBy(() -> new PathPatternIndexMatcher(List.of()));
	}

	private static List<MockServerHttpRequest> requests() {
		List<MockServerHttpRequest> requests = new ArrayList<>();
		for (String path : PATHS) {
			requests.add(MockServerHttpRequest.method(HttpMethod.GET, URI.create("http://localhost" + path)).build());
		}
		for (String[] pathAndContext : UNDER_CONTEXT_PATH) {
			requests
				.add(MockServerHttpRequest.method(HttpMethod.GET, URI.create("http://localhost" + pathAndContext[0]))
					.contextPath(pathAndContext[1])
					.build());
		}
		return requests;
	}

	private static boolean isMatch(ServerWebExchangeMatcher matcher, MockServerHttpRequest request) {
		return Boolean.TRUE
			.equals(matcher.matches(MockServerWebExchange.from(request)).map(MatchResult::isMatch).block());
	}

	private static MockServerWebExchange exchange(String path) {
		return MockServerWebExchange
			.from(MockServerHttpRequest.method(HttpMethod.GET, URI.create("http://localhost" + path)).build());
	}

}
