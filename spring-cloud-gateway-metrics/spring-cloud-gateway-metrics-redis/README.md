# spring-cloud-gateway-metrics-redis

Each instance publishes what it counted into Redis; the views read whatever is there. No
instance ever calls another.

## Install

```xml
<dependency>
    <groupId>ch.nexsol-tech.gateway</groupId>
    <artifactId>spring-cloud-gateway-metrics-redis</artifactId>
    <version>${spring-cloud-gateway-plugins.version}</version>
</dependency>
```

It brings `spring-boot-starter-data-redis-reactive` and reuses the
`ReactiveStringRedisTemplate` Spring Boot configures from `spring.data.redis.*`. The plugin
declares no connection property of its own, `database` included:

```yaml
spring.data.redis:
  host: localhost
  port: 6379
  database: 0                    # the logical database the keys land in
  # username: default            # Redis ACL user
  # password: ${REDIS_PASSWORD}
  # ssl.enabled: true
```

The database index is therefore **shared** with everything else reusing that connection (the
keys never collide, but metrics cannot live in a database of their own), and Redis Cluster
only has database 0, where the setting is ignored.

## Configuration

All properties are under `spring.cloud.gateway.server.webflux.metrics.redis`; the source is
selected by `...metrics.provider: redis`.

```yaml
spring.cloud.gateway.server.webflux.metrics:
  provider: redis
  redis:
    key-prefix: "gateway:metrics:"
    instance-key-prefix: "gateway:instances:"
    publish-interval: 10s
    time-to-live: 45s
    timeout: 5s                  # how long a reading waits for Redis
    # Where this instance is reachable. Leave it unset (see below); where the guess is
    # wrong, inject it per instance, never as a literal:
    #   instance-uri: ${GATEWAY_INSTANCE_URI:}
    instance-scheme: http
```

| Property | Default | What it does |
| --- | --- | --- |
| `...redis.key-prefix` | `gateway:metrics:` | Prefix of the route figures key each instance writes under |
| `...redis.instance-key-prefix` | `gateway:instances:` | Prefix of the instance figures key each instance writes under |
| `...redis.publish-interval` | `10s` | How often an instance publishes its figures |
| `...redis.time-to-live` | `45s` | How long a published key survives; keep it well above `publish-interval` |
| `...redis.timeout` | `5s` | How long a reading waits for Redis before the views report `Redis unavailable` |
| `...redis.instance-uri` | — | Where this instance is reachable, published with its figures; guessed when unset |
| `...redis.instance-scheme` | `http` | Scheme the guessed address is built with; ignored when `instance-uri` is set |

> **The two prefixes must differ.** Each holds its own index, `<prefix>@index`: under one
> prefix the two kinds of figures would be listed together, and each source would discard the
> entries of the other as unreadable, one warning per entry, on every refresh.

## The address an instance publishes

The figures carry the address the instance is reachable at. The
[console](../../spring-cloud-gateway-ui/README.md) reads that instance's Actuator endpoints
there — its loggers among them.

Unset, the address is built from the name this instance answers to on its own network —
`HOSTNAME`, which a container runtime sets to a name the other containers resolve, then the
host name — and the port the endpoints are bound to: `management.server.port` when they have
one of their own, the port the server bound otherwise (on `server.port: 0`, the one taken).
`instance-scheme` supplies the scheme. It is never built from an address the console was
reached through: an ingress or a load balancer is the way in from outside, not the way one
instance reaches another.

Set, `instance-uri` is published as it is. **Leave it unset under Docker and Kubernetes**: a
container is reachable from the others at the address it binds, and that address changes at
every restart.

> **A literal here is published by every instance.** One value in an image, a ConfigMap or a
> shared `application.yml` makes the whole fleet report the same address: the console then lists
> one instance, and a logging level set on all instances reaches that one several times. Inject
> it per instance instead:
>
> ```yaml
> instance-uri: ${GATEWAY_INSTANCE_URI:}   # empty falls back to the built address
> ```
>
> from a per-container variable, or from the Kubernetes downward API (`status.podIP`).

An instance that publishes no address is listed by the console but cannot be read: its Actuator
endpoints are unreachable, and a level set across the fleet skips it.

## How it works

Each instance writes **its own keys** (`<prefix><instance-id>`, one per family) and never
touches the others', so every instance writes concurrently without locking. Route figures are
summed on read; instance figures are concatenated, one row per instance. Keys carry a time to
live, so an instance that stops publishing fades out on its own.

* The figures lag by up to one publish interval; a busy or unreachable instance still counts
  through what it last published.
* Counters live in memory, so an instance that restarts loses what it had counted — see
  [Choosing a source](../README.md#choosing-a-source).
* An entry that cannot be read is skipped with a warning rather than costing the figures of
  every other instance. If Redis is unreachable, or does not answer within `timeout`, the views
  report no data and say so.

## On a Redis shared with other uses

Readers find the keys of the fleet in an **index**: a sorted set in which every instance
registers its key each time it publishes, against the time it did. Reading is one command for
the index and a second one for the values behind it, whatever else Redis holds. No `SCAN` is
issued: it would visit every key of the server — the sessions, the rate limits and the tokens
of a Redis shared with them included — whatever pattern it was given.

* **The index lives under the key prefix**, at `<key-prefix>@index`: `gateway:metrics:@index`
  and `gateway:instances:@index` by default, one for each of the two prefixes. The access rule
  written for a prefix covers its index. The commands needed are `SET`, `MGET`, `ZADD`,
  `ZREMRANGEBYSCORE`, `ZRANGEBYSCORE` and `EXPIRE`.
* **A fleet is upgraded as a whole.** An instance of a version that does not register in the
  index is not seen by this one, and such an instance reads every key under the prefix as a
  string, so the index fails its own reads. Until every instance sharing a prefix runs this
  version, the consolidated views are incomplete.
* **An index that cannot be read is Redis being unavailable**: the view says `Redis unavailable`
  rather than showing an empty fleet. An index that cannot be written never keeps an instance
  from publishing; it is logged once, and the others do not see that instance.
* **The clocks of the instances have to agree** to well within `time-to-live`: an entry is read
  while the time it was registered at is younger than that, by the clock of whoever reads.

## Sample

[gateway-metrics](../../spring-cloud-gateway-samples/gateway/gateway-metrics/README.md),
`redis` profile — port `8206`.
