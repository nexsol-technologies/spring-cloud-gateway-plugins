# spring-cloud-gateway-routes-database

Stores route definitions in a relational database (R2DBC) and aggregates them into the route
locator. Routes are managed through a REST API, and through the view the
[console](../../spring-cloud-gateway-ui/README.md) renders over them. Unlike the other sources,
this one is not cached: it reads on demand, so it always reflects the latest state.

## Install

```xml
<dependency>
    <groupId>ch.nexsol-tech.gateway</groupId>
    <artifactId>spring-cloud-gateway-routes-database</artifactId>
    <version>${spring-cloud-gateway-plugins.version}</version>
</dependency>
```

## Configuration

All properties are under `spring.cloud.gateway.server.webflux.routes-database`.

```yaml
spring.cloud.gateway.server.webflux.routes-database:
  # Unwires the plugin entirely: no locator, no services, no endpoints.
  enabled: true
  # What is published over HTTP — never where the routes come from.
  access: read-only
  # Set to false to keep the plugin from contributing its own security chain.
  security-chain-enabled: true
  # What that chain authenticates against on a gateway without a console, see
  # "Who may change the routes". Unset, whatever the application declared.
  security:
    user:
      name: admin
      password:
    oauth2.resourceserver.jwt:
      issuer-uri:
      audiences: []
```

| Property | Default | What it does |
| --- | --- | --- |
| `...routes-database.enabled` | `true` | Is the plugin there at all; `false` stops the database feeding the gateway |
| `...routes-database.access` | `unrestricted` | What is published: `unrestricted`, `read-only`, `none` |
| `...routes-database.security-chain-enabled` | `true` | Whether the plugin contributes its own `SecurityWebFilterChain` |
| `...routes-database.load-timeout` | `30s` | How long the database is given to hand over the routes on a refresh; past it the gateway keeps the route table it has |
| `...routes-database.security.user.name` | `admin` | Name of the local user of that chain |
| `...routes-database.security.user.password` | — | Password of the local user; unset, no local user is declared and Basic is checked against the user directory of the application |
| `...routes-database.security.user.roles` | `[ADMIN]` | Roles the local user holds |
| `...routes-database.security.oauth2.resourceserver.jwt.issuer-uri` | — | Issuer whose Bearer tokens the API accepts; unset, the decoder the application declared |
| `...routes-database.security.oauth2.resourceserver.jwt.audiences` | `[]` | Audiences a token of that issuer must carry one of; empty accepts any token of the issuer |

Whatever `access` is set to, **the database keeps feeding the gateway its routes**:

| `access` | Effect |
| --- | --- |
| `unrestricted` | Everything: read and write |
| `read-only` | Routes can be listed and read; anything that would change one answers `405 Method Not Allowed`, and the view drops the buttons leading there |
| `none` | No endpoint at all: the controllers are not registered and the view does not appear |

`read-only` publishes the routes without authenticating anybody, every change refused — the
setting for a gateway that has no authentication to offer.

## REST API

A reactive API under `/api/gateway/routes`: CRUD on route definitions at runtime, each route
carrying its predicates and its filters in the same form the gateway configuration uses.

```json
{
  "routeId": "orders",
  "uri": "lb://orders",
  "predicates": [ { "name": "Path", "args": { "patterns": "/orders/**" } } ],
  "filters": [ { "name": "StripPrefix", "args": { "parts": "1" } } ]
}
```

`uri` takes any scheme a route can target — `http`, `https`, `lb`, `ws`, `wss`, `forward`.
`order`, `filters` and `publicRoute` may be left out. A predicate or a filter takes the
arguments of its shortcut form and any other property its configuration declares.

## Management view

Add [`spring-cloud-gateway-ui`](../../spring-cloud-gateway-ui/README.md#database-routes-view)
and a **Database routes** view appears at `/ui/routes/db`; without it, this plugin exposes its
REST API alone.

## Who may change the routes

When Spring Security is active, the plugin contributes its own `SecurityWebFilterChain` asking
for an authenticated principal on its API, built over the shared plugin security block — see
[Securing the paths without the console](../../spring-cloud-gateway-commons/README.md#securing-the-paths-without-the-console).
Two credentials pass:

| Credential | Validated against |
| --- | --- |
| HTTP Basic | the local user of the API, `...routes-database.security.user`, held by this chain alone; without a password, the user directory of the application: `spring.security.user`, or the `ReactiveUserDetailsService` it declares |
| Bearer token | `...routes-database.security.oauth2.resourceserver.jwt.issuer-uri`, with `...audiences` when the token must have been issued for this gateway; unset, the `ReactiveJwtDecoder` the application declared, if any |

```yaml
spring.cloud.gateway.server.webflux.routes-database.security:
  user:
    name: operator
    password: "{bcrypt}$2a$10$..."    # a clear-text value is encoded at start-up
  oauth2.resourceserver.jwt:
    issuer-uri: https://your-idp.example.com/realms/master
    audiences: [https://gateway.example.com/api/gateway/routes]
```

Bearer needs `spring-security-oauth2-jose` and `spring-security-oauth2-resource-server` on the
classpath, which this plugin does not bring: without them the chain answers Basic alone.

The chain **backs off**, leaving these paths to the chains of the application:

* **when no other `SecurityWebFilterChain` exists** — Spring Security's own "everything
  authenticated" chain then covers them, and a chain matching route management alone would
  displace it;
* **when there is nothing to authenticate against** — no local user or issuer above, and no
  user directory, authentication manager or issuer in the application. A blank value is no
  value. Such a gateway closes these endpoints with `access` instead.

The chain is ordered at `GatewayDatabaseSecurityAutoConfiguration.ROUTE_MANAGEMENT_CHAIN_ORDER`
(`Ordered.HIGHEST_PRECEDENCE + 350`), behind the one the console contributes. Declare a bean
named `routeManagementSecurityWebFilterChain` to replace it, or set
`security-chain-enabled: false` to drop it.

**With the console.** The module declares its API as `SecuredPaths.api(...)`
([`spring-cloud-gateway-commons`](../../spring-cloud-gateway-commons/README.md#declaring-the-paths-a-plugin-serves)),
so the console, whose chain is ordered ahead, asks for a principal on it whether or not the
console itself is open, under `...ui.security.write-mode` — see
[the console's README](../../spring-cloud-gateway-ui/README.md#the-endpoints-that-change-the-gateway).

## Sample

[gateway-routes-all](../../spring-cloud-gateway-samples/gateway/gateway-routes-all/README.md)
— port `8210`, with PostgreSQL on `15432`.
