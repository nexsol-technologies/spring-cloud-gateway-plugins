# gateway-full-native

Every plugin, built as a **GraalVM native image** — port `8223`. A route argument bound, an
OpenAPI contract parsed or a reading serialized reflectively fails here, and nowhere else, when
its type carries no hint.

## Run it

Needs a GraalVM distribution on `JAVA_HOME` (`sdk install java 25-graalce`, or the `graalvm`
distribution of `actions/setup-java`).

```console
mvn -DskipTests install                     # from the repository root, once
mvn -Pnative -DskipTests -pl spring-cloud-gateway-samples/gateway/gateway-full-native native:compile
docker compose -f spring-cloud-gateway-samples/gateway/gateway-full-native/docker-compose.yml up -d
./spring-cloud-gateway-samples/gateway/gateway-full-native/target/sample-gateway-full-native
```

Redis is the one service to run: the service graph, the metrics, the audit trail and the
passive-scan findings are kept in it. Without it the image still starts, and the views it feeds
say that Redis is unavailable.

The providers set in `application.yml` are the ones the image carries
([conditions are evaluated at build time](../../../README.md#aot-and-native-image)); the others
are on the classpath all the same, so the build checks their hints. This sample picks the
providers that need no other service:

| Plugin | Provider |
| --- | --- |
| Service registry | the simple discovery client of Spring Cloud Commons, holding `bookstore` — this gateway itself |
| `routes-database` | H2 in memory |
| `routes-configserver` | a route file this gateway serves under `/config/routes.yaml` |
| `metrics`, `service-graph`, `audit`, `pentest` | Redis |
| `routes-openapi` | off: it reads its contract over the network at start-up |

The `native` profile runs `spring-boot:process-aot` first, which writes the reachability
metadata the image is built from, and turns on the GraalVM reachability metadata repository for
the libraries that publish their own.

Three entries of that repository — `logback-classic`, `netty-common` and `spring-aop` — are
excluded in the `pom.xml` and carried under `src/main/resources/META-INF/native-image/` instead,
minus nineteen members: GraalVM 25.0.4 refuses a conditional entry naming a member the class
does not have, and the repository still ships such entries
([oracle/graal#13316](https://github.com/oracle/graal/issues/13316),
[graalvm-reachability-metadata#10117](https://github.com/oracle/graalvm-reachability-metadata/issues/10117)).
Excluding an entry without carrying it does not work: Logback alone needs a hundred of its
members at the first log line. Once a repository release carries the fix, delete the three files
and the three exclusions.

The `netty-common` file is the repository's entry for Netty `4.2.19.Final`. Its conditions name
Netty's anonymous classes by number (`PlatformDependent0$5`), and those numbers move between Netty
lines: when Spring Boot brings a new Netty, copy the matching entry again. A copy of the `4.1`
entry leaves `java.nio.Bits.UNALIGNED` unregistered, and the image dies at start-up with a
`MissingReflectionRegistrationError`.

The `main` method sets `io.netty.noUnsafe=false` when the application runs as an image, for the
[Java 25 trap](../../../README.md#aot-and-native-image). `-H:+SharedArenaSupport` is no
substitute: GraalVM 25.0.4 then fails to compile the Kafka client.

The image is not built with `--exact-reachability-metadata`: Spring probes classes that do not
exist by design — `LogLevelEditor`, looked up by the `<Type>Editor` convention, first — and the
image would die at start-up. The checks below rely instead on what a missing hint does: a route
not built, a reading not answered, a page not rendered.

Building the image takes minutes and several gigabytes of memory. The
[`build-native`](../../../.github/workflows/build-native.yml) workflow builds it on every pull
request and every push to `main`.

## What to look at

| What | Url |
| --- | --- |
| The console | http://localhost:8223/ui |
| The routes the gateway built | http://localhost:8223/actuator/gateway/routes |
| Health | http://localhost:8223/actuator/health |
| A public route, served without credentials | http://localhost:8223/public/health |
| The routes stored in H2 | http://localhost:8223/api/gateway/routes |
| The `bookstore` contract, as the OpenAPI hub serves it | http://localhost:8223/v3/api-docs/bookstore |
| The MCP endpoint, `POST` only | http://localhost:8223/mcp |
| The passive-scan readings | http://localhost:8223/passive-scan/routes |
| The scanner coverage | http://localhost:8223/passive-scan/coverage |

The actuator's gateway endpoints, the routes API, the metrics, the audit tail, the findings and
`/mcp` sit behind the sample's one user, `sample` / `sample`; the home page, the login page, the
passive-scan readings and the public route are open.

Every route of this sample carries a filter whose arguments are bound reflectively, so a route
list that is complete is what says the hints are complete:

```console
curl -s -u sample:sample localhost:8223/actuator/gateway/routes | grep -o '"route_id":"[^"]*"'
```

The passive-scan readings are the second check: they are records Jackson writes reflectively,
and one without a hint has no property for Jackson to find, so the reading does not come back.
The contract is the third: it is read on the first exchange of its route, through the OpenAPI
model and the mix-ins of swagger-core, so a path the contract does not declare is refused with
a 400 — whereas a contract that could not be read is forwarded, to the closed port behind it.

```console
curl -s localhost:8223/passive-scan/coverage
curl -s -o /dev/null -w '%{http_code}' -u sample:sample localhost:8223/bookstore/nope   # 400
```

The MCP tools are the last: the gateway's own tools, and one per operation of the `bookstore`
contract, which the hub reads through the load balancer and builds through the OpenAPI model.

```console
curl -s -u sample:sample -X POST localhost:8223/mcp -H 'Content-Type: application/json' \
     -H 'Accept: application/json, text/event-stream' \
     -d '{"jsonrpc":"2.0","id":1,"method":"tools/list"}'
```

The [`build-native`](../../../.github/workflows/build-native.yml) workflow runs all of these
against the image, and a few more: a route saved through the API, an audited request read off
the Redis channel, the console feeds read back from Redis, and a call of a `bookstore` tool.

## Profiles

`native`, and nothing else — it is the profile that builds the image. See
[gateway-full-aot-jvm](../gateway-full-aot-jvm/README.md) for the two ahead-of-time builds that
stay on the JVM.
