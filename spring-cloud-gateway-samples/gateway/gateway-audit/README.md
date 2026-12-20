# gateway-audit

Exercises [spring-cloud-gateway-audit](../../../spring-cloud-gateway-audit/README.md) — port
`8205`, with its three providers behind a profile each.

## Run it

```console
mvn spring-boot:run
```

The default profile needs no infrastructure: the default publisher republishes each event as a
Spring application event, which
[`AuditEventListener`](src/main/java/ch/nexsol/gateway/sample/audit/AuditEventListener.java)
logs. Call an audited route and watch the log:

```console
$ curl http://localhost:8205/audited-httpbin/get
```

```
INFO  c.n.g.s.audit.AuditEventListener : audit {..., request.method=GET, request.path=/audited-httpbin/get,
  ..., response.status=OK, trace.id=..., span.id=..., route.id=audited_httpbin,
  route.metadata.tenant=globex, route.metadata.criticality=low, metadata.environment=sample,
  metadata.datacenter=geneva, ..., jwt.user.id=_none_}
```

## What to look at

| Url | What it shows |
| --- | --- |
| http://localhost:8205/audited/sample | Audited — the route carries the `Audit` filter (backend: `service-a` on `:8080`, audited even when nothing answers there) |
| http://localhost:8205/audited-httpbin/get | Audited — the route carries the `Audit` filter |
| http://localhost:8205/not-audited/get | Not audited — same backend, no filter |
| http://localhost:8205/ui/audit | The console's live tail of the events; the home page counts them |

What each attribute means: [audited attributes](../../../spring-cloud-gateway-audit/spring-cloud-gateway-audit-core/README.md#audited-attributes).

## Profiles

Each provider backs a profile; start only the container it needs (`docker-compose.yml` in this
directory). Under a provider profile the events go to the backend and `AuditEventListener`
stays silent.

| Profile | Needs | What it adds |
| --- | --- | --- |
| _(none)_ | — | The default publisher; events in the log |
| `redis` | `docker compose up -d redis` (`:6379`) | Publishes to the pub/sub channel `gateway-audit` |
| `kafka` | `docker compose up -d kafka` (`:9092`) | Publishes to the topic `gateway-audit` |
| `r2dbc` | `docker compose up -d postgres` (`:15433`, database `gateway_audit`, user `gateway` / `gateway`) | Inserts into the table `audit_event` |
| `global` | — | Turns the web filter on: **everything** the gateway answers is audited, the actuator included, except the console's own paths. A route with the `Audit` filter still publishes one event |

Combine `global` with a provider: `-Dspring-boot.run.profiles=global,redis`.

**Redis** — genuine pub/sub: subscribe **before** calling a route, or nothing shows up.

```console
mvn spring-boot:run -Dspring-boot.run.profiles=redis
redis-cli SUBSCRIBE gateway-audit
```

**Kafka**

```console
mvn spring-boot:run -Dspring-boot.run.profiles=kafka
docker exec gateway-audit-kafka \
  /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:9092 \
  --topic gateway-audit --from-beginning
```

**R2DBC** — the provider does not create the schema; [`schema.sql`](src/main/resources/schema.sql)
does it here.

```console
mvn spring-boot:run -Dspring-boot.run.profiles=r2dbc
docker exec -it gateway-audit-postgres \
  psql -U gateway -d gateway_audit -c 'SELECT event_timestamp, attributes FROM audit_event'
```
