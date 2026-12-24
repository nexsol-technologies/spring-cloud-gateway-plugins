# spring-cloud-gateway-routes

Route definition management with pluggable sources. Every source produces standard
`RouteDefinition`s aggregated into the gateway route locator, so the sources combine freely
with each other and with the routes declared in `application.yml`.

## Modules

| Module | Source | Access |
| --- | --- | --- |
| `-core` | Shared caching and refresh infrastructure | — |
| [`-database`](spring-cloud-gateway-routes-database/README.md) | A database (R2DBC), with a console view over it | read/write |
| [`-files`](spring-cloud-gateway-routes-files/README.md) | JSON/YAML files (GitOps, CI pipelines) | read-only |
| [`-configserver`](spring-cloud-gateway-routes-configserver/README.md) | JSON/YAML files served by a Spring Cloud Config Server | read-only |
| [`-openapi`](spring-cloud-gateway-routes-openapi/README.md) | An OpenAPI contract | read-only |
| [`-security`](spring-cloud-gateway-routes-security/README.md) | Route metadata (`public`) → Spring Security | cross-cutting |

> Not to be confused with
> [spring-cloud-gateway-hub-openapi](../spring-cloud-gateway-hub-openapi/README.md), which
> aggregates the OpenAPI *documentation* of downstream services. The `-openapi` module here
> **generates routes** from a contract.

## Install

Add the sub-module matching your source — each is activated by its own `enabled` property and
mixes with the others.

```xml
<dependency>
    <groupId>ch.nexsol-tech.gateway</groupId>
    <artifactId>spring-cloud-gateway-routes-files</artifactId>
    <version>${spring-cloud-gateway-plugins.version}</version>
</dependency>
```

## Combining sources

The definitions of every source reach the route table together, sorted by `order`. A route id
declared by more than one source is **not** deduplicated: both routes exist, and the one with
the lowest order is matched first.

Whatever the source, a route whose metadata carries `public: true` is exempted from Spring
Security by [`-security`](spring-cloud-gateway-routes-security/README.md).

## Refreshing routes

The `files`, `configserver` and `openapi` sources cache their route definitions and reload
them:

* at startup;
* on the source's own trigger (file watch, poll interval, …);
* on `/actuator/refresh` and `/actuator/busrefresh` (Spring Cloud Bus).

```yaml
management.endpoints.web.exposure.include: refresh, busrefresh
```

`-core` reloads **all** of them on `RefreshScopeRefreshedEvent`, re-reading each source from
scratch. The gateway starter brings `spring-cloud-context`, so this is always wired; the
endpoints themselves need Spring Boot Actuator, and `busrefresh` needs Spring Cloud Bus.

* A reload that reads the same definitions changes nothing: the gateway does not rebuild its
  route table, and a route declared without an `id` keeps the one it was given.
* A reload that fails is logged and the previous routes are kept. The OpenAPI source isolates
  each contract instead, see
  [its reloading section](spring-cloud-gateway-routes-openapi/README.md#reloading).

The `database` source is not cached: it reads on demand, so it needs none of this.

## Sample

[gateway-routes-all](../spring-cloud-gateway-samples/gateway/gateway-routes-all/README.md) —
port `8210`, every source at once.
