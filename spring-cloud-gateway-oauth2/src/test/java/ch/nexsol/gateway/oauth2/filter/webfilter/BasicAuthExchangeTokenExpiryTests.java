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

package ch.nexsol.gateway.oauth2.filter.webfilter;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import ch.nexsol.gateway.oauth2.filter.webfilter.BasicAuthExchangeToAccessTokenGatewayWebFilter.BasicValue;
import ch.nexsol.gateway.oauth2.properties.BasicAuthExchangeToAccessTokenProperties;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import io.micrometer.observation.ObservationRegistry;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import reactor.core.publisher.Mono;

import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.cache.CacheManager;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilterChain;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests how long a token is reused when its own claims do not say when it expires: an
 * opaque token, or a JWT carrying no {@code exp}. The token response announces a lifetime
 * in {@code expires_in}, and that is what the token is kept for.
 */
@ExtendWith(OutputCaptureExtension.class)
class BasicAuthExchangeTokenExpiryTests {

	private static final String PREFIX = "exchange";

	private static final String CLIENT_ID = "my-client";

	private static final String SECRET = "my-secret";

	private static final String CACHE_NAME = "basicauth-token-exchange.cache";

	private final AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();

	private final WebFilterChain chain = (exchange) -> {
		this.forwarded.set(exchange);
		return Mono.empty();
	};

	private MockWebServer authorizationServer;

	@BeforeEach
	void startAuthorizationServer() throws IOException {
		this.authorizationServer = new MockWebServer();
		this.authorizationServer.start();
	}

	@AfterEach
	void stopAuthorizationServer() throws IOException {
		this.authorizationServer.shutdown();
	}

	@Test
	void reusesAnOpaqueTokenForTheLifetimeTheResponseAnnounces(CapturedOutput output) {
		this.authorizationServer.enqueue(tokenResponse("opaque-token-1", 3600));
		this.authorizationServer.enqueue(tokenResponse("opaque-token-2", 3600));
		BasicAuthExchangeToAccessTokenGatewayWebFilter filter = filter(new ConcurrentMapCacheManager());

		serve(filter);
		serve(filter);

		assertThat(this.authorizationServer.getRequestCount()).isEqualTo(1);
		assertThat(bearer()).isEqualTo("Bearer opaque-token-1");
		assertThat(output.getAll()).doesNotContain("\tat ");
	}

	@Test
	void reusesAJwtWithoutExpirationForTheLifetimeTheResponseAnnounces() {
		String token = new PlainJWT(new JWTClaimsSet.Builder().subject(CLIENT_ID).build()).serialize();
		this.authorizationServer.enqueue(tokenResponse(token, 3600));
		this.authorizationServer.enqueue(tokenResponse("another-token", 3600));
		BasicAuthExchangeToAccessTokenGatewayWebFilter filter = filter(new ConcurrentMapCacheManager());

		serve(filter);
		serve(filter);

		assertThat(this.authorizationServer.getRequestCount()).isEqualTo(1);
		assertThat(bearer()).isEqualTo("Bearer " + token);
	}

	@Test
	void exchangesAgainOnceTheAnnouncedLifetimeIsOver() {
		// Within the 30 second margin the filter keeps before an expiry.
		this.authorizationServer.enqueue(tokenResponse("short-lived", 10));
		this.authorizationServer.enqueue(tokenResponse("fresh", 3600));
		BasicAuthExchangeToAccessTokenGatewayWebFilter filter = filter(new ConcurrentMapCacheManager());

		serve(filter);
		serve(filter);

		assertThat(this.authorizationServer.getRequestCount()).isEqualTo(2);
		assertThat(bearer()).isEqualTo("Bearer fresh");
	}

	@Test
	void theExpirationOfTheJwtWinsOverTheAnnouncedLifetime() {
		String expired = new PlainJWT(
				new JWTClaimsSet.Builder().expirationTime(Date.from(Instant.now().minus(Duration.ofMinutes(1))))
					.build())
			.serialize();
		this.authorizationServer.enqueue(tokenResponse(expired, 3600));
		this.authorizationServer.enqueue(tokenResponse("fresh", 3600));
		BasicAuthExchangeToAccessTokenGatewayWebFilter filter = filter(new ConcurrentMapCacheManager());

		serve(filter);
		serve(filter);

		assertThat(this.authorizationServer.getRequestCount()).isEqualTo(2);
		assertThat(bearer()).isEqualTo("Bearer fresh");
	}

	@Test
	void anOpaqueTokenThisInstanceDidNotObtainIsAQuietMiss(CapturedOutput output) {
		// Written by another instance sharing the cache: nothing here says when it
		// expires.
		CacheManager shared = new ConcurrentMapCacheManager();
		shared.getCache(CACHE_NAME).put(new BasicValue(CLIENT_ID, SECRET).getKey(), "opaque-from-elsewhere");
		this.authorizationServer.enqueue(tokenResponse("opaque-token-1", 3600));
		this.authorizationServer.enqueue(tokenResponse("opaque-token-2", 3600));
		BasicAuthExchangeToAccessTokenGatewayWebFilter filter = filter(shared);

		serve(filter);

		assertThat(bearer()).isEqualTo("Bearer opaque-token-1");
		assertThat(output.getAll()).doesNotContain("\tat ").doesNotContain("ERROR");

		// The token this instance obtained replaced it, and is known here.
		serve(filter);

		assertThat(this.authorizationServer.getRequestCount()).isEqualTo(1);
		assertThat(bearer()).isEqualTo("Bearer opaque-token-1");
	}

	private void serve(BasicAuthExchangeToAccessTokenGatewayWebFilter filter) {
		String credentials = Base64.getEncoder().encodeToString((CLIENT_ID + ":" + SECRET).getBytes());
		MockServerWebExchange exchange = MockServerWebExchange
			.from(MockServerHttpRequest.get("http://gateway.example/api/resource")
				.header(HttpHeaders.AUTHORIZATION, "Basic " + credentials)
				.build());
		filter.filter(exchange, this.chain).block(Duration.ofSeconds(10));
	}

	private String bearer() {
		return this.forwarded.get().getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
	}

	private BasicAuthExchangeToAccessTokenGatewayWebFilter filter(CacheManager cacheManager) {
		Map<String, String> source = Map.of(PREFIX + ".token-uris." + CLIENT_ID,
				this.authorizationServer.url("/oauth/token").toString());
		BasicAuthExchangeToAccessTokenProperties properties = new Binder(new MapConfigurationPropertySource(source))
			.bind(PREFIX, BasicAuthExchangeToAccessTokenProperties.class)
			.get();
		return new BasicAuthExchangeToAccessTokenGatewayWebFilter(properties, cacheManager, ObservationRegistry.NOOP,
				WebClient.builder());
	}

	private static MockResponse tokenResponse(String accessToken, long expiresIn) {
		return new MockResponse().setResponseCode(200)
			.setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
			.setBody("{\"access_token\": \"" + accessToken + "\", \"token_type\": \"Bearer\", \"expires_in\": "
					+ expiresIn + "}");
	}

}
