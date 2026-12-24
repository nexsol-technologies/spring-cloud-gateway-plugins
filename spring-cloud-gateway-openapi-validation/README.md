# spring-cloud-gateway-openapi-validation

Validates the requests and the responses of a route against an OpenAPI contract, each direction
enforced or reported on separately, every outcome counted and, with the audit plugin, audited.

## Install

```xml
<dependency>
    <groupId>ch.nexsol-tech.gateway</groupId>
    <artifactId>spring-cloud-gateway-openapi-validation</artifactId>
    <version>${spring-cloud-gateway-plugins.version}</version>
</dependency>
```

## Configuration

All properties are under `spring.cloud.gateway.server.webflux.openapi-validation`. Each direction
is configured on its own; the routes to validate are chosen with the
[filter](#the-openapivalidation-filter).

```yaml
spring.cloud.gateway.server.webflux.openapi-validation:
  request:
    mode: ENFORCE        # a request breaking the contract is denied with 400
    validate-body: true
    max-body-size: 1MB
  response:
    mode: REPORT         # a response breaking the contract is forwarded, and recorded
```

| Property | Default | What it does |
| --- | --- | --- |
| `...openapi-validation.request.mode` | `ENFORCE` | `ENFORCE`, `REPORT` or `OFF` |
| `...openapi-validation.request.validate-body` | `true` | Whether the body is held against its schema at all |
| `...openapi-validation.request.max-body-size` | `1MB` | Above this announced length, the body is forwarded unread |
| `...openapi-validation.response.mode` | `REPORT` | Same three values |
| `...openapi-validation.response.validate-body` | `true` | As above, for the response |
| `...openapi-validation.response.max-body-size` | `1MB` | As above, for the response |

| Mode | Effect |
| --- | --- |
| `ENFORCE` | A request breaking the contract is denied with `400 Bad Request`; a response breaking it is replaced by `502 Bad Gateway` carrying the violations |
| `REPORT` | Both are forwarded unchanged; the violations are logged at `WARN`, audited and counted |
| `OFF` | The direction is not validated at all, and no body of that direction is ever buffered |

A response outside its contract is something clients cope with today: turning it into a `502`
would break them. Move the response to `ENFORCE` once the reports are quiet. Both directions
`OFF` disables the plugin without touching the routes that reference it.

## The OpenapiValidation filter

The shorthand takes the contract location, optionally followed by the path prefix:

```yaml
spring.cloud.gateway.server.webflux.routes:
  - id: bookstore
    uri: http://localhost:8080
    predicates:
      - Path=/book-service/books/**
    filters:
      # /book-service/books is validated against the /books operation of the contract.
      - OpenapiValidation=classpath:openapi/bookstore.yaml,/book-service
      # or, in the long form:
      # - name: OpenapiValidation
      #   args:
      #     specUrl: classpath:openapi/bookstore.yaml
      #     pathPrefix: /book-service
```

| Argument | Default | What it does |
| --- | --- | --- |
| `specUrl` | — | Contract location: `classpath:`, `file:` or an `http(s)` URL |
| `pathPrefix` | — | Prefix the gateway adds in front of the contract paths, stripped before a path is matched |

[routes-openapi](../spring-cloud-gateway-routes/spring-cloud-gateway-routes-openapi/README.md#validating-the-traffic-against-the-same-contract)
can generate the routes from the same contract and attach this filter with `validate: true`.

The contract is read on the first request through the route, off the event loop; later requests
are validated against the parsed document with no IO.

**On the request:** the path and method resolve to a declared operation (a concrete path wins
over a templated one; a path variable never spans a `/`); the declared path, query, header and
cookie parameters are present when required, each read as its declared type and held against
its schema — a path variable percent-decoded first, as the service reads it; the body honours
the schema of the declared `requestBody`. A `number` parameter of more than 1000 digits, or with
an exponent beyond 1000, is refused.

**On the response:** the status is one the contract declares (exact code, then a range such as
`2XX`, then `default`); the required headers are there; the body honours the schema declared for
that status.

At most 20 violations are listed per parameter and per body, in the `400` and `502` answers, in
the log and in the audit attributes alike.

## Bodies, uploads and memory

Validating a body means holding it in memory, so the filter decides **before** reading anything.
A body is only read when it is JSON, uncompressed, and announces a length within
`max-body-size`. Everything else streams straight through:

| Skipped when | `reason` tag |
| --- | --- |
| The media type is not JSON — a `multipart/form-data` upload, an octet stream, an image. **A file upload is never buffered, however large** | `not_json` |
| The body carries a `Content-Encoding` other than `identity` | `encoded` |
| No `Content-Length` is announced (a chunked body) | `unknown_length` |
| The announced length is above `max-body-size` | `too_large` |

Each skip increments `gateway.openapi.validation.bodies.skipped`, so what is *not* validated stays
visible. A request body skipped by `validate-body: false` is counted as `not_json`. A `not_json`
skip is logged at `DEBUG`; the others at `INFO` the first time per route, direction and reason,
then at `DEBUG`.

A body of up to 64 KB is validated on the thread serving the exchange; a larger one on the
bounded elastic scheduler, where the rest of the exchange then runs.

## When the contract cannot be read

A contract that is missing, unreachable or unparseable does not cause an outage: the exchange is
**forwarded unvalidated**, the failure is recorded in the audit attributes and counted in
`gateway.openapi.validation.contracts.unavailable`, and it is logged at `ERROR` once per failed
read. A failed read is remembered for 30 seconds, during which requests are forwarded at once;
a contract that becomes reachable again is picked up after that, without a restart.

To fail closed, alert on that counter — it is zero on a healthy gateway.

## Metrics

Plain Micrometer meters, exported through whatever registry the application configures; with no
`MeterRegistry` bean nothing is counted.

| Meter | Tags |
| --- | --- |
| `gateway.openapi.validations` | `direction`, `route`, `operation`, `mode`, `outcome` (`valid`/`invalid`) |
| `gateway.openapi.validation.bodies.skipped` | `direction`, `route`, `reason` |
| `gateway.openapi.validation.contracts.unavailable` | `contract` |

The violations themselves are never tagged: they belong in the logs and the audit trail.

## Auditing the violations

With [spring-cloud-gateway-audit](../spring-cloud-gateway-audit/README.md) on the classpath, the
outcome is stamped on every audited exchange through the `validation` attribute group, on by
default. Nothing is added for an exchange no contract was applied to.

| Attribute | Value |
| --- | --- |
| `openapi.validation.operation` | The operation the exchange was held against, as `GET /books/{id}` |
| `openapi.validation.request.valid` | Whether the request honoured the contract |
| `openapi.validation.request.errors` | The violations, joined by `; ` — only when there are some |
| `openapi.validation.response.valid` | Whether the response honoured the contract |
| `openapi.validation.response.errors` | The violations, joined by `; ` — only when there are some |

## OpenAPI 3.0 and 3.1

Both are honoured. Bodies are validated by
[networknt/json-schema-validator](https://github.com/networknt/json-schema-validator) under its
OpenAPI dialects: a 3.1 document as JSON Schema 2020-12 with the OpenAPI vocabulary, a 3.0 one
under the draft-04 based dialect with `nullable` understood.

* Only JSON bodies are held against a schema; another declared media type is only checked for
  being declared.
* A contract read through the resource loader (`classpath:`, `file:`) should be self-contained
  or use absolute references: only an `http(s)` URL gives its relative `$ref` a base to resolve
  against.
* **Native image:** a `classpath:` `specUrl` on a route declared in the properties is registered
  as a resource of the image. A `classpath:` contract named by a route read from a database or a
  file is not known at build time: register it with a `RuntimeHintsRegistrar`. `file:` and
  `http(s):` contracts need nothing.

## Sample

[gateway-openapi-validation](../spring-cloud-gateway-samples/gateway/gateway-openapi-validation/README.md)
— port `8212`.
