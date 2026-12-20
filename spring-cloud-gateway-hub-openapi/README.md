# spring-cloud-gateway-hub-openapi

Aggregates the OpenAPI documentation of the downstream services into a single hub — one Swagger
UI served by the gateway, with a dropdown per service, each contract rewritten so "Try it out"
calls the gateway. The console renders the same contracts in its
[OpenAPI view](../spring-cloud-gateway-ui/README.md#openapi).

> To **generate gateway routes** from an OpenAPI contract instead, use
> [routes-openapi](../spring-cloud-gateway-routes/spring-cloud-gateway-routes-openapi/README.md).

## Install

```xml
<dependency>
    <groupId>ch.nexsol-tech.gateway</groupId>
    <artifactId>spring-cloud-gateway-hub-openapi</artifactId>
    <version>${spring-cloud-gateway-plugins.version}</version>
</dependency>
```

## Configuration

All properties are under `spring.cloud.gateway.server.webflux.hub-openapi`.

```yaml
spring.cloud.gateway.server.webflux.hub-openapi:
  enabled: true              # opt-in
  # Required: the address the contracts are rewritten to advertise.
  gateway-uri: http://localhost:8181
  discovery:
    timeout: 2s              # gives up on a service that does not answer
    concurrency: 16          # services probed at the same time
    max-connections: 50      # size of the pool dedicated to the probes
    cache-ttl: 5m            # how long a probe result is remembered
    failure-cache-ttl: 30s   # how long an unreachable or failing service is left alone
  security:
    issuer: GATEWAY          # DOCUMENT (default) | GATEWAY
  max-document-size: 2MB     # largest contract the rewriting may hold in memory
  security-chain-enabled: true
```

| Property | Default | What it does |
| --- | --- | --- |
| `...hub-openapi.enabled` | `false` | Activates the hub |
| `...hub-openapi.gateway-uri` | — | Address the `servers` section of every contract is rewritten to; required |
| `...hub-openapi.discovery.timeout` | `2s` | Bounds a single probe, connection included |
| `...hub-openapi.discovery.concurrency` | `16` | Services probed at the same time, whatever the size of the registry |
| `...hub-openapi.discovery.max-connections` | `50` | Connection pool dedicated to the probes, so they never compete with routed traffic |
| `...hub-openapi.discovery.cache-ttl` | `5m` | How long a probe result — the path found, or "not there" — is remembered; `0` probes on every refresh |
| `...hub-openapi.discovery.failure-cache-ttl` | `30s` | How long a service that could not be reached, or answered a server error, is left alone; `0` probes it on every refresh |
| `...hub-openapi.security.issuer` | `DOCUMENT` | Which issuer the documents advertise: `DOCUMENT` or `GATEWAY` — see [below](#which-issuer-the-documents-advertise) |
| `...hub-openapi.max-document-size` | `2MB` | Largest contract the rewriting holds in memory — see [below](#a-contract-too-large-to-be-rewritten) |
| `...hub-openapi.security-chain-enabled` | `true` | Whether the plugin contributes its own `SecurityWebFilterChain` |

## Discovering contracts through the discovery client

When the gateway routes through the discovery locator, the hub probes every discovered service
for its contract, at `/v3/api-docs.json`, `/v3/api-docs.yaml` then `/v3/api-docs`:

```yaml
spring.cloud.gateway.server.webflux.discovery.locator.enabled: true
```

Without a discovery client the discovery-based beans back off, and the hub serves the
[statically configured contracts](#aggregating-statically-configured-contracts) only.

A service can declare its path in its instance metadata instead, under the key `openapi_path` —
one call instead of up to three. The key is read from the Spring Cloud Commons
`ServiceInstance`, so any discovery client filling that map works:

```yaml
eureka.instance.metadata-map.openapi_path: /v3/api-docs
```

### On Kubernetes

Instance metadata is built from the **Service** labels and annotations, so the declaration is an
annotation on the Service:

```yaml
apiVersion: v1
kind: Service
metadata:
  name: service-a
  annotations:
    openapi_path: /v3/api-docs
```

* *An annotation, not a label*: a label value cannot hold `/`, so the API server rejects it.
* *On the Service, not on the Deployment*: pod annotations are only read with
  `spring.cloud.kubernetes.discovery.metadata.add-pod-annotations`, off by default and needing
  RBAC on `pods`.
* `spring.cloud.kubernetes.discovery.metadata.add-annotations` must stay `true` (its default) and
  `annotations-prefix` unset: under a prefix the key becomes `<prefix>openapi_path`, which the hub
  does not read, and it silently falls back on probing.

### Probing, caching and sizing

The gateway refreshes its routes on every discovery heartbeat, and each refresh probes the
services it does not know about yet. The `discovery.*` defaults keep that cost constant: probing
hundreds of services at once saturates the connection pool, the probes fail with
`PoolAcquirePendingLimitException`, and the gateway stops routing.

| A probe that… | Is |
| --- | --- |
| found the document, or answered "not there" on every candidate path | remembered for `cache-ttl` |
| could not reach the instance, or got a server error | left alone for `failure-cache-ttl`, then retried; an unreachable instance costs one `timeout`, not one per path |
| was refused (`401`, `403`) | retried on every refresh; the remaining paths are still probed, since a rule permitting `/v3/api-docs/**` answers `401` on `/v3/api-docs.json` |

The hub probes the first instance the discovery client lists, and Eureka reorders them after each
fetch. A service whose document was found keeps it when the next instance probed is unreachable
or fails (an `INFO` line says so once); it leaves the hub at once when an instance answers "not
there" everywhere or refuses the document, and after an hour without any probe finding the
document again.

The discovery keeps only the path each document was found at. The documents are fetched, and
their `servers` section rewritten, when the Swagger UI asks.

### A service that does not appear in the hub

A discovered service missing from the dropdown either has no document — normal and silent — or
the hub could not read it, which it logs:

```
WARN  Route ALERT-SERVICE is left out of the OpenAPI hub: http://10.1.2.3:8080/v3/api-docs.json
      answered 401 UNAUTHORIZED. Its document is protected, and the hub reads it anonymously.
```

The same reason is logged once per `cache-ttl`, and again as soon as it changes; set
`ch.nexsol.gateway.openapi.hub` to `debug` for every probe. The probes are anonymous and cannot
be given a credential: a service whose contract should be aggregated must serve it to the gateway.
The service itself is routed as usual.

A service missing **without a word** is not routed by the discovery locator — see
[A service routed without the discovery client](#a-service-routed-without-the-discovery-client).

### A contract too large to be rewritten

Rewriting a contract means holding it in memory whole. A contract past `max-document-size` is
answered with a `500`:

```
ERROR 500 Server Error for HTTP GET "/v3/api-docs/MEDICAL-DEVICE-SERVICE"
org.springframework.core.io.buffer.DataBufferLimitException: Exceeded limit on max bytes to buffer : 2097152
```

Raise `max-document-size` to the size of the largest contract served —
`curl -s http://<service>/v3/api-docs | wc -c` gives it. It costs that much memory per contract
being read at that moment.

The figure in the message names the ceiling exceeded: `2097152` is the `2MB` default of
`max-document-size`. `spring.http.codecs.max-in-memory-size` (`262144` by default) does not
govern the rewriting: raising it does nothing for a large contract, and a `262144` on this path
comes from something else reading the request.

## Aggregating statically configured contracts

With [routes-openapi](../spring-cloud-gateway-routes/spring-cloud-gateway-routes-openapi/README.md)
on the classpath, every source it is configured with appears in the dropdown beside the
discovered services — those declared inline **and** those read through `sources-locations`:

```yaml
spring.cloud.gateway.server.webflux.hub-openapi:
  enabled: true
  gateway-uri: http://localhost:8181
spring.cloud.gateway.server.webflux.routes-openapi:
  enabled: true
  sources:
    - id: petstore
      uri: https://petstore3.swagger.io
      spec-url: https://petstore3.swagger.io/api/v3/openapi.json
      mode: PER_OPERATION
```

The source appears as `petstore`, served at `/v3/api-docs/petstore`. A source carrying a
`path-prefix` is advertised with that prefix, so "Try it out" reaches the prefixed route.

### A service routed without the discovery client

The hub probes only the routes the **discovery locator** produced. A service routed any other
way — by hand, `routes-files`, `routes-configserver`, `routes-database` — is never probed and
never appears, and nothing is logged. Declare its contract as a routes-openapi source with
`mode: NO_ROUTE` and the `path-prefix` its existing routes answer under — see
[A contract without its routes](../spring-cloud-gateway-routes/spring-cloud-gateway-routes-openapi/README.md#a-contract-without-its-routes).

## Which issuer the documents advertise

A service names, in its `openIdConnect` security scheme, the issuer **it** validates its traffic
against — often an address internal to the cluster, which a browser cannot reach: no token can
be obtained to try an operation.

| `security.issuer` | What the documents say |
| --- | --- |
| `DOCUMENT` | Whatever their service wrote, untouched. The default |
| `GATEWAY` | The issuers of this gateway, read from `spring.security.oauth2.resourceserver` |

Both shapes are read:

```yaml
spring.security.oauth2.resourceserver:
  multitenant:                 # each tenant contributes an issuer, under its id
    - id: local
      issuer-uri: http://localhost:9090
    - id: partner
      issuer-uri: https://partner.example.ch/realms/care
  # or, for a single issuer:
  jwt.issuer-uri: http://localhost:9090
```

With **one** issuer, every `openIdConnect` scheme keeps its name and only its discovery URL
changes. With **several**, each scheme becomes one per tenant — `bearer-oidc` becomes
`bearer-oidc-local` and `bearer-oidc-partner` — and every requirement naming it becomes one
alternative per tenant. Schemes that are not `openIdConnect`, scopes and operations are left
alone. `GATEWAY` on a gateway with no issuer changes nothing, and says so at start-up.

## Spring Security

When Spring Security is on the classpath and the hub is enabled, the plugin contributes its own
`SecurityWebFilterChain` that **permits these paths to everyone**:

| Path | What it serves |
| --- | --- |
| `springdoc.api-docs.path` (default `/v3/api-docs`), its `.json`, `.yaml` and `/swagger-config` variants | The contract of the gateway itself and the Swagger UI configuration |
| `/v3/api-docs/*` | The aggregated contracts, published as gateway routes named after each service |
| `springdoc.swagger-ui.path` (default `/swagger-ui.html`), `/swagger-ui/**`, `/webjars/swagger-ui/**` | The Swagger UI page and its assets |

Custom SpringDoc paths are honoured. The aggregated contracts are matched **one segment deep** and
the assets are scoped to the Swagger UI webjar, so no unrelated gateway route inherits these
permissions.

The chain is ordered at `HubApiSecurityAutoConfiguration.HUB_OPENAPI_CHAIN_ORDER`
(`Ordered.HIGHEST_PRECEDENCE + 400`), ahead of the chains an application usually declares from
`@Order(1)`. To secure the paths yourself, declare your own bean named
`hubOpenapiSecurityWebFilterChain`, or set `security-chain-enabled: false`.

> As with any `SecurityWebFilterChain` bean, its presence makes Spring Boot back off from its
> default "everything authenticated" chain. An application relying on that default must declare
> its own chains.

### When the console is there

The hub also declares its paths to the [console](../spring-cloud-gateway-ui/README.md) through a
`hubOpenapiSecuredPaths` bean ([how it works](../spring-cloud-gateway-commons/README.md#declaring-the-paths-a-plugin-serves)):

| Path | Under the console |
| --- | --- |
| The Swagger UI, its assets, `/swagger-config` and the aggregated contracts | Follow the console: open while it is open, behind its login once it is not |
| `springdoc.api-docs.path` and its `.json` / `.yaml` variants | Stay open: the hub reads them over HTTP on every instance, its own included, with no credentials |

Declare your own `hubOpenapiSecuredPaths` bean and the plugin backs off.

## Auditing

With the [audit plugin](../spring-cloud-gateway-audit/spring-cloud-gateway-audit-core/README.md)
on the classpath, the hub appends its paths — the ones listed under
[Spring Security](#spring-security) — to `...audit.web-filter.exclude-paths`, so a console polling
the contracts does not flood the trail. That includes `/v3/api-docs/*`, which **are** proxied
routes. The list is additive: what you configure is kept. The per-route `Audit` filter is not
affected.

## Sample

[gateway-hub-openapi](../spring-cloud-gateway-samples/gateway/gateway-hub-openapi/README.md) —
port `8203`, with `eureka` on `8761` and `service-a` on `8080`.
