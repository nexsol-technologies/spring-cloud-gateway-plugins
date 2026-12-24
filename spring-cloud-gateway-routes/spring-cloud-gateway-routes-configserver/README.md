# spring-cloud-gateway-routes-configserver

Sources route definitions from JSON and YAML files served by a
[Spring Cloud Config Server](https://docs.spring.io/spring-cloud-config/reference/server.html),
through its
[plain-text resource endpoint](https://docs.spring.io/spring-cloud-config/reference/server/resources.html)
(`/{name}/{profile}/{label}/{path}`). Routes stay under version control in the Config Server
repository, and changing them needs no gateway redeploy.

## Install

```xml
<dependency>
    <groupId>ch.nexsol-tech.gateway</groupId>
    <artifactId>spring-cloud-gateway-routes-configserver</artifactId>
    <version>${spring-cloud-gateway-plugins.version}</version>
</dependency>
```

## Configuration

All properties are under `spring.cloud.gateway.server.webflux.routes-configserver`. The route
files are named by full URLs, by Config Server coordinates, or both.

```yaml
spring.cloud.gateway.server.webflux.routes-configserver:
  enabled: true
  update-interval: 30s                # omit to fetch once at startup
  # 1. Full URLs to individual route files
  urls:
    - http://localhost:8888/gateway/default/main/orders-routes.yaml
    - http://localhost:8888/gateway/default/main/billing-routes.json
  # 2. Config Server coordinates: a base "directory" plus an explicit list of files
  config-server:
    uri: http://localhost:8888        # Config Server base URI
    name: gateway                     # {name}    (application)
    profile: default                  # {profile}
    label: main                       # {label}   (git branch or tag) - set it, see below
    files:                            # each resolved as /{name}/{profile}/{label}/{file}
      - routes/orders.yaml
      - routes/billing.yaml
  # Optional: raises the buffering ceiling for these fetches alone.
  max-response-size: 2MB
```

| Property | Default | What it does |
| --- | --- | --- |
| `...routes-configserver.enabled` | `false` | Activates the source |
| `...routes-configserver.update-interval` | — | Fixed delay between two re-fetches; unset fetches once at startup |
| `...routes-configserver.urls` | — | Full URLs of individual route files |
| `...routes-configserver.config-server.uri` | — | Config Server base URI; required when `files` is set, or the context fails to start |
| `...routes-configserver.config-server.name` | — | The `{name}` coordinate (application); required when `files` is set, or the context fails to start |
| `...routes-configserver.config-server.profile` | `default` | The `{profile}` coordinate |
| `...routes-configserver.config-server.label` | — | The `{label}` coordinate (git branch or tag). Set it whenever `files` is: without a label the Config Server answers the request with its environment endpoint, not with the file, and no route is read |
| `...routes-configserver.config-server.files` | — | Files fetched under that coordinate, one request each |
| `...routes-configserver.timeout` | `30s` | How long a route file is given to be served; past it the read fails and the previous routes are kept |
| `...routes-configserver.max-response-size` | — | Largest route file read; unset keeps the ceiling of `spring.http.codecs.max-in-memory-size` |

The Config Server has **no directory-listing API**: a "directory" is the coordinates above plus
an explicit `files` list, fetched one request per file.

## Reloading

Re-fetched at startup, on `update-interval` when set, and on `/actuator/refresh` /
`/actuator/busrefresh` — see [Refreshing routes](../README.md#refreshing-routes). The files are
fetched one after the other, and one that cannot be fetched fails the whole reload: the
previous routes of every file are kept.

`/refresh` also re-binds the properties, so a file added to `config-server.files` or a URL
added to `urls` is picked up without a restart — provided the gateway reads those properties
from the Config Server. A list in its own `application.yml` still needs a redeploy.

## File format

Identical to the [file-based source](../spring-cloud-gateway-routes-files/README.md#file-format),
the format being chosen from the extension of the URL.

## Sample

[gateway-routes-all](../../spring-cloud-gateway-samples/gateway/gateway-routes-all/README.md)
— port `8210`, with the `config-server` sample on `8888`.
