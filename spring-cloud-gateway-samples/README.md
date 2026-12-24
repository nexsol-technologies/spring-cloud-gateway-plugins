# spring-cloud-gateway-samples

Runnable applications exercising the plugins. Each gateway sample runs **one plugin**; four
combinations show what the plugins do together, and two more build them ahead of time.

## Build first

```console
mvn -DskipTests install     # from the repository root
```

The samples resolve the plugins from the reactor, so they build from the root, not on their
own. Then run one with `mvn spring-boot:run` from its directory. No two samples share a port.

## The gateways

### One plugin each

| Sample | Port | Plugin | Also needs |
| --- | --- | --- | --- |
| [gateway-filters](gateway/gateway-filters/README.md) | 8201 | [filters](../spring-cloud-gateway-filters/README.md) — `Authorization`, `ConvertHttpMethod`, `Maintenance`, `CorrelationId` | `service-a` |
| [gateway-oauth2](gateway/gateway-oauth2/README.md) | 8202 | [oauth2](../spring-cloud-gateway-oauth2/README.md) — `AuthorizationToken`, Basic-to-Bearer, multitenancy | `auth-server` |
| [gateway-hub-openapi](gateway/gateway-hub-openapi/README.md) | 8203 | [hub-openapi](../spring-cloud-gateway-hub-openapi/README.md) — the aggregated Swagger UI | `eureka`, `service-a` |
| [gateway-ui](gateway/gateway-ui/README.md) | 8204 | [ui](../spring-cloud-gateway-ui/README.md) — the console, alone | — |
| [gateway-audit](gateway/gateway-audit/README.md) | 8205 | [audit](../spring-cloud-gateway-audit/README.md) — and its Redis, Kafka and R2DBC providers | `docker compose` |
| [gateway-metrics](gateway/gateway-metrics/README.md) | 8206 | [metrics](../spring-cloud-gateway-metrics/README.md) — and its Prometheus, Redis and discovery sources | `docker compose`, `eureka` |
| [gateway-routes-files](gateway/gateway-routes-files/README.md) | 8207 | [routes-files](../spring-cloud-gateway-routes/spring-cloud-gateway-routes-files/README.md) — routes as files | — |
| [gateway-openapi-validation](gateway/gateway-openapi-validation/README.md) | 8212 | [openapi-validation](../spring-cloud-gateway-openapi-validation/README.md) — requests enforced against a contract | — |
| [gateway-passive-scan](gateway/gateway-passive-scan/README.md) | 8214 | [pentest-passive](../spring-cloud-gateway-pentest/spring-cloud-gateway-pentest-passive/README.md) — the OWASP traffic analyser and its console views | — |
| [gateway-mcp](gateway/gateway-mcp/README.md) | 8215 | [mcp-server](../spring-cloud-gateway-mcp/spring-cloud-gateway-mcp-server/README.md) — the routes, traffic and findings served to an MCP client | — |

### Combinations

| Sample | Port | What it combines |
| --- | --- | --- |
| [gateway-routes-all](gateway/gateway-routes-all/README.md) | 8210 | Every [route source](../spring-cloud-gateway-routes/README.md) at once — properties, files, database, Config Server, OpenAPI — plus `routes-security` |
| [gateway-secured](gateway/gateway-secured/README.md) | 8211 | `oauth2` + `filters` + `routes-security`: the three moments a secured gateway decides at |
| [gateway-ui-secured](gateway/gateway-ui-secured/README.md) | 8213 | `ui` behind its own login page: a local user, Keycloak, and a Bearer token on its endpoints |
| [gateway-full](gateway/gateway-full/README.md) | 8181 | Every plugin, the integrated demo |

### Ahead-of-time builds

| Sample | Port | How it is built | Also needs |
| --- | --- | --- | --- |
| [gateway-full-aot-jvm](gateway/gateway-full-aot-jvm/README.md) | 8222 | Spring ahead-of-time processing on the JVM, and a JDK AOT cache | — |
| [gateway-full-native](gateway/gateway-full-native/README.md) | 8223 | A GraalVM native image | GraalVM, `docker compose` |

## The supporting modules

| Module | Port | What it is |
| --- | --- | --- |
| [service-a](service-a) | 8080 | The downstream backend: one controller, its OpenAPI contract, and the [two flows towards `service-b`](gateway/gateway-full/README.md#who-calls-what) |
| [service-b](service-b) | 8081 | A second backend, called by `service-a` — directly, and through the gateway |
| [service-c](service-c) | 8082 | A backend that is a **resource server**: its contract is open, everything else asks for a token, and the contract says so with an `openIdConnect` scheme |
| [eureka](eureka) | 8761 | The service registry |
| [config-server](config-server) | 8888 | A Config Server serving route files from a classpath repository |
| [auth-server](auth-server) | 9090 | An OAuth2 authorization server; accounts `user:user` (role `READ`) and `admin:admin` (role `ADMIN`), client `messaging-client:secret`. Answers CORS for any `http://localhost:*` and `http://127.0.0.1:*` origin, which is what lets a console on another port read its discovery document and exchange a code |

## Infrastructure

The samples needing a backend ship their own `docker-compose.yml`, next to the module. Start
only the service the profile you are running needs — `docker compose up -d redis` rather than
`docker compose up -d`. Every sample has a default profile needing none of them; several bind
the same host ports, so run one compose file at a time.

| Sample | Services | Ports |
| --- | --- | --- |
| [gateway-audit](gateway/gateway-audit/docker-compose.yml) | Redis, Kafka, PostgreSQL | 6379, 9092, 15433 |
| [gateway-metrics](gateway/gateway-metrics/docker-compose.yml) | Redis, Prometheus | 6379, 9091 |
| [gateway-routes-all](gateway/gateway-routes-all/docker-compose.yml) | PostgreSQL | 15432 |
| [gateway-ui-secured](gateway/gateway-ui-secured/docker-compose.yml) | Keycloak, realm imported at start-up | 8380 |
| [gateway-full](gateway/gateway-full/docker-compose.yml) | Redis, Prometheus | 6379, 9091 |
| [gateway-full-native](gateway/gateway-full-native/docker-compose.yml) | Redis | 6379 |
