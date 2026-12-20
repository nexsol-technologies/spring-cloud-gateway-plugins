# spring-cloud-gateway-service-graph-tempo

Reads the service graph Tempo derives from the spans it collected — the only source that
shows an edge the gateway never carried.

## Install

```xml
<dependency>
    <groupId>ch.nexsol-tech.gateway</groupId>
    <artifactId>spring-cloud-gateway-service-graph-tempo</artifactId>
    <version>${spring-cloud-gateway-plugins.version}</version>
</dependency>
```

It depends on
[`-prometheus`](../spring-cloud-gateway-service-graph-prometheus/README.md): the two read the
same API and share its query runner, but ask for different series.

## Configuration

All properties are under `spring.cloud.gateway.server.webflux.service-graph.tempo`; the
source is selected by `...service-graph.provider: tempo`.

```yaml
spring.cloud.gateway.server.webflux.service-graph:
  provider: tempo
  tempo:
    # NOT the URL of Tempo — see below.
    url: http://mimir:9009/prometheus
    selector: 'namespace="prod"'
    timeout: 5s
    # Optional: raises the buffering ceiling for these calls alone.
    max-response-size: 2MB
```

| Property | Default | What it does |
| --- | --- | --- |
| `...tempo.url` | — | Base URL of the Prometheus-compatible store the metrics-generator writes to |
| `...tempo.selector` | — | Extra label matchers, written without the braces |
| `...tempo.request-metric` | `traces_service_graph_request_total` | Series carrying the calls |
| `...tempo.failed-metric` | `traces_service_graph_request_failed_total` | Series carrying the failures |
| `...tempo.client-label` / `.server-label` | `client` / `server` | Labels naming the two ends of an edge |
| `...tempo.timeout` | `5s` | How long to wait before reporting no data |
| `...tempo.max-response-size` | — | Largest answer read; unset keeps the ceiling of `spring.http.codecs.max-in-memory-size` |
| `...tempo.username` / `.password` / `.token` | — | Credentials, as for the [Prometheus source](../../spring-cloud-gateway-metrics/spring-cloud-gateway-metrics-prometheus/README.md#authentication); the client to declare instead is a `tempoServiceGraphWebClient` bean |

> **`url` is not Tempo's.** Tempo serves traces, not a service graph. What builds one is its
> **metrics-generator**, which derives the edges from the spans and writes them as Prometheus
> series. So `url` points at the Prometheus, Mimir or Thanos the generator remote-writes to,
> and `metrics_generator.processor.service_graphs` has to be enabled on the Tempo side with
> the gateway among the tenants it processes.

## Two queries

```promql
sum by (client, server) (traces_service_graph_request_total{namespace="prod"})
sum by (client, server) (traces_service_graph_request_failed_total{namespace="prod"})
```

A pair with no failure is absent from the second vector, and its edge reports none.

The coverage reads `every service, from Tempo`, or that same line followed by
`authentication refused (401)`, `refused with 503` or `unreachable` when a query failed.

## What it does and does not give you

* **It sees every edge**, including two services calling each other directly, which no counter
  of the gateway can know.
* **It carries no route.** Most edges never went through the gateway, so `GraphEdge.routeId`
  is `null`.
* **It reports no 4xx.** The metrics-generator writes one failed series, not the status class
  of the span, so every failure is counted as a 5xx.
* **It is exactly as complete as your instrumentation.** A service emitting no span is a
  service the graph does not know, and its absence looks like silence rather than like a gap.

## Sample

[gateway-full](../../spring-cloud-gateway-samples/gateway/gateway-full/README.md) — port
`8181` — carries this module, but none of its profiles selects it.
