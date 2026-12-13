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

package ch.nexsol.gateway.sample.nativeimage;

import ch.nexsol.gateway.commons.security.SecuredPaths;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.core.NativeDetector;
import org.springframework.security.core.userdetails.MapReactiveUserDetailsService;
import org.springframework.security.core.userdetails.User;

/**
 * Gateway sample carrying every plugin, built as a GraalVM native image.
 * <p>
 * This is the build the hints exist for: a route argument bound reflectively, an OpenAPI
 * contract parsed reflectively and a reading serialized reflectively all fail here, and
 * nowhere else, when their type carries no hint.
 */
@SpringBootApplication
public class NativeGatewayApplication {

	public static void main(String[] args) {
		// On Java 25 Netty leaves sun.misc.Unsafe alone by default and frees its direct
		// buffers through Arena.ofShared(), which an image rejects unless built with
		// -H:+SharedArenaSupport — and GraalVM 25.0.4 fails to compile the Kafka client
		// with it. The thread freeing a buffer dies, and the Redis client, waiting for
		// it, never lets the gateway stop. An image has Unsafe without the restrictions
		// of the JDK, so Netty is told to use it, before any of its classes is loaded.
		if (NativeDetector.inNativeImage() && System.getProperty("io.netty.noUnsafe") == null) {
			System.setProperty("io.netty.noUnsafe", "false");
		}
		SpringApplication.run(NativeGatewayApplication.class, args);
	}

	/**
	 * The one user of this sample, {@code sample} / {@code sample}, with the role the
	 * {@code authorization} route compares against.
	 * <p>
	 * Without a user details service, Spring Boot's management security answers every
	 * path but health and info with a deny-all authentication manager: the actuator's
	 * gateway endpoints, and whatever the plugins put behind the console's security
	 * chain, refuse everybody, since no other identity provider is configured here.
	 */
	@Bean
	MapReactiveUserDetailsService sampleUser() {
		return new MapReactiveUserDetailsService(
				User.withUsername("sample").password("{noop}sample").roles("READ").build());
	}

	/**
	 * The two files this gateway serves to itself from {@code src/main/resources/static}:
	 * the contract the OpenAPI hub probes and the route file the Config Server source
	 * reads. Both are fetched without credentials, which the console's login refuses.
	 * @return the open paths
	 */
	@Bean
	SecuredPaths sampleStaticFiles() {
		return SecuredPaths.open("/openapi/bookstore.yaml", "/config/routes.yaml");
	}

}
