# spring-cloud-gateway-filters

Custom gateway and web filters. The per-route filters are registered as soon as the module is on
the classpath; `CorrelationId` is on by default, `IdentityPropagation` is opt-in.

| Filter | Kind | What it does |
| --- | --- | --- |
| [`Authorization`](#authorization) | per route | Denies a request whose principal holds none of the required authorities |
| [`ConvertHttpMethod`](#converthttpmethod) | per route | Rewrites the HTTP method of the forwarded request |
| [`Maintenance`](#maintenance) | per route | Takes the route out of service for the duration of a maintenance window |
| [`Recaptcha`](#recaptcha) | per route | Verifies a CAPTCHA score before forwarding |
| [`IdentityPropagation`](#identitypropagation) | global | Writes who is calling, and who started the chain, onto the forwarded request |
| [`CorrelationId`](#correlationid) | global | Adds `x-correlation-id` to the response, carrying the current trace id |

## Install

```xml
<dependency>
    <groupId>ch.nexsol-tech.gateway</groupId>
    <artifactId>spring-cloud-gateway-filters</artifactId>
    <version>${spring-cloud-gateway-plugins.version}</version>
</dependency>
```

## Authorization

Checks the `GrantedAuthority` entries of the authenticated principal against the authorities the
route requires. Holding **any one** of them is enough, and each is compared as it is spelled —
an account built with `roles("READ")` holds `ROLE_READ`, not `READ`.

```yaml
spring.cloud.gateway.server.webflux.routes:
  - id: test-authorization
    uri: http://localhost:8080
    predicates:
      - Path=/test
    filters:
      - Authorization=READ,WRITE        # shorthand: a comma-separated list
      # or, in the long form:
      # - name: Authorization
      #   args:
      #     authorities: [READ, WRITE]
```

| Argument | Default | What it does |
| --- | --- | --- |
| `authorities` | — | Authorities granting the route; required, at least one |

It fails closed: no principal is `401`, a principal holding none of the authorities is `403`. It
does not rely on a security chain upstream to stop anonymous traffic.

## ConvertHttpMethod

Rewrites the HTTP method of the forwarded request — a `GET` received by the gateway reaches the
backend as a `POST`.

```yaml
spring.cloud.gateway.server.webflux.routes:
  - id: test-convert-http-method
    uri: http://localhost:8080
    predicates:
      - Path=/test
      - Method=GET
    filters:
      - ConvertHttpMethod=POST
```

| Argument | Default | What it does |
| --- | --- | --- |
| `replacement` | — | The method sent to the backend; required, an HTTP method name |

## Maintenance

Takes a route out of service for a maintenance window. While the window is open the request is
not forwarded: the gateway answers with the configured status and a JSON body. Before it opens,
an optional notice announces it in response headers.

```yaml
spring.cloud.gateway.server.webflux.routes:
  - id: test-maintenance
    uri: http://localhost:8080
    predicates:
      - Path=/test
    filters:
      - name: Maintenance
        args:
          message: The shop is closed until 4am.
          notice: 3d
          start: 2126-09-01T22:00:00Z
          end: 2126-09-02T02:00:00+02:00
          status: 593
          allowed-authorities: [ROLE_ADMIN]
          allowed-claims-match: ANY
          allowed-claims:
            - json-path: $.resource_access.*.roles
              values: [maintenance-bypass]
```

| Argument | Default | What it does |
| --- | --- | --- |
| `message` | `This service is temporarily unavailable for maintenance.` | The text the body carries, and the notice announces; at most 512 characters |
| `start` | — | When the window opens, inclusive; unset means it is already open |
| `end` | — | When the window closes, exclusive; unset means it lasts until the configuration changes |
| `notice` | — | How long before `start` the maintenance is announced (`3d`, `72h`, `PT72H`); unset announces nothing |
| `status` | `593` | The status answered while the window is open, from 400 to 599 |
| `allowed-authorities` | `[]` | Authorities lifting the maintenance for their holder; holding any one is enough |
| `allowed-claims` | `[]` | Claims lifting the maintenance for their holder |
| `allowed-claims-match` | `ANY` | `ANY`: one of the claims is enough; `ALL`: every one is required |
| `allowed-claims[].json-path` | — | JSON path locating the claim in the token |
| `allowed-claims[].values` | — | Values that claim may hold |
| `allowed-claims[].match` | `ANY` | `ANY`: one of the values is enough; `ALL`: every one is required |

`- Maintenance` with no argument closes the route to everyone, right away, until the route is
changed back.

### The window

`start` and `end` are ISO-8601 date-times **carrying their offset** (`2025-09-01T22:00:00Z`,
`2025-09-02T00:00:00+02:00`) and are compared as instants. A value without an offset, a window
ending before it starts, a `notice` without a `start`, a `notice` that is not positive or a
message past 512 characters is rejected when the route is built.

### The response

```console
HTTP/1.1 593 Server Error (593)
content-type: application/json
retry-after: Mon, 02 Sep 2126 00:00:00 GMT

{
  "message": "The shop is closed until 4am.",
  "start": "2126-09-01T22:00:00Z",
  "end": "2126-09-02T02:00:00+02:00"
}
```

Both bounds are rendered as written, offset included, and `null` when unset. `Retry-After`
carries the end of the window; a window with no end carries none. `593` is not a status HTTP
defines, which is what separates a planned outage from the `503` of an overloaded or unreachable
backend; Netty has no reason phrase for it, so the body is what a front end reads.

### Announcing it in advance

Throughout the `notice` period **the route is served exactly as usual** — status, payload and
forwarded request untouched — and the response carries the window in headers. The notice stops
where the window opens.

```console
HTTP/1.1 200 OK
sunset: Sun, 01 Sep 2126 22:00:00 GMT
x-maintenance-start: 2126-09-01T22:00:00Z
x-maintenance-end: 2126-09-02T02:00:00+02:00
x-maintenance-message: The%20shop%20is%20closed%20until%204am.
```

| Header | What it carries |
| --- | --- |
| `Sunset` | The start of the window as an HTTP-date, per RFC 8594 |
| `x-maintenance-start` | The start, as written |
| `x-maintenance-end` | The end, as written; absent when the window has none |
| `x-maintenance-message` | The message, percent-encoded UTF-8 |

The message is percent-encoded because a header value is US-ASCII; only the RFC 3986 unreserved
set (`A-Za-z0-9-._~`) survives unencoded, so a newline, a colon or a quote in the message cannot
end the header and start another. The 512-character cap keeps it inside the header block a client
reads (8 KB for Netty), percent encoding costing up to twelve characters per character.

> **Insert the message as text, never as markup.** Neither the body nor the header strips
> anything, and with [routes-database](../spring-cloud-gateway-routes/spring-cloud-gateway-routes-database/README.md)
> a route, and its message, is editable from the console:
> ```js
> banner.textContent = decodeURIComponent(response.headers.get('x-maintenance-message'));
> // not banner.innerHTML
> ```

### Letting a population through

An authority or a claim lifts the maintenance for whoever holds it; satisfying either is enough.
A claim value is matched against what its JSON path resolves to — a list, a list of lists for a
path carrying a wildcard, or a scalar compared as it prints (`maintenance_bypass: true` matches
the value `true`). A claim holding a single string is matched whole **and** token by token,
splitting on commas and whitespace, so the space-separated `scope` claim works.

> **The exemption is only as good as the chain in front of it.** The claims read are those of the
> token Spring Security authenticated upstream; the filter never reads the `Authorization` header.
> Without a resource server chain no request carries a principal, and the maintenance applies to
> everyone.

### Putting the whole gateway in maintenance

```yaml
spring.cloud.gateway.server.webflux.default-filters:
  - name: Maintenance
    args:
      message: The platform is under maintenance.
      allowed-authorities: [ROLE_ADMIN]
```

On a single route, declare it **first** among the filters: anything declared before it still runs
on a request the maintenance is about to refuse.

## Recaptcha

Verifies a CAPTCHA token against Google's reCAPTCHA before forwarding — a layer of protection for
APIs exposed without authentication.

```yaml
spring.cloud.gateway.server.webflux.routes:
  - id: test-recaptcha
    uri: http://localhost:8080
    predicates:
      - Path=/test
    filters:
      - name: Recaptcha
        args:
          verify-url: https://www.google.com/recaptcha/api/siteverify
          secret-key: ${RECAPTCHA_SECRET}
          version: V3
          action: submit_order
          hostnames: [shop.example.org]
          score: 50
          recaptcha-http-header: recaptcha
```

| Argument | Default | What it does |
| --- | --- | --- |
| `verify-url` | — | The reCAPTCHA verification endpoint; required |
| `secret-key` | — | The secret key issued by Google; required |
| `version` | `V3` | `V2` or `V3` |
| `recaptcha-http-header` | `recaptcha` | Header carrying the token |
| `score` | `50` | Minimal score to accept, 0 to 100, compared with the provider's 0.0–1.0; v3 only |
| `action` | — | The v3 action the token must have been solved for |
| `hostnames` | — | Host names the challenge may have been solved on |

> **Set `action` and `hostnames`.** Google verifies the token, not its origin. Without `action`, a
> v3 token solved on a harmless action of the site is replayable against this route; without
> `hostnames`, a token solved on any other site registered under the same secret is accepted.
> Unset, each check is not made. Both need the `args` form: the shorthand is positional and does
> not reach them.

**Everything that is not a pass is a `403`**: no token, a token the provider rejected, a score
below the threshold, an unreachable or failing endpoint (10 s timeout), an unreadable answer. The
reason is logged, never handed to the caller.

Calls go through a `recaptchaWebClient` bean of the plugin's own, built from the application
`WebClient.Builder` when there is one, never through the application's `WebClient` (which may
carry a base URL, credentials or `@LoadBalanced`). For a proxy, mTLS or a custom timeout, declare
the bean yourself:

```java
@Bean
WebClient recaptchaWebClient(WebClient.Builder builder) {
    return builder.filter(myProxyFilter()).build();
}
```

## IdentityPropagation

Writes the identity behind a request onto the request the gateway forwards: who is calling now
(`current`), and who started the chain (`origin`). When a service calls another through the
gateway with a token of its own, the `origin` headers still name the first caller.

All properties are under `spring.cloud.gateway.server.webflux.identity-propagation`.

```yaml
spring.cloud.gateway.server.webflux.identity-propagation:
  enabled: true                           # off by default: it rewrites headers on every routed request
  internal-clients: [service-a, service-b] # clients whose origin headers are believed
```

| Property | Default | What it does |
| --- | --- | --- |
| `...identity-propagation.enabled` | `false` | Registers the filter |
| `...identity-propagation.internal-clients` | `[]` | Client ids whose incoming origin headers are believed; exact, case-sensitive match |
| `...identity-propagation.current.issuer` / `.client` / `.user` | `x-issuerid` / `x-clientid` / `x-userid` | Headers naming the caller of this hop |
| `...identity-propagation.origin.issuer` / `.client` / `.user` | `x-origin-issuerid` / `x-origin-clientid` / `x-origin-userid` | Headers naming the identity the chain started from |

The values come from the JWT Spring Security authenticated: the issuer from `iss`, the client from
`azp` then `client_id`, the user from `preferred_username` then `sub` — the precedence the audit
plugin uses.

> **The origin is only believed from a declared internal client.** Anyone can send these headers.
> Every header the filter owns is removed from the incoming request and written again from the
> validated token, except the origin headers of a caller listed in `internal-clients`.

An internal client carrying no origin becomes the origin itself. A request with no token gets
the headers removed and nothing written back.

### Reaching the logs and traces of the services downstream

A service that declares the headers as baggage gets them in its trace context and log MDC. **This
belongs in the configuration of the services, not of the gateway:**

```yaml
# in service-a, service-b, … — NOT in the gateway
management.tracing.baggage:
  remote-fields: [x-origin-issuerid, x-origin-clientid, x-origin-userid]
  correlation.fields: [x-origin-clientid, x-origin-userid]
```

> **Declaring these fields as `remote-fields` on the gateway undoes the filter.** A remote baggage
> field is extracted from the incoming request and injected into the outgoing one *after* every
> gateway filter has run, so the forged header would overwrite the rewritten one on the way out.

Brave sends one header per field, which is what the gateway writes; the OpenTelemetry bridge uses
the single W3C `baggage` header instead, so a service behind an OTel chain has to read the headers
itself. Avoid `tag-fields` for the user: it tags every span with an unbounded value, fatal for
anything deriving metrics from span tags.

## CorrelationId

Adds an `x-correlation-id` header to every response the gateway answers, carrying the `traceId`
of the current Micrometer Tracing observation. No trace id, no header.

| Property | Default | What it does |
| --- | --- | --- |
| `spring.cloud.gateway.server.webflux.webfilter.correlation-id.enabled` | `true` | Registers the web filter |

### Wiring a real tracer

The filter needs `spring-boot-starter-actuator` and a
[tracer implementation](https://docs.spring.io/spring-boot/reference/actuator/tracing.html).
**Since Spring Boot 4 the bridge alone is not enough**: its auto-configuration lives in a module
of its own, which has to be declared too.

```xml
<!-- Brave -->
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-micrometer-tracing-brave</artifactId>
</dependency>
<dependency>
    <groupId>io.micrometer</groupId>
    <artifactId>micrometer-tracing-bridge-brave</artifactId>
</dependency>

<!-- OpenTelemetry -->
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-micrometer-tracing-opentelemetry</artifactId>
</dependency>
<dependency>
    <groupId>io.micrometer</groupId>
    <artifactId>micrometer-tracing-bridge-otel</artifactId>
</dependency>
```

Both pairs are version-managed by the Spring Boot BOM. `spring-boot-starter-opentelemetry`
bundles the OpenTelemetry pair and adds the OTLP exporter, which then tries to reach a collector
on `localhost:4318`: set `management.tracing.export.enabled: false` until one is running.

**The bridge without its auto-configuration module fails silently.** `NoopTracerAutoConfiguration`
supplies `Tracer.NOOP`, every trace id is the empty string, and the filter adds no header — no
warning, no error. The same empty trace id shows up in the log MDC and in the `trace.*` attributes
of the [audit plugin](../spring-cloud-gateway-audit/spring-cloud-gateway-audit-core/README.md).

## Sample

[gateway-filters](../spring-cloud-gateway-samples/gateway/gateway-filters/README.md) — port
`8201`.
