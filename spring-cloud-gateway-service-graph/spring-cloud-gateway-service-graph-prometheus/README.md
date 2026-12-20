# spring-cloud-gateway-service-graph-prometheus

Reads the graph this gateway publishes back from Prometheus, so the view shows the whole
gateway rather than the instance that answered. The only one of the three counting sources
that keeps history across a restart.

## Install

```xml
<dependency>
    <groupId>ch.nexsol-tech.gateway</groupId>
    <artifactId>spring-cloud-gateway-service-graph-prometheus</artifactId>
    <version>${spring-cloud-gateway-plugins.version}</version>
</dependency>
```

The gateway still has to be scraped: add `micrometer-registry-prometheus` and expose the
`prometheus` Actuator endpoint.

## Configuration

All properties are under `spring.cloud.gateway.server.webflux.service-graph.prometheus`; the
source is selected by `...service-graph.provider: prometheus`.

```yaml
spring.cloud.gateway.server.webflux.service-graph:
  provider: prometheus
  prometheus:
    url: http://prometheus:9090
    selector: 'job="gateway"'    # restrict the series to this gateway
    timeout: 5s
    # Optional: raises the buffering ceiling for these calls alone.
    max-response-size: 2MB
```

| Property | Default | What it does |
| --- | --- | --- |
| `...prometheus.url` | — | Base URL of the Prometheus server |
| `...prometheus.selector` | — | Extra label matchers, written without the braces |
| `...prometheus.meter` | `gateway_service_graph_calls_total` | Name of the counter to read |
| `...prometheus.timeout` | `5s` | How long to wait before reporting no data |
| `...prometheus.max-response-size` | — | Largest answer read; unset keeps the ceiling of `spring.http.codecs.max-in-memory-size` |
| `...prometheus.username` / `.password` | — | Basic credentials |
| `...prometheus.token` | — | Bearer token (Thanos, Mimir, OpenShift monitoring), ignored when Basic credentials are set |

> **Leave `selector` empty only when this gateway is the sole publisher of the counter.** A
> shared Prometheus otherwise draws the edges of every gateway as one graph — wrong in a way
> nothing on the page would reveal.

Credentials work as for the
[metrics Prometheus source](../../spring-cloud-gateway-metrics/spring-cloud-gateway-metrics-prometheus/README.md#authentication);
the client to declare for anything properties cannot express is a
`prometheusServiceGraphWebClient` bean.

## One query

The counter carries the caller, the service, the route and the outcome as labels, so a single
instant query returns every edge:

```promql
sum by (caller, service, route, outcome) (gateway_service_graph_calls_total{job="gateway"})
```

The outcome is only read to tell the 4xx from the 5xx; the samples of one edge are summed
back together, so the edges come out exactly as the local source would have reported them.

The coverage reads `every instance, from Prometheus`, or that same line followed by
`authentication refused (401)`, `refused with 503` or `unreachable` when the query failed.

## Sample

[gateway-full](../../spring-cloud-gateway-samples/gateway/gateway-full/README.md) — port
`8181` — carries this module, but none of its profiles selects it.
