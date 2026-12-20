# gateway-oauth2

Exercises [spring-cloud-gateway-oauth2](../../../spring-cloud-gateway-oauth2/README.md) on its
own — port `8202`.

## Run it

```console
# from spring-cloud-gateway-samples/auth-server
mvn spring-boot:run
# from spring-cloud-gateway-samples/service-a
mvn spring-boot:run
# from here
mvn spring-boot:run
```

The [`auth-server`](../../auth-server) sample on `:9090` is required: the gateway validates every
token against it. `service-a` on `:8080` answers the `token` routes once a request is let through;
the `exchange` route needs an internet connection to reach httpbin.org.

```console
$ TOKEN=$(curl -s -u messaging-client:secret \
    -d grant_type=client_credentials \
    http://localhost:9090/oauth2/token | jq -r .access_token)
```

## What to look at

| Url | Shows | Verdict |
| --- | --- | --- |
| http://localhost:8202/token/sample | `AuthorizationToken`, `issuers: http://localhost:9090` | Passes — the token comes from that issuer |
| http://localhost:8202/token-ko/sample | `AuthorizationToken`, `issuers: https://another-issuer.example.org` | `403` |
| http://localhost:8202/token-roles/sample | `AuthorizationToken`, `$.roles` must contain `READ` | `403` for a client_credentials token |
| http://localhost:8202/exchange/headers | `BasicAuthExchangeToAccessToken` | httpbin.org echoes the Bearer that replaced the Basic credentials |

```console
$ curl -H "Authorization: Bearer $TOKEN" http://localhost:8202/token-ko/sample -o /dev/null -w '%{http_code}\n'
403

$ curl -u messaging-client:secret http://localhost:8202/exchange/headers | jq '.headers.Authorization'
"Bearer eyJraWQiOi..."
```

The sample authorization server stamps a `roles` claim built from the authenticated **user's**
authorities, without their `ROLE_` prefix: a token obtained for `user:user` through
authorization_code carries `roles: ["READ"]` and passes `token-roles`; a client_credentials token
carries no role.

The security chain matching the exchanged requests is contributed by the plugin; nothing about it
is declared in this sample.

Two tenants, `local` and `local2`, are declared in
[`application.yml`](src/main/resources/application.yml), both on the same authorization server
since the sample only runs one. The sample's own chain hands the plugin's resolver to
`oauth2ResourceServer`, which is what makes the tenants count — see
[Resource server: authorities and tenants](../../../spring-cloud-gateway-oauth2/README.md#resource-server-authorities-and-tenants).
