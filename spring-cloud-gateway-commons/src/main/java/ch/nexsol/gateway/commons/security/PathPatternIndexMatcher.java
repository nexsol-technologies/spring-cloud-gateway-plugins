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

import java.util.Collection;

import reactor.core.publisher.Mono;

import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatchers;
import org.springframework.util.Assert;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.util.pattern.PathPatternParser;

/**
 * A {@link ServerWebExchangeMatcher} over a {@link PathPatternIndex}, giving the verdict
 * {@link ServerWebExchangeMatchers#pathMatchers(String...)} gives over the same patterns
 * without asking each of them in turn. Meant for
 * {@code ServerHttpSecurity.securityMatcher}, which every request reaching the gateway
 * goes through.
 * <p>
 * A match carries no URI template variable: a chain reads its security matcher as a yes
 * or a no.
 * <p>
 * Kept apart from the index, which the audit and passive-scan web filters load on
 * gateways without Spring Security.
 */
public final class PathPatternIndexMatcher implements ServerWebExchangeMatcher {

	private final PathPatternIndex index;

	/**
	 * Create a matcher over the given patterns, parsed as
	 * {@link ServerWebExchangeMatchers#pathMatchers(String...)} parses them: a pattern
	 * without a leading {@code /} is given one.
	 * @param patterns the path patterns, at least one
	 */
	public PathPatternIndexMatcher(Collection<String> patterns) {
		Assert.notEmpty(patterns, "patterns cannot be empty");
		this.index = new PathPatternIndex(
				patterns.stream().map(PathPatternParser.defaultInstance::initFullPathPattern).toList());
	}

	@Override
	public Mono<MatchResult> matches(ServerWebExchange exchange) {
		return this.index.matches(exchange.getRequest().getPath().pathWithinApplication()) ? MatchResult.match()
				: MatchResult.notMatch();
	}

}
