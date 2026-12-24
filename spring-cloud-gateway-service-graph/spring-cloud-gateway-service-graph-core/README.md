# spring-cloud-gateway-service-graph-core

The contract every source answers, the filter that counts the calls, the caller resolution
and the source reading what this instance counted.

## Install

```xml
<dependency>
    <groupId>ch.nexsol-tech.gateway</groupId>
    <artifactId>spring-cloud-gateway-service-graph-core</artifactId>
    <version>${spring-cloud-gateway-plugins.version}</version>
</dependency>
```

## Configuration

All properties are under `spring.cloud.gateway.server.webflux.service-graph`, shared by every
source: see the [plugin README](../README.md#configuration).

## The contract

```java
public interface ServiceGraphSource {
    Mono<ServiceGraphSnapshot> collect();
}
```

A snapshot carries the `coverage` — what the graph covers, in words meant for a human — the
`nodes` and the `edges`. A source only ever produces edges:

```java
ServiceGraphSnapshot.of("3 instances, via Redis", edges);
```

`of` lowercases the endpoints, sums everything joining the same two of them through the same
route, orders by call count and derives the nodes. Every source needs it: the local one
because calls are counted per outcome, a consolidating one because each instance reports the
share it served.

A source that cannot answer returns `ServiceGraphSnapshot.empty("…")` with a coverage saying
why, rather than failing.

`GraphEdge` carries `calls`, `clientErrors` (4xx, `0` from a source that cannot tell) and
`errors` (5xx), never a rate: a rate cannot be merged. `routeId` is `null` when the source
does not know the route.

An endpoint the gateway routed to is a `SERVICE` node, one that only ever called is a
`CALLER`. An endpoint doing both is one `SERVICE` node carrying the calls of both its sides.

## Counting

`ServiceGraphFilter` is a `GlobalFilter` at `HIGHEST_PRECEDENCE`, so the count is taken
around the whole chain, and only routed exchanges reach it. What it counts, and under which
tags, is in [What is counted](../README.md#what-is-counted).

A failed call is counted before the failure is propagated, with the status the client will be
answered with (`ExchangeStatus`): a `ResponseStatusException` or a `@ResponseStatus`
exception gives its own, any other failure a 500.

`targetService` drops the default port of the scheme because the gateway adds it: a route
declared `http://orders` is normalised to `http://orders:80`, and a node named `orders:80`
would be the same service under a second name.

Losing an edge never costs a response: a failure while counting is logged at debug and
swallowed, and an application with no `MeterRegistry` has the exchange passed through
uncounted.

`RouteExclusions` is applied here and only here. A route with no id is excluded by the same
check, since an edge has to name what it reached.

`CallerResolver` reads the first configured claim carrying a value, then the configured
header, then reports `unknown` — or the header first when `caller.header-first` is on — and
caps the result as described in [Naming the caller](../README.md#naming-the-caller).

## The local source

`LocalServiceGraphSource` reads the counters of the running instance and reports them under
`this instance only (<instance-id>)`. Its `read()` is public, so a provider consolidating
several instances reuses the local reading as its own contribution.

## Sample

[gateway-full](../../spring-cloud-gateway-samples/gateway/gateway-full/README.md) — port
`8181`.
