# gateway-filters

Exercises [spring-cloud-gateway-filters](../../../spring-cloud-gateway-filters/README.md) on
its own — port `8201`.

## Run it

```console
# from spring-cloud-gateway-samples/service-a
mvn spring-boot:run
# from here
mvn spring-boot:run
```

`service-a` on `:8080` answers the routes that let a request through: `Authorization`, and the
`maintenance-admin`, `maintenance-planned` and `maintenance-notice` routes. The closed maintenance
routes answer from the gateway itself; `convert-method` needs an internet connection to reach
httpbin.org.

Two accounts, over HTTP Basic: `user:user` holds `ROLE_READ`, `admin:admin` holds `ROLE_ADMIN`.
Basic authentication runs on every path, but only the `Authorization` routes require it.

## What to look at

| Url | Filter | What happens |
| --- | --- | --- |
| http://localhost:8201/authorization/sample | `Authorization` | `user:user` is let through; `admin:admin` is answered `403` |
| http://localhost:8201/authorization-ko/sample | `Authorization` | The route asks for an authority no account holds: every request is answered `403` |
| http://localhost:8201/maintenance/sample | `Maintenance` | Closed to everyone, answered `593` with the message |
| http://localhost:8201/maintenance-admin/sample | `Maintenance` | The same maintenance, lifted for `admin:admin`; everyone else is answered `593` |
| http://localhost:8201/maintenance-bounded/sample | `Maintenance` | A window with a known end, so the answer carries a `Retry-After` |
| http://localhost:8201/maintenance-planned/sample | `Maintenance` | The window opens in 2125, so the route is served normally |
| http://localhost:8201/maintenance-notice/sample | `Maintenance` | Answered `200` by `service-a`, with the coming window announced in the headers |
| http://localhost:8201/convert-method/anything | `ConvertHttpMethod` | A `GET` reaches httpbin.org as a `POST` |
| any response | `CorrelationId` | An `x-correlation-id` header carrying the traceId of the exchange |

```console
$ curl -u user:user http://localhost:8201/authorization/sample -i
HTTP/1.1 200 OK
x-correlation-id: 68a2f0c1d5b34e9a...

$ curl -u admin:admin http://localhost:8201/authorization/sample
{"status":403,"error":"Forbidden", ...}

$ curl http://localhost:8201/convert-method/anything | jq .method
"POST"

$ curl http://localhost:8201/maintenance/sample -i
HTTP/1.1 593 Server Error (593)
content-type: application/json
{"message":"The shop is closed until 4am.","start":null,"end":null}

$ curl http://localhost:8201/maintenance-bounded/sample -i
HTTP/1.1 593 Server Error (593)
retry-after: Sun, 02 Sep 2125 02:00:00 GMT

$ curl -u admin:admin http://localhost:8201/maintenance-admin/sample -i
HTTP/1.1 200 OK

$ curl http://localhost:8201/maintenance-notice/sample -i
HTTP/1.1 200 OK
Sunset: Sun, 01 Sep 2126 22:00:00 GMT
x-maintenance-start: 2126-09-01T22:00:00Z
x-maintenance-end: 2126-09-02T02:00:00Z
x-maintenance-message: Maintenance%20pr%C3%A9vue%20le%201er%20septembre.
```

The `Authorization` routes ask for `ROLE_READ`, not `READ`: an account built with `roles("READ")`
carries the prefix. A route authorized on JWT authorities asks for the bare value instead — see
[gateway-secured](../gateway-secured/README.md).

The `maintenance-notice` window is announced from 2017 (`notice: 40000d`) so the sample is always
inside the notice; a real one reads `notice: 3d`. Its message carries an accent, which is why it
travels percent-encoded.

## Recaptcha

Its route sits commented out in [`application.yml`](src/main/resources/application.yml), since it
needs a secret key issued by Google: uncomment it and set `RECAPTCHA_SECRET_KEY`.
`IdentityPropagation` is not exercised here.
