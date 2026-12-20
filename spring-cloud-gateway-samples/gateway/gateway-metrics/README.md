# gateway-metrics

Exercises [spring-cloud-gateway-metrics](../../../spring-cloud-gateway-metrics/README.md) —
port `8206`, with its three consolidating sources behind a profile each.

## Run it

```console
mvn spring-boot:run
```

Generate some traffic, then open the views:

```console
curl http://localhost:8206/traffic/get
curl http://localhost:8206/errors/status/500
curl http://localhost:8206/errors/status/404
curl http://localhost:8206/service-a/sample   # needs the service-a sample on 8080
```

## What to look at

| URL | What it shows |
| --- | --- |
| http://localhost:8206/ui/metrics | The traffic view: which route carries the load |
| http://localhost:8206/ui/metrics/instances | The runtime view: heap, processor, threads, connection pools and event loops |
| http://localhost:8206/actuator/prometheus | What Prometheus scrapes, under the `prometheus` profile |
| http://localhost:9091 | Prometheus, under the `prometheus` profile |
| http://localhost:8761 | Eureka, under the `discovery` profile |

This sample turns both [instrumentation switches](../../../spring-cloud-gateway-metrics/README.md#instrumentation)
on, which is what makes the pool and event loop sections appear. A pool appears once its
downstream has been called: `httpbin.org` after the first three calls above, `localhost:8080`
after the fourth.

With no provider, the [coverage](../../../spring-cloud-gateway-metrics/README.md#coverage)
under the chart reads `this instance only (gateway-metrics-1)`. The sources are compared in
[Choosing a source](../../../spring-cloud-gateway-metrics/README.md#choosing-a-source).

## Prometheus

```console
docker compose up -d prometheus
mvn spring-boot:run -Dspring-boot.run.profiles=prometheus
```

Prometheus is on http://localhost:9091 (not `:9090`, which the `auth-server` sample uses) and
scrapes `/actuator/prometheus` on the host every 5 seconds — see
[`prometheus.yml`](prometheus.yml). Give it one scrape interval before the figures appear.
The profile sets `selector: job="gateway-metrics"`, the job of that scrape.

## Redis

```console
docker compose up -d redis
mvn spring-boot:run -Dspring-boot.run.profiles=redis
```

Start a second instance to watch the figures add up:

```console
mvn spring-boot:run -Dspring-boot.run.profiles=redis \
  -Dspring-boot.run.arguments="--server.port=8216 --spring.cloud.gateway.server.webflux.metrics.instance-id=gateway-metrics-2"
```

The coverage then reads `2 instances, via Redis`. Stop one and it fades out when its key
expires — `time-to-live` is 45s against a 10s publish interval.

## Discovery

```console
# from spring-cloud-gateway-samples/eureka
mvn spring-boot:run
# here, twice
mvn spring-boot:run -Dspring-boot.run.profiles=discovery
mvn spring-boot:run -Dspring-boot.run.profiles=discovery -Dspring-boot.run.arguments=--server.port=8216
```

Each instance is polled directly on `/ui/metrics/local`, which only exists under this profile
— see [the endpoints the siblings poll](../../../spring-cloud-gateway-metrics/spring-cloud-gateway-metrics-discovery/README.md#the-endpoints-the-siblings-poll).
An instance that does not answer is left out, and the coverage says so.
