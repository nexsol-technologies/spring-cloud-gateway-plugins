# gateway-secured

**A combination** — port `8211`: the three plugins a secured gateway uses together, `oauth2`,
`filters` and `routes-security`, each deciding at a different moment:

| Plugin | Decides | When |
| --- | --- | --- |
| [`routes-security`](../../../spring-cloud-gateway-routes/spring-cloud-gateway-routes-security/README.md) | Is this route public? | **Before** authentication, by replaying the predicates |
| [`oauth2`](../../../spring-cloud-gateway-oauth2/README.md) (resource server) | Is this token valid? | At authentication |
| `oauth2` / [`filters`](../../../spring-cloud-gateway-filters/README.md) | Does this token grant *this* route? | After the route is resolved |

## Run it

```console
# from spring-cloud-gateway-samples/auth-server
mvn spring-boot:run
# from spring-cloud-gateway-samples/service-a
mvn spring-boot:run
# from here
mvn spring-boot:run
```

Every request needs a Bearer token from the `auth-server` sample on `:9090`, except the public
route, `/ui/**` and `/actuator/**`:

```console
$ TOKEN=$(curl -s -u messaging-client:secret \
    -d grant_type=client_credentials \
    http://localhost:9090/oauth2/token | jq -r .access_token)
```

## What to look at

| Url | Guarded by | Answer |
| --- | --- | --- |
| http://localhost:8211/public/sample | `public: true` in [`public-routes.yaml`](src/main/resources/gateway-routes/public-routes.yaml) | `200` without a token |
| http://localhost:8211/private/sample | The application chain: same file, same backend, no flag | `401` without a token |
| http://localhost:8211/secured/sample | `AuthorizationToken` (oauth2): the token's `iss` is the sample authorization server | `200` with `$TOKEN` |
| http://localhost:8211/secured-read/sample | `Authorization` (filters): the principal holds the `READ` authority | `403` with `$TOKEN`, which carries no user role; let through with a token of the user `user`, whose `roles` claim holds `READ` |
| http://localhost:8211/ui/routes | The console, open | The routes of both sources, properties and files |

```console
$ curl http://localhost:8211/public/sample -o /dev/null -w '%{http_code}\n'
200
$ curl http://localhost:8211/private/sample -o /dev/null -w '%{http_code}\n'
401
$ curl -H "Authorization: Bearer $TOKEN" http://localhost:8211/secured/sample -o /dev/null -w '%{http_code}\n'
200
```

`AuthorizationToken` reads the **token** — its issuer, client id and claims. `Authorization`
reads the **authorities** Spring Security ended up with, whatever produced them: a JWT here,
Basic credentials in [gateway-filters](../gateway-filters/README.md). `/secured-read/**` asks for
a bare `READ` because JWT authorities carry no `ROLE_` prefix — see
[Mapping claims to authorities](../../../spring-cloud-gateway-oauth2/README.md#mapping-claims-to-authorities).
That mapping only applies because the sample's chain hands the plugin's resolver to
`oauth2ResourceServer` — see
[Resource server: authorities and tenants](../../../spring-cloud-gateway-oauth2/README.md#resource-server-authorities-and-tenants).

Every response, the `401`s included, carries an `x-correlation-id` header with the traceId of the
exchange.
