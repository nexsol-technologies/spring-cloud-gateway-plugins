# gateway-passive-scan

Exercises [spring-cloud-gateway-pentest-passive](../../../spring-cloud-gateway-pentest/spring-cloud-gateway-pentest-passive/README.md)
— port `8214`, with response body capture switched on.

## Run it

```console
mvn spring-boot:run
```

No infrastructure is needed: the analyser keeps its findings in memory. Send some traffic
through the gateway:

```console
curl http://localhost:8214/httpbin/get
curl "http://localhost:8214/httpbin/response-headers?token=secret"
```

The first raises a `security-headers` finding (httpbin answers without the browser-protection
headers), the `token` query parameter trips `sensitive-query`.

## What to look at

The console is in `authenticated` mode: sign in at http://localhost:8214/ui as `admin` /
`admin`, then open the URLs below in the same browser. Without that session, the
`/passive-scan/*` endpoints answer with the console's sign-in redirect or a `401`.

| Url | What it shows |
| --- | --- |
| http://localhost:8214/ui/passive-scan | The findings, with a per-severity summary and SARIF/JSON/HTML export |
| http://localhost:8214/ui/passive-scan/routes | The security score of each route |
| http://localhost:8214/passive-scan/findings | The findings as JSON |
| http://localhost:8214/passive-scan/summary | The counts of the distinct findings |
| http://localhost:8214/passive-scan/export?format=sarif | The SARIF report, for a CI code-scanning pipeline |

## Profiles

None. The sample routes `/httpbin/**` to httpbin and `/service-a/**` to `service-a` (`:8080`),
which need not be up: whatever the gateway answers is inspected.
