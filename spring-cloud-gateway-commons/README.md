# spring-cloud-gateway-commons

The contracts the gateway plugins share: how a plugin declares the HTTP paths it serves, how it
secures them when no console is there, how the route sources are read and how the running
instance is named. It carries no configuration property of its own: the credentials a plugin
accepts are bound under that plugin's prefix.

## Install

Every plugin that declares paths already depends on it — add it explicitly only when writing
one of your own. It brings `spring-core` and `slf4j-api`, already on the classpath of any
gateway; everything else it uses is optional.

```xml
<dependency>
    <groupId>ch.nexsol-tech.gateway</groupId>
    <artifactId>spring-cloud-gateway-commons</artifactId>
    <version>${spring-cloud-gateway-plugins.version}</version>
</dependency>
```

## Declaring the paths a plugin serves

```java
@Bean
SecuredPaths routeApiSecuredPaths() {
    return SecuredPaths.api("/api/gateway/routes", "/api/gateway/routes/{id}");
}
```

| Factory | Meaning | Example |
| --- | --- | --- |
| `SecuredPaths.governed(...)` | Follows the console: open while it is open, behind its login once it is not | The Swagger UI, a dashboard |
| `SecuredPaths.open(...)` | Reachable without a principal whatever the console does | An endpoint the sibling instances poll with no credentials |
| `SecuredPaths.write(...)` | Always asks for a principal, and keeps the CSRF protection: reached from a browser | The route management page |
| `SecuredPaths.api(...)` | Always asks for a principal, and is left out of the CSRF protection: called with a token | The route management API |

Declare exact paths, or patterns that stay inside the namespace the plugin owns. A blanket
`/**` would also cover the gateway routes an application declared under the same prefix.
A module with a declaration type of its own (the console's `UiSecuredPaths`) implements
`SecuredPathsContribution`, the interface behind the record.

**Only the [console](../spring-cloud-gateway-ui/README.md) reads these declarations** — see
[The endpoints of the other plugins](../spring-cloud-gateway-ui/README.md#the-endpoints-of-the-other-plugins).
Its chain is ordered ahead of the plugins' own. A gateway without the console has nobody
collecting them, and each plugin keeps whatever chain it declares on its own: **declaring
paths is never what closes them.**

The console also keeps every declared path out of the global audit trail, except those
declared with `api(...)`: a call that changes the gateway through its API stays audited.

## Securing the paths without the console

`PluginSecurityProperties` is the block a plugin binds under its own prefix —
`...mcp.security`, `...routes-database.security`, `...pentest.passive.security`:

```yaml
<prefix>.security:
  user:                        # a local user over HTTP Basic, held by that chain alone
    name: admin                # default
    password:                  # no password, no local user
    roles: [ADMIN]             # default
  oauth2.resourceserver.jwt:
    issuer-uri:                # the issuer of the Bearer tokens; unset, the application's decoder
    audiences: []              # what their aud must carry one of
```

A chain built over it:

```java
@Bean
@ConditionalOnBean(SecurityWebFilterChain.class)
@ConditionalOnPluginAuthentication(prefix = "spring.cloud.gateway.server.webflux.my-plugin.security")
SecurityWebFilterChain myPluginSecurityWebFilterChain(ServerHttpSecurity http, MyPluginProperties properties,
        ObjectProvider<ReactiveUserDetailsService> userDetailsService,
        ObjectProvider<ReactiveAuthenticationManager> authenticationManager, BeanFactory beanFactory) {
    http.securityMatcher(new PathPatternIndexMatcher(MY_PATHS));
    http.authorizeExchange((spec) -> spec.anyExchange().authenticated());
    boolean basic = PluginSecurityChain.basic(http, properties.getSecurity().getUser(), userDetailsService,
            authenticationManager);
    boolean bearer = PluginSecurityChain.bearer(http, properties.getSecurity().getOauth2().getResourceserver().getJwt(),
            beanFactory);
    PluginSecurityChain.requireCredentials(basic, bearer, "spring.cloud.gateway.server.webflux.my-plugin.security");
    return http.build();
}
```

* `@ConditionalOnPluginAuthentication` matches when there is something to authenticate against:
  the local user or the issuer under the prefix, else a `ReactiveUserDetailsService`, a
  `ReactiveAuthenticationManager` or a `ReactiveJwtDecoder` of the application. A blank value is
  no value.
* `@ConditionalOnBean(SecurityWebFilterChain.class)` is the other half: with no chain at all,
  Spring Security's default "everything authenticated" chain already covers the paths, and a
  chain matching the plugin alone would displace it.
* `PluginSecurityChain.basic` configures HTTP Basic over the local user, else over the user
  directory or the authentication manager of the application, and turns off CSRF, the form login
  and the logout. A clear-text password is encoded at start-up; one carrying the id of its
  encoder, such as `{bcrypt}...`, is taken as is.
* `PluginSecurityChain.bearer` configures the resource server over the issuer, else over the
  decoder the application declared. It takes the bean factory so the plugin names no JWT class:
  `spring-security-oauth2-jose` and `spring-security-oauth2-resource-server` stay optional, and a
  gateway without them accepts no Bearer token on that chain. The issuer is asked for its keys on
  the first token, never at start-up; `AudienceCheckingJwtDecoder` enforces the audiences.
* `PluginSecurityChain.requireCredentials` refuses to start a chain that accepts neither — the
  issuer without the JWT jars, or several `ReactiveJwtDecoder` beans with no `@Primary`.
  Otherwise its paths would fall through to chains that seldom cover them.

`LocalUserAuthentication` and `IssuerJwtDecoders` are the helpers underneath, for a module with a
properties block of its own such as the console. Everything here but the properties class needs
Spring Security.

`PathPatternIndexMatcher` gives the verdict of `ServerWebExchangeMatchers.pathMatchers(...)` over
the same patterns, but a request matching none costs one lookup by first path segment instead of
one test per pattern. `PathPatternIndex` is the same check without Spring Security; the audit and
passive-scan web filters use it for their `exclude-paths`.

## Reading the route sources

`RouteDefinitionSources` is how the console, the passive analyser, the MCP server and the MCP hub
list and name the route definition sources:

```java
for (RouteDefinitionLocator source : RouteDefinitionSources.sources(locators)) {
    String name = RouteDefinitionSources.name(source);            // "Properties", "File", "Database", "Custom"
    Mono<List<RouteDefinition>> read = RouteDefinitionSources.read(source, Duration.ofSeconds(5));
}
```

* `sources` leaves out the composite locator Spring Cloud Gateway builds over the others, which
  would repeat every route.
* `name` is the locator class name without its `RouteDefinitionLocator`,
  `RouteDefinitionRepository` or `RouteDefinitionSource` suffix, split into words; a lambda is
  `Custom`.
* `read` bounds the whole read of a source and propagates its error: the caller decides whether
  an unreadable source is skipped or reported.
* `readAll` reads every source concurrently, each within `SOURCE_TIMEOUT` (5 s), emitted in
  locator order with either its definitions or its failure; one failing source never fails the
  others.

`CachedRouteSources` keeps that read until the next `RefreshRoutesEvent`, shares a read in flight
between its callers, and reads again 10 s after a read that missed a source. Only an instance
declared as a bean is told of the refreshes; any other reads on every call.

## Consolidating figures across instances

`InstanceIdentity` resolves, once at start-up, the name a locally collected figure is reported
under: the configured id, then the `HOSTNAME` environment variable (the pod name on Kubernetes),
then the host name. The lookup can hit DNS, which is why it is not done per request. The
[metrics](../spring-cloud-gateway-metrics/README.md) and
[service graph](../spring-cloud-gateway-service-graph/README.md) plugins label their figures with
it.

`InstancePublisher` publishes what this instance holds under `<prefix><instance-id>`, on an
interval and with a time to live, and registers the key in the `InstanceIndex` of the prefix.
`InstancePayloadReader` reads every payload the index lists, skips an unreadable one with a
warning, and hands the rest to the caller to consolidate off the Lettuce event loop. A Redis that
fails, or does not answer within the configured timeout, gives the caller's "Redis unavailable"
result rather than an error. Both need `spring-data-redis` and Reactor; the Redis providers of
the metrics, service graph and passive-scan plugins are built on them.

`PrometheusWebClients.create(builder, url, maxResponseSize, username, password, token)` builds
the client the Prometheus and Tempo sources read through: the base URL, the codec ceiling
(clamped by `CodecLimits`), and Basic credentials, else a bearer token. `PrometheusQueries.run`
sends one instant query to `/api/v1/query` and decodes the answer into the type the caller names;
`reason` turns a failure into the short text the views show next to the coverage; `series` builds
a selector that stays valid when the matchers property is declared with no value. Both need
`spring-webflux`, which this module declares optional.
