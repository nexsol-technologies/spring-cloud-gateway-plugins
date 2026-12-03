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

package ch.nexsol.gateway.ui.autoconfigure;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

import ch.nexsol.gateway.commons.security.SecuredPathsContribution;
import org.junit.jupiter.api.Test;

import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ReactiveWebApplicationContextRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.userdetails.MapReactiveUserDetailsService;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatchers;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests that the console chain catches exactly the requests a path matcher over the
 * declared paths catches, in either mode, for request paths written to slip past a
 * lookup: encoded letters, path parameters, doubled slashes, a different case, a context
 * path.
 */
class GatewayUiSecurityChainSelectionTests {

	private static final List<String> PATHS = List.of("", "/", "/ui", "/ui/", "/uix", "/UI", "/%75i", "/ui;x=y",
			"/ui/audit", "/%75i/audit", "/ui;v=1/audit", "/ui//audit", "//ui/audit", "/ui/audit/", "/Ui/Audit",
			"/ui/find_pwd", "/css/gateway-ui.css", "/css;x=y/gateway-ui.css", "/c%73s/gateway-ui.css",
			"/css/gateway-ui.css/x", "/img/logo.png", "/ui/login", "/u%69/login", "/ui/logout", "/ui/forbidden",
			"/anything", "/api/gateway/routes", "/js/htmx.min.js", "/js/unknown.js");

	private final ReactiveWebApplicationContextRunner runner = new ReactiveWebApplicationContextRunner()
		.withConfiguration(
				AutoConfigurations.of(GatewayUiAutoConfiguration.class, GatewayUiSecurityAutoConfiguration.class))
		.withUserConfiguration(WebFluxSecurityConfiguration.class);

	@Test
	void anOpenConsoleCatchesWhatAPathMatcherOverItsPathsCatches() {
		this.runner.run((context) -> {
			assertThat(context).hasNotFailed();
			assertThat(differences(context)).isEmpty();
		});
	}

	@Test
	void anAuthenticatedConsoleCatchesWhatAPathMatcherOverItsPathsCatches() {
		this.runner.withPropertyValues("spring.cloud.gateway.server.webflux.ui.security.mode=authenticated")
			.run((context) -> {
				assertThat(context).hasNotFailed();
				assertThat(differences(context)).isEmpty();
			});
	}

	@Test
	void catchesAnEncodedOrParameterisedConsolePathAndLeavesAGatewayRouteAlone() {
		this.runner.run((context) -> {
			SecurityWebFilterChain chain = context.getBean("gatewayUiSecurityWebFilterChain",
					SecurityWebFilterChain.class);
			assertThat(matches(chain, request("/%75i/audit"))).isTrue();
			assertThat(matches(chain, request("/ui;v=1/audit"))).isTrue();
			assertThat(matches(chain, request("/uix"))).isFalse();
			assertThat(matches(chain, request("/ui/find_pwd"))).isFalse();
		});
	}

	private static List<String> differences(ApplicationContext context) {
		List<String> declared = new ArrayList<>();
		context.getBeanProvider(SecuredPathsContribution.class).orderedStream().forEach((contribution) -> {
			declared.addAll(contribution.paths());
			declared.addAll(contribution.openPaths());
			declared.addAll(contribution.writePaths());
		});
		ServerWebExchangeMatcher expected = ServerWebExchangeMatchers.pathMatchers(declared.toArray(String[]::new));
		SecurityWebFilterChain chain = context.getBean("gatewayUiSecurityWebFilterChain", SecurityWebFilterChain.class);
		List<String> differences = new ArrayList<>();
		for (MockServerHttpRequest request : requests()) {
			boolean before = Boolean.TRUE.equals(expected.matches(MockServerWebExchange.from(request))
				.map(ServerWebExchangeMatcher.MatchResult::isMatch)
				.block());
			boolean after = matches(chain, request);
			if (before != after) {
				differences.add(request.getPath() + " (context " + request.getPath().contextPath() + "): pathMatchers="
						+ before + ", chain=" + after);
			}
		}
		return differences;
	}

	private static List<MockServerHttpRequest> requests() {
		List<MockServerHttpRequest> requests = new ArrayList<>();
		PATHS.forEach((path) -> requests.add(request(path)));
		requests.add(MockServerHttpRequest.method(HttpMethod.GET, URI.create("http://localhost/ctx/ui/audit"))
			.contextPath("/ctx")
			.build());
		requests.add(MockServerHttpRequest.method(HttpMethod.GET, URI.create("http://localhost/ctx/uix"))
			.contextPath("/ctx")
			.build());
		return requests;
	}

	private static MockServerHttpRequest request(String path) {
		return MockServerHttpRequest.method(HttpMethod.GET, URI.create("http://localhost" + path)).build();
	}

	private static boolean matches(SecurityWebFilterChain chain, MockServerHttpRequest request) {
		return Boolean.TRUE.equals(chain.matches(MockServerWebExchange.from(request)).block());
	}

	/**
	 * Provides the {@link ServerHttpSecurity} prototype the chain is built from, and a
	 * user directory for the authenticated mode to sign in against.
	 */
	@Configuration(proxyBeanMethods = false)
	@EnableWebFluxSecurity
	static class WebFluxSecurityConfiguration {

		@Bean
		MapReactiveUserDetailsService userDetailsService() {
			return new MapReactiveUserDetailsService(
					User.withUsername("user").password("{noop}password").roles("USER").build());
		}

	}

}
