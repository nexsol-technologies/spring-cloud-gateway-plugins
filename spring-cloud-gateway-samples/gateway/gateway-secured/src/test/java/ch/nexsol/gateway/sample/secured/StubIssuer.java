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

package ch.nexsol.gateway.sample.secured;

import java.time.Instant;
import java.util.Date;
import java.util.List;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;

/**
 * An authorization server reduced to what a resource server reads from one: the OpenID
 * discovery document and the key set, served on a free port, and access tokens signed
 * with that key.
 */
final class StubIssuer {

	private final RSAKey key;

	private final DisposableServer server;

	StubIssuer() {
		try {
			this.key = new RSAKeyGenerator(2048).keyID("stub").generate();
		}
		catch (JOSEException ex) {
			throw new IllegalStateException(ex);
		}
		String keys = new JWKSet(this.key.toPublicJWK()).toString();
		this.server = HttpServer.create()
			.host("localhost")
			.port(0)
			.route((routes) -> routes
				.get("/.well-known/openid-configuration",
						(request, response) -> response.header("Content-Type", "application/json")
							.sendString(Mono.just(discovery())))
				.get("/jwks",
						(request, response) -> response.header("Content-Type", "application/json")
							.sendString(Mono.just(keys))))
			.bindNow();
	}

	/**
	 * @return the issuer identifier, which is also where the discovery document is read
	 */
	String uri() {
		return "http://localhost:" + this.server.port();
	}

	/**
	 * Signs an access token of this issuer.
	 * @param subject the subject of the token
	 * @param roles the content of its {@code roles} claim
	 * @return the serialized token
	 */
	String token(String subject, List<String> roles) {
		JWTClaimsSet claims = new JWTClaimsSet.Builder().issuer(uri())
			.subject(subject)
			.claim("roles", roles)
			.issueTime(new Date())
			.expirationTime(Date.from(Instant.now().plusSeconds(300)))
			.build();
		SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(this.key.getKeyID()).build(),
				claims);
		try {
			jwt.sign(new RSASSASigner(this.key));
		}
		catch (JOSEException ex) {
			throw new IllegalStateException(ex);
		}
		return jwt.serialize();
	}

	void stop() {
		this.server.disposeNow();
	}

	private String discovery() {
		return """
				{"issuer":"%1$s","jwks_uri":"%1$s/jwks","subject_types_supported":["public"],
				"response_types_supported":["code"],"id_token_signing_alg_values_supported":["RS256"]}"""
			.formatted(uri());
	}

}
