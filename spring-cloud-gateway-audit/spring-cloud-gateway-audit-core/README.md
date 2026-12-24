# spring-cloud-gateway-audit-core

The attribute collector, the per-route and global filters, the publishing SPI and a default
publisher. Add a [provider module](../README.md#modules) to push events to a backend.

## Install

```xml
<dependency>
    <groupId>ch.nexsol-tech.gateway</groupId>
    <artifactId>spring-cloud-gateway-audit-core</artifactId>
    <version>${spring-cloud-gateway-plugins.version}</version>
</dependency>
```

## Configuration

All properties are under `spring.cloud.gateway.server.webflux.audit`.

```yaml
spring.cloud.gateway.server.webflux.audit:
  provider: kafka           # kafka | redis | r2dbc; unset = the default publisher
  metadata:                 # stamped on every event under metadata.*
    environment: prod
    datacenter: geneva
  masked-parameters:        # query parameters whose value becomes ***
    - access_token
    - signature
  groups:                   # each attribute group, all on by default
    jwt: true
    request: true
    response: true
    trace: true
    route: true
    validation: true
  web-filter:
    enabled: false          # global auditing, opt-in
    exclude-paths:
      - /actuator/**
```

| Property | Default | What it does |
| --- | --- | --- |
| `...audit.enabled` | `true` | Master switch; `false` registers no audit filter |
| `...audit.provider` | — | `kafka` \| `redis` \| `r2dbc`; read by the provider modules |
| `...audit.metadata.<key>` | — | Added to every event as `metadata.<key>` |
| `...audit.masked-parameters` | see [below](#secrets-in-the-query-string) | Query parameters whose value is replaced by `***` |
| `...audit.groups.<group>` | `true` | Toggle one attribute group: `jwt`, `request`, `response`, `trace`, `route`, `validation` |
| `...audit.web-filter.enabled` | `false` | Register the global auditing web filter |
| `...audit.web-filter.exclude-paths` | `[]` | Path patterns the global filter never audits; a match produces no event at all |

### Secrets in the query string

`request.parameters` is the query string as it came in, so a token or a password passed there
would land in the backend and outlive the request. `masked-parameters` defaults to
`access_token`, `id_token`, `refresh_token`, `token`, `code`, `client_secret`, `password`,
`secret`, `api_key`, `apikey`. Names are matched ignoring case, a percent-encoded name
(`access%5Ftoken`) decoded first; only the values are replaced — names, order and encoding stay
as received. An empty list audits the query string unchanged.

## Where auditing runs

**Per route** — add the `Audit` gateway filter to the routes that need it:

```yaml
spring.cloud.gateway.server.webflux.routes:
  - id: book
    uri: https://backend
    predicates:
      - Path=/book/**
    filters:
      - Audit
```

**Globally** — `web-filter.enabled: true` audits every exchange, including the ones the
gateway answers itself, except the paths in `web-filter.exclude-paths`. The
[console](../../spring-cloud-gateway-ui/README.md#audit) and the
[OpenAPI hub](../../spring-cloud-gateway-hub-openapi/README.md#auditing) append their own paths
to that list; neither affects the `Audit` filter.

With both on, an exchange is audited once. A route carrying the `Audit` filter publishes the
event — the request as the route transmits it, behind the filters declared ahead of `Audit` —
and the web filter publishes nothing for that exchange. The web filter audits everything else:
the routes without the filter, and an exchange that ended before reaching it.

Publishing happens once the exchange is over, whatever its outcome: a failed exchange — an
upstream that refused the connection or timed out — is audited too, and the failure is
propagated afterwards. Its `response.status` is the status the client is answered with: the one
the failure carries (`FORBIDDEN` for a refused request, `NOT_FOUND` when no route matched,
`GATEWAY_TIMEOUT` for an upstream that timed out), `INTERNAL_SERVER_ERROR` when it carries none.

## Audited attributes

| Group | Attributes |
| --- | --- |
| `jwt` | `jwt.client.id`, `jwt.impersonator.user.id`, `jwt.impersonator.user.name`, `jwt.issuer.id`, `jwt.user.id` |
| `request` | `request.header.accept`, `request.header.content-length`, `request.header.content-type`, `request.ip`, `request.method`, `request.parameters`, `request.path` |
| `response` | `response.header.content-length`, `response.header.content-type`, `response.status` |
| `trace` | `trace.id`, `span.id` |
| `route` | `route.id`, `route.metadata.<key>` for every metadata declared on the matched route |
| `validation` | `openapi.validation.operation`, `openapi.validation.request.valid`, `openapi.validation.request.errors`, `openapi.validation.response.valid`, `openapi.validation.response.errors` |

Absent values are rendered as `_none_`, an absent content type as `unknown`, an absent
content length as `-1`. `response.status` is the status name (`OK`, `NOT_FOUND`), or the number
for a code Spring does not name.

* `jwt.user.id` is the JWT `preferred_username` falling back to `sub`, else the Basic-auth user
  name, else the principal's name. `jwt.client.id` reads `azp` falling back to `client_id`. The
  impersonator attributes read the RFC 8693 `act` claim.
* `request.ip` is the first `X-Forwarded-For` entry when the header is present, else the
  remote address.
* `trace` is read from the current Micrometer Tracing observation. Since Spring Boot 4 that
  takes the bridge **and** its auto-configuration module; declaring only the bridge yields
  `_none_` without any error. See
  [wiring a real tracer](../../spring-cloud-gateway-filters/README.md#wiring-a-real-tracer).
* `route` reads the route that actually matched. An exchange no route handled is audited as
  `route.id=_none_`, with no metadata attribute. `metadata.*` and `route.metadata.*` are
  distinct namespaces: they may share a key name without overwriting each other.
* `validation` carries the outcome published by
  [spring-cloud-gateway-openapi-validation](../../spring-cloud-gateway-openapi-validation/README.md#auditing-the-violations),
  only for an exchange a contract was applied to. Each value is cut at 2 000 characters,
  followed by how many were left out: one request breaking the contract everywhere can make
  megabytes of error text.

## SPI

| Type | What it is |
| --- | --- |
| `AuditEventPublisher` | Functional interface, `void publish(AuditEvent event)` |
| `AuditEvent` | `record(Instant timestamp, Map<String, String> attributes)` |
| `AuditEventSerializer` | Renders the attributes to a JSON string; reused by the providers |
| `AuditApplicationEvent` | Spring event wrapping an `AuditEvent`, published by the default publisher |
| `AuditBacklog` | Bounds the events pending for a backend; what the providers publish through |

Without a provider module, the default publisher logs each event at `DEBUG` and republishes
it as an `AuditApplicationEvent`. Forward it with a listener, or replace the publisher
entirely — the default and any provider then back off:

```java
@Bean
AuditEventPublisher customAuditEventPublisher() {
    return event -> { /* ... */ };
}
```

**An `AuditEventPublisher` must not block the event loop**, nor hold events without limit.
`AuditBacklog` sends without waiting, drops and counts what exceeds its limit (`0` or less for
none), gives a send's place back after the timeout, and logs one `WARN` at most every 30
seconds with the totals dropped and failed:

```java
private final AuditBacklog backlog = new AuditBacklog("my backend", 10_000);

@Override
public void publish(AuditEvent event) {
    this.backlog.submit(() -> this.client.send(event), Duration.ofSeconds(30));   // a Mono
}
```

## Sample

[gateway-audit](../../spring-cloud-gateway-samples/gateway/gateway-audit/README.md) — port
`8205`.
