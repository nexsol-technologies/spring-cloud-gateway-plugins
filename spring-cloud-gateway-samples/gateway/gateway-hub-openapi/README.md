# gateway-hub-openapi

Exercises [spring-cloud-gateway-hub-openapi](../../../spring-cloud-gateway-hub-openapi/README.md)
— port `8203`: the OpenAPI contracts of the downstream services, aggregated into a single
Swagger UI served by the gateway.

## Run it

```console
# from spring-cloud-gateway-samples/eureka
mvn spring-boot:run
# from spring-cloud-gateway-samples/service-a
mvn spring-boot:run -Dspring-boot.run.profiles=eureka
# from here
mvn spring-boot:run
```

`eureka` runs on `:8761`; `service-a` registers with it under the `eureka` profile, on `:8080`.
The `petstore` source needs an internet connection.

## What to look at

| Url | What it shows |
| --- | --- |
| http://localhost:8203/swagger-ui.html | The aggregated Swagger UI; **Try it out** calls the gateway |
| http://localhost:8203/v3/api-docs/SERVICE-A | The contract of `service-a`, discovered through Eureka, its `servers` rewritten to the gateway |
| http://localhost:8203/v3/api-docs/petstore | The petstore contract, a statically configured source |

The dropdown holds **SERVICE-A**, found by probing the SpringDoc paths of the discovered service,
and **petstore**, a source of
[routes-openapi](../../../spring-cloud-gateway-routes/spring-cloud-gateway-routes-openapi/README.md),
which also generates its routes under `/petstore`, one per operation. Disable `routes-openapi` in
[`application.yml`](src/main/resources/application.yml) and only the discovered service remains.

The `discovery.*` settings in `application.yml` are the defaults, spelled out to show where they
are — see
[Probing, caching and sizing](../../../spring-cloud-gateway-hub-openapi/README.md#probing-caching-and-sizing).
