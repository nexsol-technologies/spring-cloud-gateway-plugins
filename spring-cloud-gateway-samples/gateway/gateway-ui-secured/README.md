# gateway-ui-secured

The console of [spring-cloud-gateway-ui](../../../spring-cloud-gateway-ui/README.md) behind its
own login page — port `8213`: a local user out of the box, and single sign-on through a
Keycloak the sample brings with it.

## Run it

```console
mvn spring-boot:run
```

Open http://localhost:8213/ui: it redirects to `/ui/login`. Sign in with `superadmin` /
`superadmin` (set `ADMIN_PASSWORD` to change it). No Keycloak, no Docker under this profile.

The sample declares **no security bean and no filter chain**: the plugin contributes the chain
from this block, plus the `security`, `oauth2-client` and `oauth2-resource-server` starters in
the `pom.xml`:

```yaml
spring.cloud.gateway.server.webflux.ui.security:
  mode: authenticated
  user:
    name: superadmin
    password: ${ADMIN_PASSWORD:superadmin}
```

## What to look at

| Url | What it shows |
| --- | --- |
| http://localhost:8213/ui | The console, once signed in; the page you were heading for opens after the login |
| http://localhost:8213/ui/login | The login page; under `keycloak`, with a **Sign in with Keycloak** button next to the form |
| http://localhost:8213/ui/metrics/data | A console endpoint, read with a Bearer token under `keycloak` |
| http://localhost:8380 | Keycloak, `admin` / `admin`, under `keycloak` |

[gateway-full](../gateway-full/README.md) is the same console with every plugin present;
[gateway-secured](../gateway-secured/README.md) secures the *traffic* the gateway routes rather
than the console.

## Profiles

### keycloak

```console
docker compose up -d
mvn spring-boot:run -Dspring-boot.run.profiles=keycloak
```

The compose file starts Keycloak on `8380` and imports
[keycloak/gateway-realm.json](keycloak/gateway-realm.json); the realm lives in the container
only, so `docker compose down` resets it. `issuer-uri` makes the gateway fetch the realm's
OpenID configuration at start-up, so this profile does not start without Keycloak; the default
one does.

| | |
| --- | --- |
| Realm | `gateway` |
| Client | `gateway-console`, confidential, secret `gateway-console-secret` |
| Redirect URI | `http://localhost:8213/login/oauth2/code/keycloak` |
| `operator` / `operator` | holds `ADMIN` — reaches the console |
| `visitor` / `visitor` | holds `READER` — signs in, then is turned away |

Both ways in stay offered: the local user remains the way in when the provider is unreachable.
Signing out goes through Keycloak's end-session endpoint, so the next sign-in asks for
credentials again and `operator` and `visitor` can be tried one after the other; the realm
registers `http://localhost:8213/ui/login*` as a valid post-logout destination for that to be
accepted.

The profile narrows the console to the principals holding `ADMIN`:

```yaml
spring.cloud.gateway.server.webflux.ui.security:
  roles-claim: realm_access.roles
  required-roles: [ADMIN]
```

`visitor` completes the exchange with Keycloak and lands on a page saying they lack the role,
with the button that ends the session. `roles-claim` is a dotted path into the claim set; the
realm's **realm roles** mapper writes `realm_access.roles` into the identity token as well as
the access token, so a session and a Bearer token are matched on the same rule.

The profile also makes the console endpoints a resource server, so a script reads them without
a browser session:

```console
TOKEN=$(curl -s -d grant_type=password -d client_id=gateway-console \
  -d client_secret=gateway-console-secret -d username=operator -d password=operator \
  http://localhost:8380/realms/gateway/protocol/openid-connect/token | jq -r .access_token)

curl -s -H "Authorization: Bearer $TOKEN" http://localhost:8213/ui/metrics/data
```

Without a token that call answers `401` with `WWW-Authenticate: Bearer` rather than the login
page.
