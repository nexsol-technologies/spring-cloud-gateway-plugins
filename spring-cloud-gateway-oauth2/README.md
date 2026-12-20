# spring-cloud-gateway-oauth2

OAuth2 support for Spring Cloud Gateway: per-route access token authorization, an exchange of
Basic credentials for a Bearer token, JWT authority mapping and multi-tenant issuers.

## Install

```xml
<dependency>
    <groupId>ch.nexsol-tech.gateway</groupId>
    <artifactId>spring-cloud-gateway-oauth2</artifactId>
    <version>${spring-cloud-gateway-plugins.version}</version>
</dependency>
```

## AuthorizationToken (per-route filter)

**Authorizes** a request against the access token it carries: the issuer, the client id and the
granted accesses declared on the route are checked, and a token that does not meet them is
answered `403 Forbidden`.

```yaml
spring.cloud.gateway.server.webflux.routes:
  - id: test-authorization-token
    uri: http://localhost:8080
    predicates:
      - Path=/test
    filters:
      - name: AuthorizationToken
        args:
          issuers: [https://keycloak/realms/test]   # accepted iss values
          client-ids: [book-client]                 # accepted azp values
          grant-accesses-match: ALL                 # between the granted accesses
          grant-accesses:
            - jsonPath: "$.realm_access.roles"
              match: ANY                            # between the roles of this access
              roles: [admin, service]
            - jsonPath: "$.resource_access['book-service'].roles"
              roles: [book_read]
```

| Argument | Default | What it does |
| --- | --- | --- |
| `issuers` | — | Issuers (`iss`) the token may come from |
| `client-ids` | — | Client ids the token may have been issued to: its `azp`, else its `aud` |
| `grant-accesses` | — | Claim paths and the roles they must carry |
| `grant-accesses-match` | `ALL` | Combines the granted accesses: `ALL` requires every one, `ANY` a single one |
| `grant-accesses[].jsonPath` | — | JSON path of the claim; required |
| `grant-accesses[].roles` | — | Roles the claim must carry; required |
| `grant-accesses[].match` | `ALL` | Combines the roles of one granted access |

An unset argument is not checked. The example reads as *(`admin` or `service`) **and**
`book_read`*; the bracket notation addresses a client id holding a hyphen. A claim holding a
string is split on commas. A wildcard such as `$.resource_access.*.roles` flattens the roles of
every client into one list, so a role granted by any client satisfies the rule — name the client
when the rule is about one of them.

**It does not authenticate.** It reads only the `JwtAuthenticationToken` Spring Security already
authenticated, whose signature, expiry and issuer the resource server verified; the raw
`Authorization` header is never parsed.

> **A route declaring a rule must sit behind a resource server filter chain.** Without one no
> request carries a principal, and every request is answered `401`.

Two cases are let through untouched: a filter declared without any argument, and a route
flagged public through its `public` metadata (see
[routes-security](../spring-cloud-gateway-routes/spring-cloud-gateway-routes-security/README.md)).

## BasicAuthExchangeToAccessToken (web filter)

Intercepts a request carrying Basic credentials, exchanges them for an access token through the
Client Credentials grant, and replaces the header with the resulting Bearer token before
forwarding. Downstream services only ever see the Bearer.

All properties are under `spring.cloud.gateway.server.webflux.webfilter.basicauth-exchange-oauth2`.

```yaml
spring.cloud.gateway.server.webflux.webfilter.basicauth-exchange-oauth2:
  # One token endpoint per Basic user name.
  token-uris:
    user1: https://my-authorization-server/protocol/openid-connect/token
    user2: https://keycloak/realms/test/protocol/openid-connect/token
  # Same thing, for a user whose exchange needs more than an endpoint.
  clients:
    user3:
      token-uri: https://my-authorization-server/connect/token
      scopes:
        - read
        - write
  # Set to false to keep the plugin from contributing its own security chain.
  security-chain-enabled: true
```

| Property | Default | What it does |
| --- | --- | --- |
| `...basicauth-exchange-oauth2.enabled` | `true` | Master switch; `false` registers neither the filter nor its security chain |
| `...basicauth-exchange-oauth2.token-uris.<user>` | — | Token endpoint used for that Basic user; one entry is enough to activate the filter |
| `...basicauth-exchange-oauth2.clients.<user>.token-uri` | — | Token endpoint used for that Basic user; required in a `clients` entry, one entry is enough to activate the filter |
| `...basicauth-exchange-oauth2.clients.<user>.scopes` | `[]` | Scopes requested for that user; when empty no `scope` parameter is sent at all |
| `...basicauth-exchange-oauth2.credentials-in-query-param` | `false` | Whether Basic credentials are also read from a query parameter |
| `...basicauth-exchange-oauth2.credentials-query-param-name` | `_auth` | Name of that query parameter |
| `...basicauth-exchange-oauth2.security-chain-enabled` | `true` | Whether the plugin contributes its own `SecurityWebFilterChain` |
| `...basicauth-exchange-oauth2.token-timeout` | `10s` | How long the token endpoint is given to answer, retries included, before the request is answered `401` |

A user declared under both `token-uris` and `clients` is taken from `clients`. A `clients` entry
without its `token-uri` fails the context at start-up. An empty `scopes` list sends no `scope`
parameter rather than an empty one, which an authorization server would answer with
`invalid_scope` instead of granting the default scopes.

**Exchange failures.** A connection that cannot be made is retried twice, within about a second;
a refusal is not retried. A wrong secret, a refused grant, an unreachable server or a timeout is
answered `401`, and nothing is forwarded.

**Token cache.** A token is reused until 30 seconds before its JWT `exp`. A token with no `exp`
(an opaque token, or a JWT without the claim) is kept for the `expires_in` of the token response;
a response with no `expires_in` gives a token that is not reused.

* The cache is `basicauth-token-exchange.cache` in the application `CacheManager`, else an
  in-memory one of the filter's own. A `CacheManager` given its cache names
  (`spring.cache.cache-names`) has to list `basicauth-token-exchange.cache`, or the filter falls
  back to its own.
* A cache outside the gateway's memory (Redis…) shares the tokens between instances. It is read
  and written on a worker thread, where the request then carries on. A cache that fails is
  logged and ignored: the credentials are exchanged again.
* Only a token carrying its `exp` is reused by every instance: the `expires_in` of an opaque
  token is known only to the instance that obtained it, and another instance exchanges again,
  replacing the shared token.

**Credentials in a query parameter.** Once `credentials-in-query-param` is on, a caller that
cannot set an `Authorization` header can carry the same Base64 `client-id:client-secret` pair in
the query parameter. The header wins whenever it carries usable credentials, and the parameter
is dropped from the forwarded request. A credential in a URL ends up in access logs, proxy logs,
browser history and `Referer` headers, none of which the gateway controls.

### Its security chain

As soon as one client is configured, the plugin contributes a chain that **permits** every
request whose credentials it exchanged — the exchange is what authorizes it. Without that chain,
an application demanding a principal would find a Bearer it may not accept and no Basic
credentials left to authenticate.

* It matches on an attribute the filter sets, never on the `Authorization` header: the filter is
  a `WebFilter` at `HIGHEST_PRECEDENCE + 5`, ahead of the `WebFilterChainProxy` at `-100`, so the
  header is already a Bearer when the matchers run. A caller cannot select this chain with a
  client id alone.
* It is ordered at `BasicAuthExchangeSecurityAutoConfiguration.BASIC_AUTH_EXCHANGE_CHAIN_ORDER`
  (`Ordered.HIGHEST_PRECEDENCE + 500`): ahead of the chains an application usually declares from
  `@Order(1)`, behind the chains the other plugins contribute over their own paths. An exchanged
  request reaching the console, the route management API, the passive scan, the OpenAPI hub or
  the MCP endpoint is answered by the chain guarding them.
* To validate the resulting token yourself, declare your own bean named
  `basicAuthExchangeSecurityWebFilterChain`, or set `security-chain-enabled: false`: the exchange
  still happens, only the letting through is gone.

> As with any `SecurityWebFilterChain` bean, its presence makes Spring Boot back off from its
> default "everything authenticated" chain. An application relying on that default must declare
> its own chains.

## Resource server: authorities and tenants

The plugin declares two beans for the application's resource server:

* a `Converter<Jwt, AbstractAuthenticationToken>` mapping claims to authorities (below);
* a `ReactiveAuthenticationManagerResolver<ServerWebExchange>` accepting the tokens of the
  configured issuers — every `multitenant` entry, else `spring.security.oauth2.resourceserver.jwt.issuer-uri` —
  each validated against the issuer that signed it, with that converter.

> **Spring Security picks up neither bean on its own.** `oauth2ResourceServer(o -> o.jwt(...))`
> uses a single decoder and a `ReactiveJwtAuthenticationConverter` (a bean of that type, else a
> default granting only `SCOPE_` authorities): no tenant, no claim mapping. Hand the resolver to
> the chain:
>
> ```java
> http.oauth2ResourceServer((oauth2) -> oauth2.authenticationManagerResolver(resolver));
> ```

### Mapping claims to authorities

| Claim path | What it holds |
| --- | --- |
| `$.realm_access.roles` | Keycloak: the global roles of the realm |
| `$.resource_access.<client>.roles` | Keycloak: the client-specific roles. `<client>` is `spring.cloud.gateway.server.webflux.oauth2.resource-name`, else `spring.application.name` |
| `$.permissions` | Additional permissions |
| `$.roles` | General roles |

Each value becomes an authority **verbatim**, with no `ROLE_` prefix: `roles: ["READ"]` gives
`READ`. A claim holding a string is split on commas. The `SCOPE_` authorities Spring Security
derives from the token are kept alongside, and the principal is named after
`preferred_username`, else `name`, else `sub`.

Declare further paths to map more claims; they are added to the four above unless the defaults
are switched off:

```yaml
spring.security.oauth2.resourceserver.granted-authorities-mapping:
  default:
    enable: false            # the paths under json-path are then the only ones read
  json-path:
    - '$.my-custom-roles'
```

All properties are under `spring.security.oauth2.resourceserver.granted-authorities-mapping`.

| Property | Default | What it does |
| --- | --- | --- |
| `...granted-authorities-mapping.json-path` | — | JSON paths of further claims to map to authorities |
| `...granted-authorities-mapping.default.enable` | `true` | Whether the four default paths are read. `false` with no `json-path` leaves only the `SCOPE_` authorities |

`granted-authorities-mapping` is one object holding a `json-path` list. A list of mappings
(`granted-authorities-mapping[0].json-path`) is not read, and the four default paths apply.

### Multitenancy

Declare one OIDC issuer URI per tenant; a token is validated against the issuer its `iss` names,
and a token from an issuer not listed is rejected:

```yaml
spring.security.oauth2.resourceserver.multitenant:
  - id: keycloak
    issuer-uri: https://keycloakhost:keycloakport/realms/{realm}
  - id: okta
    issuer-uri: https://{yourOktaOrg}
```

Each issuer is asked for its metadata on its first token, not at start-up; a failed lookup is
retried on the next token. Resolving the tenant from the request itself — a header, a subdomain —
is **not implemented**.

## Sample

[gateway-oauth2](../spring-cloud-gateway-samples/gateway/gateway-oauth2/README.md) — port
`8202`, with the `auth-server` sample on `9090`.
