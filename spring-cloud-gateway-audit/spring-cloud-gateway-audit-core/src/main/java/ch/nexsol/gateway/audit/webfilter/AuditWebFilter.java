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

package ch.nexsol.gateway.audit.webfilter;

import java.util.List;

import ch.nexsol.gateway.audit.AuditEvent;
import ch.nexsol.gateway.audit.AuditEventFactory;
import ch.nexsol.gateway.audit.AuditEventPublisher;
import ch.nexsol.gateway.commons.security.PathPatternIndex;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Mono;

import org.springframework.core.Ordered;
import org.springframework.http.server.PathContainer;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;

/**
 * Global {@link WebFilter} auditing every request and response. Registered only when
 * {@code spring.cloud.gateway.server.webflux.audit.web-filter.enabled} is {@code true}.
 * <p>
 * Runs at {@link Ordered#LOWEST_PRECEDENCE} so it sees the authenticated principal wired
 * by the security web filters and captures the fully written response.
 * <p>
 * Exchanges whose path matches one of the excluded patterns are passed through untouched:
 * no event is built, and nothing reaches the publisher. Nor is one built for an exchange
 * the {@code Audit} filter of its route audited: see {@link #AUDITED_ATTRIBUTE}.
 */
public class AuditWebFilter implements WebFilter, Ordered {

	/**
	 * Exchange attribute the {@code Audit} route filter sets on an exchange it audits.
	 * That filter sits where its route declared it, behind the filters that rewrite the
	 * request, so its event carries the request the route transmits: this filter, which
	 * only ever sees the request as the client sent it, publishes nothing for such an
	 * exchange.
	 */
	public static final String AUDITED_ATTRIBUTE = AuditWebFilter.class.getName() + ".audited";

	private static final Logger LOG = LoggerFactory.getLogger(AuditWebFilter.class);

	private final AuditEventFactory eventFactory;

	private final AuditEventPublisher publisher;

	private final PathPatternIndex excludedPaths;

	/**
	 * Create a new filter.
	 * @param eventFactory the factory building the audit event
	 * @param publisher the publisher delivering the audit event
	 * @param excludePaths the path patterns never audited
	 */
	public AuditWebFilter(AuditEventFactory eventFactory, AuditEventPublisher publisher, List<String> excludePaths) {
		this.eventFactory = eventFactory;
		this.publisher = publisher;
		this.excludedPaths = new PathPatternIndex(excludePaths);
	}

	@Override
	public int getOrder() {
		return Ordered.LOWEST_PRECEDENCE;
	}

	@Override
	public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
		if (isExcluded(exchange)) {
			return chain.filter(exchange);
		}
		return audit(exchange, chain.filter(exchange), this.eventFactory, this.publisher, true);
	}

	/**
	 * Run the rest of the processing of an exchange, then publish its audit event.
	 * <p>
	 * The exchange is audited whatever its outcome: an upstream that refused the
	 * connection or timed out is exactly what an audit trail has to keep, so the event is
	 * published before the failure is propagated. A failure to build or publish the event
	 * is logged and swallowed.
	 * @param exchange the exchange to audit
	 * @param processing the rest of the processing of the exchange
	 * @param eventFactory the factory building the audit event
	 * @param publisher the publisher delivering the audit event
	 * @return the outcome of the processing, once the event is published
	 */
	public static Mono<Void> audit(ServerWebExchange exchange, Mono<Void> processing, AuditEventFactory eventFactory,
			AuditEventPublisher publisher) {
		return audit(exchange, processing, eventFactory, publisher, false);
	}

	private static Mono<Void> audit(ServerWebExchange exchange, Mono<Void> processing, AuditEventFactory eventFactory,
			AuditEventPublisher publisher, boolean unlessItsRouteDid) {
		return processing.then(publish(exchange, null, eventFactory, publisher, unlessItsRouteDid))
			.onErrorResume(
					(ex) -> publish(exchange, ex, eventFactory, publisher, unlessItsRouteDid).then(Mono.error(ex)));
	}

	private boolean isExcluded(ServerWebExchange exchange) {
		PathContainer path = exchange.getRequest().getPath().pathWithinApplication();
		return this.excludedPaths.matches(path);
	}

	private static Mono<Void> publish(ServerWebExchange exchange, Throwable failure, AuditEventFactory eventFactory,
			AuditEventPublisher publisher, boolean unlessItsRouteDid) {
		// Asked once the processing is over, which is when the route filter has run, if
		// the exchange reached it at all.
		return Mono
			.defer(() -> (unlessItsRouteDid && exchange.getAttribute(AUDITED_ATTRIBUTE) != null)
					? Mono.<AuditEvent>empty() : eventFactory.create(exchange, failure))
			.doOnNext(publisher::publish)
			.onErrorResume((ex) -> {
				LOG.warn("audit event publication failed", ex);
				return Mono.empty();
			})
			.then();
	}

}
