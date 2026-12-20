# spring-cloud-gateway-audit-kafka

Kafka provider for the [auditing plugin](../README.md). Publishes each audit event, rendered
as a JSON object of its attributes, to a Kafka topic: a `String` value with a `null` key.

## Install

```xml
<dependency>
    <groupId>ch.nexsol-tech.gateway</groupId>
    <artifactId>spring-cloud-gateway-audit-kafka</artifactId>
    <version>${spring-cloud-gateway-plugins.version}</version>
</dependency>
```

It brings `spring-boot-starter-kafka`, so Spring Boot auto-configures a `KafkaTemplate` from
the `spring.kafka.*` properties and the provider reuses it.

## Configuration

All properties are under `spring.cloud.gateway.server.webflux.audit.kafka`; the provider is
selected with `...audit.provider: kafka`.

```yaml
spring.cloud.gateway.server.webflux.audit:
  provider: kafka
  kafka:
    topic: gateway-audit
    max-pending: 10000           # events waiting for the producer; past it they are dropped

spring.kafka:
  bootstrap-servers: broker:9092
  producer:
    key-serializer: org.apache.kafka.common.serialization.StringSerializer
    value-serializer: org.apache.kafka.common.serialization.StringSerializer
```

| Property | Default | What it does |
| --- | --- | --- |
| `...kafka.topic` | `gateway-audit` | Destination topic |
| `...kafka.max-pending` | `10000` | How many events may wait to be handed to the producer at once; past it an event is dropped and reported. `0` sets no limit |

There is no `send-timeout`: the producer property `max.block.ms` bounds how long one event may
take.

## When the broker does not keep up

The events are handed to the producer on a single thread of the plugin, never on the one
serving the request: `KafkaProducer.send` waits for the topic metadata and for room in its
buffer, up to `max.block.ms` (a minute by default), and with the broker out of reach that wait
would park the event loops. `max-pending` bounds what waits for that thread, as described under
[`AuditBacklog`](../spring-cloud-gateway-audit-core/README.md#spi). What is lost is logged:

```
audit events are being lost towards the kafka topic gateway-audit: 124 dropped over the limit of 10000 pending, 3 failed (totals since startup, reported at most every 30 s)
```

## Authentication (SASL / SSL)

Configured with the standard `spring.kafka.*` keys of the auto-configured producer; this
module needs nothing extra. Set `security.protocol` and, for SASL, `sasl.mechanism` and
`sasl.jaas.config`. Keep credentials out of the file, as with `${KAFKA_API_KEY}` below.

**SASL_SSL + PLAIN** (Confluent Cloud, managed brokers):

```yaml
spring.kafka:
  bootstrap-servers: pkc-xxxxx.europe-west1.gcp.confluent.cloud:9092
  properties:
    security.protocol: SASL_SSL
    sasl.mechanism: PLAIN
    sasl.jaas.config: >-
      org.apache.kafka.common.security.plain.PlainLoginModule required
      username="${KAFKA_API_KEY}"
      password="${KAFKA_API_SECRET}";
```

**SASL_SSL + SCRAM** — same, with `sasl.mechanism: SCRAM-SHA-512` and the
`ScramLoginModule`. Inside a trusted network, `SASL_PLAINTEXT` replaces `SASL_SSL`.
GSSAPI/Kerberos and OAUTHBEARER work the same way, with their own `sasl.mechanism` and
`sasl.jaas.config`.

**SSL / mTLS** (client certificate):

```yaml
spring.kafka:
  bootstrap-servers: broker:9093
  security.protocol: SSL
  ssl:
    trust-store-location: file:/etc/kafka/client.truststore.jks
    trust-store-password: ${KAFKA_TRUSTSTORE_PASSWORD}
    key-store-location: file:/etc/kafka/client.keystore.jks
    key-store-password: ${KAFKA_KEYSTORE_PASSWORD}
    key-password: ${KAFKA_KEY_PASSWORD}
```

## Payload

The message value is the JSON object of the event attributes:

```json
{"request.method":"GET","request.path":"/book/99098875/reviews","response.status":"OK","jwt.user.id":"toto"}
```

## Sample

[gateway-audit](../../spring-cloud-gateway-samples/gateway/gateway-audit/README.md),
`kafka` profile — port `8205`.
