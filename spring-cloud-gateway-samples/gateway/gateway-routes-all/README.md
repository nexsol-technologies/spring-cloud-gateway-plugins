# gateway-routes-all

Exercises every route source of
[spring-cloud-gateway-routes](../../../spring-cloud-gateway-routes/README.md) at once — port
`8210`: properties, files, database, Config Server and an OpenAPI contract, plus
`routes-security`. For one source on its own, see
[gateway-routes-files](../gateway-routes-files/README.md).

## Run it

```console
mvn spring-boot:run
```

The database source runs on an in-memory H2, so the default profile needs no infrastructure.
The OpenAPI source fetches the petstore contract, so its routes need an internet connection;
`files_public` points at the `service-a` sample on `:8080`.

## What to look at

| Source | Route | Url |
| --- | --- | --- |
| Properties | `properties_route` | http://localhost:8210/from-properties/get |
| Files | `files_private`, `files_public` | http://localhost:8210/files-private/get |
| Database | whatever you create | http://localhost:8210/ui/routes/db |
| OpenAPI contract | `petstore_*`, one per operation | http://localhost:8210/petstore/pet/1 |
| Config Server | `configserver_orders_route`, `configserver_billing_route` | under the [`configserver` profile](#configserver) |

Open http://localhost:8210/ui/routes: **the source column is the point of this sample** —
every route attributed to what it was read from, and a route id declared by more than one
source badged as a duplicate (see
[Combining sources](../../../spring-cloud-gateway-routes/README.md#combining-sources)).

### Public routes

The gateway authenticates everything it routes (`user:user`), *except* the routes flagged
public — see
[spring-cloud-gateway-routes-security](../../../spring-cloud-gateway-routes/spring-cloud-gateway-routes-security/README.md).
Here, `files_public` carries `metadata.public: true` in
[`files-routes.yaml`](src/main/resources/gateway-routes/files-routes.yaml), and the petstore
routes carry it through `sources[].metadata.public: true`.

```console
$ curl http://localhost:8210/files-private/get -o /dev/null -w '%{http_code}\n'
401
$ curl http://localhost:8210/files-public/sample -o /dev/null -w '%{http_code}\n'   # no credentials
200
```

### Routes in the database

Open http://localhost:8210/ui/routes/db, create a route, and it takes effect immediately. The
same routes are available as JSON under `/api/gateway/routes`.

## Profiles

### `pgsql`

The database source on the PostgreSQL of [`docker-compose.yml`](docker-compose.yml)
(`localhost:15432`, database `gateway_routes`, `gateway`/`gateway`) instead of H2:

```console
docker compose up -d
mvn spring-boot:run -Dspring-boot.run.profiles=pgsql
```

### `configserver`

```console
# from spring-cloud-gateway-samples/config-server
mvn spring-boot:run
# here
mvn spring-boot:run -Dspring-boot.run.profiles=configserver
```

Two more routes appear, read from the files the Config Server on `:8888` serves:
http://localhost:8210/cs-orders/get and http://localhost:8210/cs-billing/get.

Change a file under `config-server/src/main/resources/config-repo/` and either wait for the
30s poll or force the reload:

```console
curl -X POST http://localhost:8210/actuator/refresh
```
