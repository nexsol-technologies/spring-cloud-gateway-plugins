# spring-cloud-gateway-routes-security

Lets a gateway route declare itself **public**, so requests targeting it bypass Spring
Security (Basic auth, OAuth 2.0). Works with every route source: a route is public when its
metadata carries `public: true` (a boolean, or the string `"true"` in any case).

## Install

```xml
<dependency>
    <groupId>ch.nexsol-tech.gateway</groupId>
    <artifactId>spring-cloud-gateway-routes-security</artifactId>
    <version>${spring-cloud-gateway-plugins.version}</version>
</dependency>
```

## Configuration

All properties are under `spring.cloud.gateway.server.webflux.routes-security`. The module is
active as soon as it is on the classpath.

| Property | Default | What it does |
| --- | --- | --- |
| `...routes-security.public-routes.enabled` | `true` | Registers the permissive chain; `false` unwires the feature |

## Declaring a public route

Set `public: true` in the route metadata, whatever the source.

**Files, Config Server:**

```yaml
routes:
  - id: public-api
    uri: https://backend.example.org
    predicates:
      - Path=/public/**
    metadata:
      public: true
```

**OpenAPI source:** `metadata` is carried onto every route the source generates, so this opens
the whole contract:

```yaml
spring.cloud.gateway.server.webflux.routes-openapi.sources[0].metadata.public: true
```

To open only part of it, let the contract say which operations are public — see
[Public routes from the contract](../spring-cloud-gateway-routes-openapi/README.md#public-routes-from-the-contract).

**Database:** tick **Public route** in the routes view, or set the `public_route` column
(`publicRoute` in the REST API).

## How it works

Spring Security runs **before** the gateway resolves the matching route. `PublicRouteMatcher`
replays the route predicates against the exchange to resolve the target route up front, and
matches when that route is flagged public. `RoutesSecurityAutoConfiguration` registers a
permissive `SecurityWebFilterChain` with that matcher, ordered at
`Ordered.HIGHEST_PRECEDENCE + 100` — ahead of the application chains. Spring Security serves a
request with the **first** chain whose matcher matches, so a public route never reaches the
Basic-auth or OAuth 2.0 chains; every other request falls through unchanged.

A public route opens the requests it serves, and nothing else. A controller, a router function
or an Actuator endpoint is dispatched ahead of the routes, so a request one of them answers is
never matched: a public route declared over `Path=/**` leaves the console, the route
management API and `/actuator` behind their own chains.

The matcher runs on every request. Only the routes up to the last public one are replayed, the
public ones first: a request none of them matches costs one predicate per public route, and
nothing while no route is public. A public route whose predicate reads the request body
(`ReadBody`, or the form data) cannot be tried ahead of the others: a request reaching it is
replayed in route order.

## Sample

[gateway-secured](../../spring-cloud-gateway-samples/gateway/gateway-secured/README.md) — port
`8211`.
