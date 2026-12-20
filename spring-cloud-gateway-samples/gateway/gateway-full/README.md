# gateway-full

**A combination** — port `8181`: every plugin at once, the integrated demo. To learn one
plugin, start from its own sample: this configuration is deliberately dense.

## Run it

```console
mvn spring-boot:run
```

Started bare it serves the routes and views that need no backend; the profiles and scenarios
below name what they add. The console asks for `superadmin` / `superadmin` (set
`ADMIN_PASSWORD` to change it).

## What to look at

| Plugin | Where to look |
| --- | --- |
| [filters](../../../spring-cloud-gateway-filters/README.md) | The `test-authorization*` routes, [below](#filters-and-oauth2) |
| [oauth2](../../../spring-cloud-gateway-oauth2/README.md) | The `AuthorizationToken` routes, the multi-tenant resource server |
| [routes-files](../../../spring-cloud-gateway-routes/spring-cloud-gateway-routes-files/README.md) | [`gateway-routes/extra-routes.yaml`](src/main/resources/gateway-routes/extra-routes.yaml) |
| [routes-openapi](../../../spring-cloud-gateway-routes/spring-cloud-gateway-routes-openapi/README.md) | The petstore source, one route per operation |
| [openapi-validation](../../../spring-cloud-gateway-openapi-validation/README.md) | The petstore routes: `validate: true` attaches the filter, requests enforced, responses reported |
| [routes-configserver](../../../spring-cloud-gateway-routes/spring-cloud-gateway-routes-configserver/README.md) | The `configserver` profile, [below](#config-server-routes) |
| [routes-database](../../../spring-cloud-gateway-routes/spring-cloud-gateway-routes-database/README.md) | http://localhost:8181/ui/routes/db |
| [routes-security](../../../spring-cloud-gateway-routes/spring-cloud-gateway-routes-security/README.md) | On the classpath only: this gateway permits everything, so nothing needs exempting — see [gateway-secured](../gateway-secured/README.md) |
| [hub-openapi](../../../spring-cloud-gateway-hub-openapi/README.md) | http://localhost:8181/swagger-ui.html and http://localhost:8181/ui/openapi, under `eureka` |
| [metrics](../../../spring-cloud-gateway-metrics/README.md) | http://localhost:8181/ui/metrics and http://localhost:8181/ui/metrics/instances |
| [service-graph](../../../spring-cloud-gateway-service-graph/README.md) | http://localhost:8181/ui/service-graph, fed by the flows [below](#who-calls-what) |
| [audit](../../../spring-cloud-gateway-audit/README.md) | http://localhost:8181/ui/audit, with the global web filter on |
| [pentest-passive](../../../spring-cloud-gateway-pentest/spring-cloud-gateway-pentest-passive/README.md) | http://localhost:8181/ui/passive-scan and http://localhost:8181/ui/passive-scan/routes, body capture on |
| [mcp-server](../../../spring-cloud-gateway-mcp/spring-cloud-gateway-mcp-server/README.md) | `POST http://localhost:8181/mcp`, [below](#mcp) |
| [mcp-hub](../../../spring-cloud-gateway-mcp/spring-cloud-gateway-mcp-hub/README.md) | The same `/mcp`, under `eureka`: every operation of every registered service as a tool |
| [ui](../../../spring-cloud-gateway-ui/README.md) | http://localhost:8181/ui — every view lights up, since every plugin is present |

## Profiles

| Profile | Needs | What it adds |
| --- | --- | --- |
| _(none)_ | — | Everything that needs no backend; H2 for the database routes |
| `eureka` | The `eureka` sample | The discovery route locator, the OpenAPI hub and the MCP hub |
| `configserver` | The `config-server` sample | Two more routes, read from the files it serves |
| `pgsql` | PostgreSQL on `:15432`, database `scg`, user and password `spring_cloud_gateway` | The database routes on PostgreSQL instead of H2 |
| `metrics-redis` | `docker compose up -d redis` | Metrics consolidated through Redis |
| `metrics-prometheus` | `docker compose up -d prometheus` | Metrics consolidated through Prometheus, on `:9091` |
| `metrics-discovery` | The `eureka` sample | Metrics consolidated by polling every registered instance |
| `graph-redis` | `docker compose up -d redis` | The service graph consolidated through Redis |
| `pentest-redis` | `docker compose up -d redis` | The passive-scan findings consolidated through Redis |
| `sessions-redis` | `docker compose up -d redis` | The console's sessions in Redis, so two instances share them |
| `instance2` | — | A second instance on `8191`, `instance-id` `gateway-full-2` |
| `plugins-off` | — | Same jar, every plugin switched off, [below](#turning-the-plugins-off) |

No compose file of this repository creates the database `pgsql` expects. The one of
[gateway-routes-all](../gateway-routes-all/docker-compose.yml) creates `gateway_routes`, owned
by `gateway` / `gateway`, on the same port; to use it, override the connection:

```console
mvn spring-boot:run -Dspring-boot.run.profiles=pgsql \
  -Dspring-boot.run.arguments="--spring.r2dbc.url=r2dbc:postgresql://localhost:15432/gateway_routes --spring.r2dbc.username=gateway --spring.r2dbc.password=gateway"
```

## Scenarios

### Filters and OAuth2

| Url | What it shows |
| --- | --- |
| http://localhost:8181/test-authorization/sample | Basic authentication validated, then the `ROLE_READ` authority checked |
| http://localhost:8181/test-authorization-token/sample | A JWT passing the `AuthorizationToken` rules |
| http://localhost:8181/test-authorization-token-ko/sample | The same JWT rejected |

The token routes need the [`auth-server`](../../auth-server) sample on `:9090`, and the backend
is [`service-a`](../../service-a) on `:8080`.

### The console

[application.yml](src/main/resources/application.yml) sets `...ui.security.mode` to
`authenticated` and names a local user; the plugin contributes the chain and its login page.
The database routes view and the route API change the gateway, so the console's chain asks for
a principal on them too — see
[the endpoints of the other plugins](../../../spring-cloud-gateway-ui/README.md#the-endpoints-of-the-other-plugins).

This sample holds the **two resource servers** of a gateway side by side, which are easy to
confuse:

| | Property | Here |
| --- | --- | --- |
| The traffic being routed | `spring.security.oauth2.resourceserver` | The multi-tenant issuers, further down `application.yml` |
| The endpoints of the console | `...ui.security.oauth2.resourceserver` | Its own issuer |

Both name the `auth-server` here; either can be pointed at another provider without touching the
other.

```console
$ TOKEN=$(curl -s -u messaging-client:secret \
    -d grant_type=client_credentials \
    http://localhost:9090/oauth2/token | jq -r .access_token)

$ curl -s -o /dev/null -w '%{http_code}\n' -H "Authorization: Bearer $TOKEN" \
    http://localhost:8181/ui/routes/list
200
```

Without the token that call answers `302` to the login page; with a token the console cannot
decode, `401` and `WWW-Authenticate: Bearer`. The keys are fetched on the first token, so the
gateway starts whether or not `auth-server` is up.

[gateway-ui-secured](../gateway-ui-secured/README.md) shows the same login page with Keycloak
and roles behind it.

### MCP

`/mcp` is given an issuer of its own (`...mcp.security.oauth2.resourceserver.jwt.issuer-uri`,
`MCP_ISSUER_URI`), so its chain answers ahead of the console's: a client without a token is
pointed at `/.well-known/oauth-protected-resource/mcp` and obtains one from `auth-server`, and
the console's `superadmin` is answered `401` on `/mcp` — see
[With the console](../../../spring-cloud-gateway-mcp/spring-cloud-gateway-mcp-server/README.md#with-the-console).
[gateway-mcp](../gateway-mcp/README.md) shows a client connecting with HTTP Basic.

### OpenAPI hub

> Run the gateway, `service-a` and `service-c` with the `eureka` profile, and the `eureka`
> sample.

http://localhost:8181/swagger-ui.html and http://localhost:8181/ui/openapi serve the contracts
of the discovered services, `SERVICE-A` and `SERVICE-C` among them, next to the statically
configured petstore source.

The profile sets `hub-openapi.security.issuer: gateway`
([what it does](../../../spring-cloud-gateway-hub-openapi/README.md#which-issuer-the-documents-advertise)).
[`service-c`](../../service-c) is the contract to read it on: it declares one `openIdConnect`
scheme, `bearer-oidc`.

```console
$ curl -s localhost:8181/v3/api-docs/SERVICE-C     # sign in first, the console is authenticated
security:
- bearer-oidc-local:  ["openid", "profile", "email"]
- bearer-oidc-local2: ["openid", "profile", "email"]
- bearer-oidc-jwt:    ["openid", "profile", "email"]
```

Three alternatives and not two: this `application.yml` declares `resourceserver.multitenant`
**and** `resourceserver.jwt.issuer-uri`, and every issuer found is advertised — the tenants
under their ids, the single issuer under `jwt`.

The console offers only the scopes the issuer advertises in `scopes_supported`; the
`auth-server` sample advertises `openid` alone, where Keycloak would show the three. The
browser reads that document and exchanges the token across origins, which the `auth-server`
sample allows for any `localhost` port ([supporting modules](../../README.md#the-supporting-modules));
an issuer of your own has to do the same.

<p align="center">
  <img src="../../doc/spring-cloud-gateway-openapi.png" alt="spring-cloud-gateway-openapi" width="50%"/>
</p>

### Config Server routes

> Start the [`config-server`](../../config-server) sample, then this gateway with
> `-Dspring-boot.run.profiles=configserver`.

| Url | Route |
| --- | --- |
| http://localhost:8181/cs-orders/get | `configserver_orders_route` → httpbin.org |
| http://localhost:8181/cs-billing/get | `configserver_billing_route` → httpbin.org |

Change a file under `config-server/.../config-repo/` and call
`POST http://localhost:8181/actuator/refresh`, or wait for `update-interval`.

### Auditing and metrics

Auditing runs with **no provider**: the events are logged and republished as Spring application
events. [gateway-audit](../gateway-audit/README.md) exercises the Redis, Kafka and R2DBC
providers.

Metrics also run with no provider: the views report this instance only, and say so under the
chart. The `metrics-*` profiles above add a consolidating source;
[gateway-metrics](../gateway-metrics/README.md) compares them.

Both [instrumentation switches](../../../spring-cloud-gateway-metrics/README.md#instrumentation)
are on, so http://localhost:8181/ui/metrics/instances shows the pools and event loops. The pool
rows appear once a downstream has been called: send some traffic through first.

### Running two instances

Add `instance2` **last**, so it keeps its port and identity whatever the other profile sets:

```console
mvn spring-boot:run -Dspring-boot.run.profiles=metrics-redis,instance2
```

The coverage then reads `2 instances, via Redis`. Redis and discovery need nothing more;
Prometheus does — uncomment the `8191` target in [`prometheus.yml`](prometheus.yml) and restart
the container, or the second instance is never scraped.

The two share the Redis keys and the Eureka registration, nothing else: each has its own
in-memory H2, and so its own database routes. Console sessions are shared only under
`sessions-redis`; without it, signing in on `8181` and opening `8191` reads as being signed out
at random — see
[Running more than one instance](../../../spring-cloud-gateway-ui/README.md#running-more-than-one-instance).

```console
mvn spring-boot:run -Dspring-boot.run.profiles=sessions-redis
mvn spring-boot:run -Dspring-boot.run.profiles=sessions-redis,instance2
```

## Who calls what

The `service-a` and `service-b` routes feed the
[service graph](../../../spring-cloud-gateway-service-graph/README.md). Start `service-b`, then
`service-a`, then this gateway — all three without a profile, or all three with `eureka`: a
gateway on `eureka` routes to `lb://service-b`, and a backend that did not register leaves the
load balancer with no instance and the gateway answering `503`.

```console
curl -H 'X-Caller: frontend' localhost:8181/service-a/call-through-gateway
curl -H 'X-Caller: frontend' localhost:8181/service-a/call-direct
curl -s localhost:8181/actuator/metrics/gateway.service.graph.calls | jq
```

The first call draws two edges — `frontend -> service-a` and `service-a -> service-b` — because
both hops transit this gateway. The second draws one: its second hop goes straight to port
8081, and no counter here can know of it; only a source reading a tracing backend can.

* **The far end is named after what the route targets** — `localhost:8080` in the default
  profile, `service-a` under `eureka`.
* **The caller comes from the `X-Caller` header**, because these samples carry no token
  ([naming the caller](../../../spring-cloud-gateway-service-graph/README.md#naming-the-caller)).
  A header is chosen by whoever calls; it is trusted here only because everything runs on one
  machine.
* **The documentation routes are absent**: `excluded-routes` leaves out `openapi-docs-.*`.

The graph runs with **no provider**, under `this instance only`; `graph-redis` consolidates it.
There is no discovery provider for the graph — see
[choosing a source](../../../spring-cloud-gateway-service-graph/README.md#choosing-a-source).

```console
docker compose up -d redis
mvn spring-boot:run -Dspring-boot.run.profiles=graph-redis
mvn spring-boot:run -Dspring-boot.run.profiles=graph-redis,instance2
```

## Turning the plugins off

The `plugins-off` profile runs the same jar and classpath as a gateway that routes traffic and
does nothing else — to weigh what a plugin costs, or check that none is load-bearing. It sets,
under `spring.cloud.gateway.server.webflux`:

| Plugin | Property |
| --- | --- |
| `filters` | `webfilter.correlation-id.enabled` |
| `oauth2` | `webfilter.basicauth-exchange-oauth2.enabled` |
| `routes-files` | `routes-files.enabled` |
| `routes-openapi` | `routes-openapi.enabled` |
| `routes-configserver` | `routes-configserver.enabled` |
| `routes-database` | `routes-database.enabled` |
| `routes-security` | `routes-security.public-routes.enabled` |
| `hub-openapi` | `hub-openapi.enabled` |
| `audit` | `audit.enabled`, `audit.web-filter.enabled` |
| `metrics` | `metrics.enabled`, `metrics.instance.enabled` |
| `service-graph` | `service-graph.enabled` |
| `pentest-passive` | `pentest.passive.enabled` |
| `mcp-server` | `mcp.enabled` |
| `mcp-hub` | `mcp.hub.enabled` |

Two cases differ:

* **`openapi-validation`** has no `enabled` flag: it is attached route by route. The profile sets
  `openapi-validation.request.mode` and `response.mode` to `"OFF"` — quoted, or YAML reads `OFF`
  as the boolean `false`.
* **`ui`** has no switch: it is wired on the strength of being on the classpath. The profile
  lists it under `spring.autoconfigure.exclude`, so `/ui` answers `404`.

The filter factories the plugins contribute (`Authorization`, `AuthorizationToken`,
`OpenapiValidation`, …) stay registered: a filter factory is only applied by a route naming it.

## Tracing

This sample traces with Brave, which since Spring Boot 4 takes two dependencies — without the
second, the trace id comes out empty everywhere. See
[wiring a real tracer](../../../spring-cloud-gateway-filters/README.md#wiring-a-real-tracer).
