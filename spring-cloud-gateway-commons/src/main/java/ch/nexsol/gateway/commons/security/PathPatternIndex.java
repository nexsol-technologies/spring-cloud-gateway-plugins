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

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.server.PathContainer;
import org.springframework.http.server.PathContainer.PathSegment;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

/**
 * Whether a path matches one of a fixed set of path patterns, asking only the patterns
 * that can match it. A path that matches none, which is what most gateway traffic is for
 * the paths of a plugin, costs one map lookup.
 * <p>
 * A pattern whose first segment is a plain literal ({@code /ui/routes},
 * {@code /api/gateway/**}) can only match a path whose first segment has that literal as
 * its {@link PathSegment#valueToMatch() value to match}, so it is indexed under it. Every
 * other pattern is asked for every path. The patterns give the verdict and the index only
 * chooses which of them to ask, so it is the verdict a scan over all of them gives.
 * <p>
 * The key is read from the parsed {@link PathContainer}, never from the raw path: the
 * value to match is decoded and carries no path parameter, so {@code /%75i/routes} and
 * {@code /ui;v=1/routes} are both looked up under {@code ui}, as the literal of a
 * {@link PathPattern} compares them.
 * <p>
 * Needs no Spring Security; {@link PathPatternIndexMatcher} is the face a security chain
 * uses.
 */
public final class PathPatternIndex {

	private final Map<String, List<PathPattern>> byFirstSegment = new HashMap<>();

	private final List<PathPattern> alwaysAsked = new ArrayList<>();

	/**
	 * Index the given patterns, each parsed as written by
	 * {@link PathPatternParser#defaultInstance}.
	 * @param patterns the path patterns
	 */
	public PathPatternIndex(Collection<String> patterns) {
		for (String pattern : patterns) {
			PathPattern parsed = PathPatternParser.defaultInstance.parse(pattern);
			String literal = literalFirstSegment(pattern);
			if (literal != null) {
				this.byFirstSegment.computeIfAbsent(literal, (key) -> new ArrayList<>()).add(parsed);
			}
			else {
				this.alwaysAsked.add(parsed);
			}
		}
	}

	/**
	 * Whether the path matches at least one of the patterns.
	 * @param path the path, usually {@code request.getPath().pathWithinApplication()}
	 * @return {@code true} if one of the patterns matches it
	 */
	public boolean matches(PathContainer path) {
		String first = firstSegment(path);
		if (first != null) {
			List<PathPattern> candidates = this.byFirstSegment.get(first);
			if (candidates != null && anyMatches(candidates, path)) {
				return true;
			}
		}
		return anyMatches(this.alwaysAsked, path);
	}

	private static boolean anyMatches(List<PathPattern> patterns, PathContainer path) {
		for (PathPattern pattern : patterns) {
			if (pattern.matches(path)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * The value of the first segment of the path. A pattern indexed under a literal
	 * starts with a separator and that literal, so whatever path it matches has a
	 * separator, then a segment equal to the literal: that segment is the first one.
	 */
	private static String firstSegment(PathContainer path) {
		for (PathContainer.Element element : path.elements()) {
			if (element instanceof PathSegment segment) {
				return segment.valueToMatch();
			}
		}
		return null;
	}

	/**
	 * The first segment of the pattern when the parser can only read it as a literal,
	 * else {@code null}. Only the characters the parser never takes for syntax qualify:
	 * {@code *}, {@code ?}, <code>{</code>, <code>}</code> and {@code :} start a wildcard
	 * or a variable, and anything unusual is left to the always-asked list rather than
	 * reasoned about. The default parser compares literals case-sensitively, which is
	 * what the map lookup does.
	 */
	private static String literalFirstSegment(String pattern) {
		if (!pattern.startsWith("/")) {
			return null;
		}
		int end = pattern.indexOf('/', 1);
		String segment = pattern.substring(1, (end != -1) ? end : pattern.length());
		if (segment.isEmpty()) {
			return null;
		}
		for (int i = 0; i < segment.length(); i++) {
			if (!isPlainLiteral(segment.charAt(i))) {
				return null;
			}
		}
		return segment;
	}

	private static boolean isPlainLiteral(char c) {
		return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '-' || c == '_'
				|| c == '.' || c == '~';
	}

}
