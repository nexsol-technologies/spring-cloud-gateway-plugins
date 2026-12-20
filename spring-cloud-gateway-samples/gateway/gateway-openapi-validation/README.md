# gateway-openapi-validation

Exercises [spring-cloud-gateway-openapi-validation](../../../spring-cloud-gateway-openapi-validation/README.md)
— port `8212`: the `OpenapiValidation` filter holds the `bookstore` route against
[`openapi/bookstore.yaml`](src/main/resources/openapi/bookstore.yaml), requests enforced and
responses reported on (the defaults).

## Run it

```console
mvn spring-boot:run
```

No backend is needed for the request side: a request that breaks the contract is denied before
it is forwarded. The calls that honour it are forwarded to `:8080`.

The gateway exposes the contract under `/book-service`, while the contract declares `/books` and
`/books/{id}`: `pathPrefix` strips the prefix before matching, and `StripPrefix=1` strips it again
before forwarding.

## What to look at

| Url | What happens |
| --- | --- |
| http://localhost:8212/book-service/books?page=first | `400`: `page` is declared as an integer |
| http://localhost:8212/book-service/books?status=lost | `400`: `status` is outside the declared enumeration |
| http://localhost:8212/book-service/authors | `400`: the contract declares no such operation |
| http://localhost:8212/book-service/books?page=1&status=available | Honours the contract: forwarded to `:8080` |
| http://localhost:8212/actuator/metrics/gateway.openapi.validations | The validation outcomes, tagged by direction, route, operation, mode and outcome |
| http://localhost:8212/actuator/metrics/gateway.openapi.validation.bodies.skipped | The bodies left unread, by reason |

```console
# 400: 'author' is required by the Book schema
curl -i -XPOST localhost:8212/book-service/books \
     -H 'content-type: application/json' -d '{"title":"Dune"}'

# forwarded
curl -i -XPOST localhost:8212/book-service/books \
     -H 'content-type: application/json' -d '{"title":"Dune","author":"Herbert"}'
```

The contract declares `POST /books/{id}/cover` as a `multipart/form-data` upload: such a body is
never read into memory, and shows up under `bodies.skipped` with `reason=not_json`.

`spring-cloud-gateway-audit-core` is on the classpath with the `validation` group on, but no route
carries the `Audit` filter and the global audit web filter is off by default: add either to see
the `openapi.validation.*` attributes on the audit events.
