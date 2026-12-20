# spring-cloud-gateway-service-graph-redis

Each instance publishes the edges it counted into Redis; the view sums them. No instance ever
calls another.

## Install

```xml
<dependency>
    <groupId>ch.nexsol-tech.gateway</groupId>
    <artifactId>spring-cloud-gateway-service-graph-redis</artifactId>
    <version>${spring-cloud-gateway-plugins.version}</version>
</dependency>
```

It brings `spring-boot-starter-data-redis-reactive` and reuses the connection Spring Boot
configures from `spring.data.redis.*`, as the
[metrics Redis provider](../../spring-cloud-gateway-metrics/spring-cloud-gateway-metrics-redis/README.md#install)
does — same consequences for the database index.

## Configuration

All properties are under `spring.cloud.gateway.server.webflux.service-graph.redis`; the
source is selected by `...service-graph.provider: redis`.

```yaml
spring.data.redis.host: redis

spring.cloud.gateway.server.webflux.service-graph:
  provider: redis
  redis:
    key-prefix: "gateway:service-graph:"   # the instance id is appended
    publish-interval: 10s
    time-to-live: 45s
    timeout: 5s                            # how long a reading waits for Redis
```

| Property | Default | What it does |
| --- | --- | --- |
| `...redis.key-prefix` | `gateway:service-graph:` | Prefix of the key each instance writes under; the instance id is appended |
| `...redis.publish-interval` | `10s` | How often an instance publishes its edges |
| `...redis.time-to-live` | `45s` | How long a published key survives |
| `...redis.timeout` | `5s` | How long a reading waits for Redis before the graph reports `Redis unavailable` |

> **`time-to-live` must outlive `publish-interval`**, or an instance disappears from the graph
> between two of its own writes.

## How it consolidates

Each instance writes **its own key**, `<key-prefix><instance-id>`, and never touches the
others'. The [instance id](../README.md#configuration) is `metrics.instance-id` when the
metrics plugin is present, `service-graph.instance-id` otherwise. The key carries a time to
live, so an instance that stops publishing fades out on its own.

Readers take the keys from an index, then their values in one `MGET`, and the edges are summed
by `ServiceGraphSnapshot.of`. An instance that is busy, or behind a closed network, still
counts through what it last published; the graph lags by at most one publish interval.

The index lives at `<key-prefix>@index` — `gateway:service-graph:@index` by default — and
works exactly as for the metrics provider: the Redis commands it needs, the whole-fleet
upgrade and the clock agreement are in
[On a Redis shared with other uses](../../spring-cloud-gateway-metrics/spring-cloud-gateway-metrics-redis/README.md#on-a-redis-shared-with-other-uses).

## What it reports

The coverage names how many instances published — `3 instances, via Redis` — or says
`no instance published its graph yet`, so an empty graph is never mistaken for a quiet
gateway. A key that cannot be read is dropped with a warning rather than costing the edges of
every other instance. When Redis cannot be reached, or does not answer within `timeout`, the
source reports `Redis unavailable` rather than failing; an index that cannot be read counts
as Redis being unavailable.

## Sample

[gateway-full](../../spring-cloud-gateway-samples/gateway/gateway-full/README.md), `graph-redis`
profile — port `8181`, Redis on `6379`.
