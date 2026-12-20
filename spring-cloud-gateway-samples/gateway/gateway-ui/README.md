# gateway-ui

Exercises [spring-cloud-gateway-ui](../../../spring-cloud-gateway-ui/README.md) on its own —
port `8204`.

## Run it

```console
mvn spring-boot:run
```

Nothing else is needed. The routes point at httpbin.org and at the `service-a` sample, but the
views read the route *table*, not the backends: they render whether or not anything runs behind
them.

## What to look at

| View | Url | What it shows here |
| --- | --- | --- |
| Home | http://localhost:8204/ui | Uptime, one tile per figure the active views contribute, and a link to each |
| Routes | http://localhost:8204/ui/routes | The three routes declared in the properties, with their predicates, filters and metadata |
| Route tester | http://localhost:8204/ui/routes/test | Which route would handle a described request, and why |
| Traffic | http://localhost:8204/ui/metrics | The per-route figures of this instance |

With no route source plugin here, the source column of the routes view reads **Properties** on
every row; [gateway-routes-all](../gateway-routes-all/README.md) shows it with several sources.

The console shows only the views whose plugin is on the classpath
([which activates when](../../../spring-cloud-gateway-ui/README.md#the-views)), so this menu
has no Database routes, Service graph, Hub, Audit or Passive scan entry;
[gateway-full](../gateway-full/README.md) is the same console with every plugin present.

## Profiles

None.
