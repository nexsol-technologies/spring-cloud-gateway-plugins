<p align="center">
  <img src="logo2.png" alt="spring-cloud-gateway-plugins-logo" width="90%"/>
  <br>
  <em>Plugins for Spring Cloud Gateway.</em>
  <br>
</p>
<hr>

# Spring Cloud Gateway plugins by [neXsol technologies](https://nexsol.tech)

[![Apache License 2](https://img.shields.io/badge/license-ASF2-blue.svg)](https://www.apache.org/licenses/LICENSE-2.0.txt)
![Build Status](https://github.com/nexsol-technologies/spring-cloud-gateway-plugins/actions/workflows/build-main.yml/badge.svg?branch=main)
[![codecov](https://codecov.io/github/nexsol-technologies/spring-cloud-gateway-plugins/graph/badge.svg?token=VF9UVFJKDC)](https://codecov.io/github/nexsol-technologies/spring-cloud-gateway-plugins)
![Maven Central Version](https://img.shields.io/maven-central/v/ch.nexsol-tech.gateway/spring-cloud-gateway-plugins)




Drop-in plugins for a Spring Cloud Gateway (WebFlux) application: route sources, security
filters, auditing, observability, OWASP analysis of the live traffic, and a web console that
lights up a view per plugin present on the classpath. Each one is activated by configuration
alone.

The console runs live in your browser at
[nexsol-technologies.github.io/spring-cloud-gateway-plugins](https://nexsol-technologies.github.io/spring-cloud-gateway-plugins/),
on invented traffic, and these READMEs are published with search and
navigation at [nexsol-technologies.github.io/spring-cloud-gateway-plugins/docs](https://nexsol-technologies.github.io/spring-cloud-gateway-plugins/docs/).

```xml
<dependency>
    <groupId>ch.nexsol-tech.gateway</groupId>
    <artifactId>spring-cloud-gateway-ui</artifactId>
    <version>${spring-cloud-gateway-plugins.version}</version>
</dependency>
```

## Plugins

| Plugin | What it does |
| --- | --- |
| [ui](spring-cloud-gateway-ui/README.md) | A web console under `/ui`: the resolved routes and the source each came from, a route tester, a traffic chart, the health of every instance, a service graph, a live audit tail, and the OWASP findings with a security score per route. Also where the HTTP endpoints of the other plugins are governed |
| [routes](spring-cloud-gateway-routes/README.md) | Route definitions from pluggable sources aggregated into one locator: a database (with a management view), JSON/YAML files, a Config Server, OpenAPI contracts |
| [filters](spring-cloud-gateway-filters/README.md) | `Authorization`, `ConvertHttpMethod`, `CorrelationId`, `IdentityPropagation`, `Maintenance` and `Recaptcha` |
| [oauth2](spring-cloud-gateway-oauth2/README.md) | Multi-tenant authentication, JWT validation, Basic-to-Bearer exchange, and the `AuthorizationToken` filter validating an access token per route |
| [audit](spring-cloud-gateway-audit/README.md) | Audits requests and responses — JWT, request, response, trace and route attributes, toggled by group — and pushes them to a pluggable provider (Redis, Kafka, database) |
| [metrics](spring-cloud-gateway-metrics/README.md) | The figures the console plots: traffic per route, health per instance. Local by default, consolidated across instances through Prometheus, Redis or the service registry |
| [service-graph](spring-cloud-gateway-service-graph/README.md) | Who calls what: one counter per routed exchange, from the client a token was issued to towards the service a route targets. Read back locally, from Redis, from Prometheus, or from the graph Tempo derives from spans |
| [openapi-validation](spring-cloud-gateway-openapi-validation/README.md) | Holds the requests and responses of a route against an OpenAPI contract, each direction enforced or reported on separately, every outcome counted and audited |
| [pentest](spring-cloud-gateway-pentest/README.md) | Passively analyses the live traffic for OWASP issues — missing security headers, permissive CORS, weak JWTs, secrets in the URL, verbose errors — raising findings without sending any traffic of its own |
| [mcp](spring-cloud-gateway-mcp/README.md) | An MCP server an agent reads the gateway through — the routes and their sources, the traffic per route, the OWASP findings and the security score per route — and, with the hub module, every API the OpenAPI hub documents as tools, called through the gateway as the caller. On `/mcp`, secured by the plugin itself — Basic or a Bearer token, with OAuth discovery for the client — or by the console when it is there |
| [hub-openapi](spring-cloud-gateway-hub-openapi/README.md) | Aggregates the OpenAPI documentation of the downstream services into a single Swagger UI |
| [commons](spring-cloud-gateway-commons/README.md) | The contracts the plugins share: how a plugin declares the paths it serves, how it secures them on its own without the console, and how the running instance is named |

## Samples

[spring-cloud-gateway-samples](spring-cloud-gateway-samples/README.md) — one runnable gateway
per plugin, plus four exercising them in combination. Start with
[gateway-full](spring-cloud-gateway-samples/gateway/gateway-full/README.md) to see everything
at once.

## Tools

[tools](tools/README.md) — scripts for the maintenance of this repository, such as re-capturing
the screenshots of the console the READMEs embed.

## Compatibility

Java 21 and a Spring Boot (WebFlux) application. A release line is fixed to one Spring Boot
line and is never moved to another one:

| Line | Spring Boot | Spring Cloud | Status |
| --- | --- | --- | --- |
| `1.24.x` | 4.2.Y | 2026.0.x | Current, developed on `main` |
| `1.23.x` | 4.1.Y | 2025.1.x | Maintained on `spring_boot_4.1.x` |
| `1.14.x` | 4.0.Y | 2025.1.x | Maintained on `spring_boot_4.0.x` |
| `1.5.x` – `1.13.x`, `1.15.x` – `1.22.x` | 4.0.Y, 4.1.Y | 2025.1.x | End of life |
| `1.0.x` – `1.3.x` | 3.5.Y | 2025.0.x | End of life |

## AOT and native image

Since `1.19.0`, every plugin ships the reachability metadata its own classes need, so an
application carrying them builds with Spring ahead-of-time processing, against a JDK AOT cache,
and as a GraalVM native image. Two samples stand for them:
[gateway-full-aot-jvm](spring-cloud-gateway-samples/gateway/gateway-full-aot-jvm/README.md) for
the two builds that stay on the JVM, and
[gateway-full-native](spring-cloud-gateway-samples/gateway/gateway-full-native/README.md) for the
image.

Ahead-of-time processing evaluates the `@Conditional` annotations at build time, and the
plugins here are gated on properties — all but the console, which is on whenever it is on the
classpath: build with the profile and the properties the application will run with. In a
native image, the load balancer reaches only the services named at build time in
`spring.cloud.loadbalancer.eager-load.clients` — an `lb://` route to any other one fails.
On Java 25, start the image with `-Dio.netty.noUnsafe=false`: Netty 4.2 otherwise frees its
direct buffers through `Arena.ofShared()`, which an image rejects by default, and the thread
freeing one dies — a Redis client then never finishes shutting down, and neither does the
gateway. The [native sample](spring-cloud-gateway-samples/gateway/gateway-full-native/README.md)
sets it in its `main` method.
A class data sharing archive and an AOT cache are not concerned — they record the classes a run
loaded and nothing else.

## Software bill of materials

Every published module ships a CycloneDX 1.6 SBOM next to its jar, under the `cyclonedx`
classifier, in JSON:

```
ch/nexsol-tech/gateway/spring-cloud-gateway-ui/<version>/spring-cloud-gateway-ui-<version>-cyclonedx.json
```

`mvn package` writes the same file, as `bom.json`, to the `target` directory of each module. The samples
are not published and have none.

## Reference documentation

[Spring Cloud Gateway reference documentation](https://docs.spring.io/spring-cloud-gateway/reference/)

## Getting help

Report bugs and ask questions at
https://github.com/nexsol-technologies/spring-cloud-gateway-plugins/issues

## Trademarks and licenses

The source code of neXsol's Spring Cloud Gateway plugins is licensed under the
[Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0).

Spring, Spring Boot and Spring Cloud are trademarks of
[Broadcom Inc.](https://www.broadcom.com/) and/or its subsidiaries in the U.S. and other
countries.
