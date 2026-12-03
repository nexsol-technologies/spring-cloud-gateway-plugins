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

## Configuration

All properties are under `spring.cloud.gateway.server.webflux.service-graph`.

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
| `...service-graph.redis.key-prefix` | `gateway:service-graph:` | Prefix of the key each instance writes under; the instance id is appended |
| `...service-graph.redis.publish-interval` | `10s` | How often an instance publishes its edges |
| `...service-graph.redis.time-to-live` | `45s` | How long a published key survives |
| `...service-graph.redis.timeout` | `5s` | How long a reading waits for Redis before the graph reports `Redis unavailable` |

> **`time-to-live` must outlive `publish-interval`**, or an instance disappears from the graph
> between two of its own writes. The defaults leave a factor of four.

## How it consolidates

Each instance writes **its own key** (`<key-prefix><instance-id>`) and never touches the
others', which is what lets several writers publish at once with no locking. The key carries
a time to live, so an instance that stops publishing fades out on its own — a replaced pod
stops being drawn without anything having to notice it left.

Reading takes the keys from the index, then their values in one `MGET`, and the edges are summed by
`ServiceGraphSnapshot.of`. Nothing
has to be reachable: an instance that is busy, or behind a closed network, still counts
through what it last published. The graph lags by at most one publish interval, which is the
trade for not calling anyone.

A key written by an older version, or by something else, is dropped with a warning rather
than costing the edges of every other instance.

The instance id comes from `InstanceIdentity`: the configured `service-graph.instance-id`,
then `HOSTNAME`, then the host name.

## On a Redis shared with other uses

Readers find the keys of the fleet in an **index**: a sorted set in which every instance
registers its key each time it publishes, against the time it did. Reading it is one command
and the values behind it a second one, whatever else Redis holds. Nothing walks the keyspace:
a `SCAN` visits every key of the server whatever pattern it is given — the sessions, the rate
limits and the tokens of a Redis shared with them included — and none is issued.

* **The index lives under the key prefix**, at `<key-prefix>@index`:
  `gateway:service-graph:@index` by default. The access rule written for the prefix covers it.
  The commands needed are `SET`, `MGET`, `ZADD`, `ZREMRANGEBYSCORE`, `ZRANGEBYSCORE` and
  `EXPIRE`.
* **A fleet is upgraded as a whole.** An instance of a version that does not register in the
  index is not seen by this one, and such an instance reads every key under the prefix as a
  string, so the index fails its own reads. Until every instance sharing a prefix runs this
  version, the consolidated views are incomplete.
* **An index that cannot be read is Redis being unavailable**: the graph says `Redis unavailable`
  rather than showing no instance. An index that cannot be written never keeps an instance
  from publishing; it is logged once, and the others do not see that instance.
* **The clocks of the instances have to agree** to well within `time-to-live`: an entry is read
  while the time it was registered at is younger than that, by the clock of whoever reads.

## What it reports

The coverage names how many instances answered — `3 instances, via Redis` — or says that none
has published yet, so an empty graph is never mistaken for a quiet gateway. When Redis cannot
be reached, or does not answer within `timeout`, the source reports `Redis unavailable` rather
than failing.

## Sample

[gateway-full](../../spring-cloud-gateway-samples/gateway/gateway-full/README.md) — port
`8181`.
