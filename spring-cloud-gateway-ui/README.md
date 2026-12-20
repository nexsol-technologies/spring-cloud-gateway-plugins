# spring-cloud-gateway-ui

A web console for Spring Cloud Gateway, served under `/ui`. Each plugin lights up its own view
when it is on the classpath, and the console's security chain also governs the HTTP endpoints
of the other plugins. Thymeleaf, Bootstrap, HTMX and plain CSS/JS, served as static resources:
no CDN, works offline.

![The home page of the console](doc/home-light.png)

[Try it in your browser](https://nexsol-technologies.github.io/spring-cloud-gateway-plugins/):
every view that reads JSON, in the console's own shell, over a simulated gateway with invented
traffic.

## Install

```xml
<dependency>
    <groupId>ch.nexsol-tech.gateway</groupId>
    <artifactId>spring-cloud-gateway-ui</artifactId>
    <version>${spring-cloud-gateway-plugins.version}</version>
</dependency>
```

Start the gateway and open `http://<host>:<port>/ui`.

## Configuration

All properties are under `spring.cloud.gateway.server.webflux.ui`. None is needed to run.

```yaml
spring.cloud.gateway.server.webflux.ui:
  # Put the login page in front of the console (see "Signing in").
  security:
    mode: authenticated
    user:
      name: superadmin
      password: ${ADMIN_PASSWORD}
      roles: [ADMIN]
    roles-claim: realm_access.roles
    required-roles: [ADMIN]
  openapi:
    # Take the "Test Request" button off every operation.
    try-it: false
    # Vendor extensions the OpenAPI view renders, with the label each reads under.
    extensions:
      x-roles: Required roles
      x-from-application-version: Since
  # Your own logo on the login page and the home page, in place of the neXsol lockup.
  branding:
    logo: /img/acme.png            # src/main/resources/static/img/acme.png of the application
    logo-dark: /img/acme-dark.png  # optional; without it the light one is drawn on both themes
    name: Acme
```

| Property | Default | What it does |
| --- | --- | --- |
| `...ui.security-chain-enabled` | `true` | Whether the plugin contributes its own `SecurityWebFilterChain` — see [Spring Security](#spring-security) |
| `...ui.security.mode` | `permit-all` | `authenticated` puts the login page in front of the console |
| `...ui.security.write-mode` | `auto` | The [endpoints that change the gateway](#the-endpoints-that-change-the-gateway): `auto` closes them as soon as there is a way in, `authenticated` always, `permit-all` never (they follow the mode) |
| `...ui.security.user.name` | `admin` | Name of the local user |
| `...ui.security.user.password` | — | Password of the local user; unset, no local user is declared |
| `...ui.security.user.roles` | `[ADMIN]` | Roles the local user holds |
| `...ui.security.roles-claim` | — | Dotted path the roles of a token are read from |
| `...ui.security.required-roles` | `[]` | Roles a principal must hold; empty lets any authenticated principal through |
| `...ui.security.post-logout-redirect-uri` | `{baseUrl}/ui/login?logout` | Where the provider sends the browser back to after signing it out |
| `...ui.security.oauth2.resourceserver.jwt.issuer-uri` | — | Issuer whose Bearer tokens the console accepts |
| `...ui.security.oauth2.resourceserver.jwt.audiences` | `[]` | Audiences a token of that issuer must carry one of; empty accepts any token of the issuer |
| `...ui.security.spring.security.oauth2.client.use` | `[]` | Registration ids the login page offers, out of the ones the application declared; empty offers all of them |
| `...ui.security.spring.security.oauth2.client.registration` / `.provider` | — | Client registrations of the console's own, read as the Spring Security keys they spell out; declared, they replace those of the application |
| `...ui.openapi.try-it` | `true` | Whether the OpenAPI view offers to call the operations it documents |
| `...ui.openapi.extensions.<x-name>` | — | Vendor extension rendered by the OpenAPI view, and the label it reads under |
| `...ui.branding.logo` | — | Logo drawn in place of the neXsol lockup on the login page and the home page; a path the application serves, starting with `/`, or an absolute URL |
| `...ui.branding.logo-dark` | — | The drawing for the dark theme; unset, the light one is drawn on both themes |
| `...ui.branding.name` | — | Name of the organisation, read out in place of the logo by screen readers; unset, they read `Logo` |
| `...ui.insights.enabled` | `true` | Master switch for the six [introspection views](#introspection) |
| `...ui.insights.base-path` | — | Where the Actuator endpoints are exposed, on every instance read; unset, the base path this instance's management configuration resolves to |
| `...ui.insights.timeout` | `5s` | How long an endpoint is given to answer |
| `...ui.insights.loggers-writable` | `true` | Master switch over [setting a logging level](#setting-a-logging-level); `false` closes it for everyone |
| `...ui.insights.loggers-role` | `ADMIN` | The role a principal must hold to change a level, without its `ROLE_` prefix; empty, any authenticated principal may |
| `...ui.insights.max-payload` | `8MB` | Payload ceiling per endpoint — the condition and bean reports of a full gateway run past a megabyte, where the web client stops at 256 KB |

## The views

Each view activates on its own, from what is on the classpath.

| View | Path | Activates when | Auto refresh |
| --- | --- | --- | --- |
| [Home](#home) | `/ui` | always | — |
| [Routes](#routes) | `/ui/routes` | the gateway route definition types are present | — |
| [Database routes](#database-routes-view) | `/ui/routes/db` | `spring-cloud-gateway-routes-database` is present and its `access` is not `none` | — |
| [Route tester](#route-tester) | `/ui/routes/test` | the gateway route table type is present | — |
| [Traffic](#traffic) | `/ui/metrics` | Micrometer is present and `...metrics.enabled` is not `false` | 5 s |
| [Runtime](#runtime) — *Metrics* in the menu | `/ui/metrics/instances` | as Traffic, and `...metrics.instance.enabled` is not `false` | 5 s |
| [Service graph](#service-graph) | `/ui/service-graph` | `spring-cloud-gateway-service-graph-core` is present and `...service-graph.enabled` is not `false` | 5 s |
| [Flow](#flow) | `/ui/service-graph/flow` | same as Service graph | 3 s |
| [Configuration, and five others](#introspection) | `/ui/insights/*` | Actuator is present and `...ui.insights.enabled` is not `false` | — |
| [OpenAPI](#openapi) — *Hub* in the menu | `/ui/openapi` | `spring-cloud-gateway-hub-openapi` is present and `...hub-openapi.enabled` is `true` | 15 s |
| [Audit](#audit) | `/ui/audit` | `spring-cloud-gateway-audit-core` is present and `...audit.enabled` is not `false` | 3 s |
| [Passive scan](#passive-scan) | `/ui/passive-scan` | `spring-cloud-gateway-pentest-passive` is present and `...pentest.passive.enabled` is `true` | 3 s |
| [Route scores](#passive-scan) | `/ui/passive-scan/routes` | same as Passive scan | 3 s |

**A view that refreshes on its own says so.** One *Auto* switch per view turns the polling on
and off, a pulsing **Live** badge sits beside it while it runs, and an age says how old the
figures on screen are. That age keeps counting between two reads. A read that fails leaves the
last figures on screen and turns the age red — *read failed · figures from 40s ago* — rather
than drawing an empty view; a read refused because the session ended reloads the page, which
lands on the login page. A hidden tab stops polling and reads once when it is shown again.

## The shell

* **Collapsible side menu** — the toggle in the top-left corner switches between icon+label
  and icon only, and the choice is remembered.
* **Light and dark theme** — the switch at the bottom of the menu flips the whole console,
  starting from what the operating system reports and remembering the choice. It is applied
  before the page paints, so nothing flashes light first.
* **Version** — read from the manifest of the jar the console ships in, next to the
  repository link. Absent when the classes are not read from a jar, as when running from an
  IDE.
* **Remembered controls** — the switches and drop-downs of a view are restored as they were
  last left. Search boxes are not: a query kept across page loads would hide rows without the
  reader knowing why.
* **Expand** — on [Traffic](#traffic), [Service graph](#service-graph) and [Flow](#flow), gives
  the picture the whole content column, the menu keeping its place. The same button, now
  *Exit full screen*, or Escape brings the page back.
* **Charts** — **Ctrl + scroll** zooms and drag pans; a wheel without Ctrl scrolls the page, so a
  tall chart never traps the scroll.
* **Branding** — served from `static/img` (`icon.png`, `logo.png`, and `logo-dark.png` whose
  tagline is drawn for a dark page). The lockup of the login page and of the home page can
  give way to [your own logo](#your-own-logo).

| Light | Dark | Collapsed menu |
| --- | --- | --- |
| ![The home page in the light theme](doc/home-light.png) | ![The home page in the dark theme](doc/home-dark.png) | ![The console with the side menu collapsed](doc/collapsed-light.png) |

<details>
<summary>Every other view in the dark theme</summary>

![The routes view in the dark theme](doc/routes-dark.png)
![The database routes view in the dark theme](doc/routes-db-dark.png)
![The route tester in the dark theme](doc/route-tester-dark.png)
![The traffic view in the dark theme](doc/traffic-dark.png)
![The runtime view in the dark theme](doc/instances-dark.png)
![The service graph in the dark theme](doc/service-graph-dark.png)
![The flow view in the dark theme](doc/service-flow-dark.png)
![The OpenAPI view in the dark theme](doc/openapi-dark.png)
![The audit view in the dark theme](doc/audit-dark.png)
![The passive scan view in the dark theme](doc/passive-scan-dark.png)
![The route scores view in the dark theme](doc/passive-scan-routes-dark.png)

</details>

Every screenshot comes from the
[gateway-full sample](../spring-cloud-gateway-samples/gateway/gateway-full/README.md), which
runs every plugin at once; the ones of the login page come from
[gateway-ui-secured](../spring-cloud-gateway-samples/gateway/gateway-ui-secured/README.md).
They are re-captured with [tools/console-screenshots.mjs](../tools/README.md).

## Home

An overview of the gateway: the uptime, one tile per figure contributed by the active views —
routes and their sources, calls, average latency, client errors, server errors, audited
exchanges — and a link to every view that lit up. Client and server errors get a tile each: a
wave of 404 and a backend outage call for different actions.

Any module can add a tile by declaring an `OverviewContribution` bean next to its view, under
the same condition; one that fails is dropped rather than failing the page.

```java
@Bean
OverviewContribution quotaOverviewContribution(QuotaService quotaService) {
    // label, value (already formatted), one-line detail, sort weight
    return () -> Flux.just(new OverviewStat("Quota", quotaService.used() + "%", "of the monthly budget", 60));
}
```

## Your own logo

Set `branding.logo` (example under [Configuration](#configuration)) and the login page and the
home page carry the logo of your organisation instead of the neXsol lockup. The plugins then
sign the page in a corner — "Powered by neXsol Technologies" at the foot of the login card, a
small "powered by neXsol" pill under the uptime of the home band — and nowhere else: the side
menu keeps its icon. Unset, nothing changes, signature included.

* **Where the file comes from.** A path is served by the application: Spring Boot serves
  `src/main/resources/static/` at the root, so `/img/acme.png` is `static/img/acme.png`. It
  starts with `/` and names one file — a wildcard is refused at start-up; a query string such
  as `?v=2` is allowed. The console's security chain opens that path along with the other
  assets of the login page. An absolute URL is served by whoever hosts it, and is not the
  console's to open.
* **Size.** Both pages scale the drawing to fit a box of **280 × 120 CSS pixels**: a wide
  wordmark takes the width, an emblem stacked over a name takes the height. Supply at most
  twice that, **560 × 240 pixels**, for high-density screens, cropped to the drawing — padding
  in the file is padding on the page. PNG or SVG with a transparent background, under 100 KB:
  an opaque background shows as a rectangle on the card. A logo whose text is dark needs a
  `logo-dark` drawn for a dark page.

## Routes

Every route definition the gateway resolves, **attributed to the source it was read from** —
properties, database, YAML/JSON files, OpenAPI contracts, Config Server or any third-party
locator. This is what answers "which configuration actually won" when several sources declare
routes.

![The routes view](doc/routes-light.png)

**Columns** — route (its id, with the target it resolves to under it), source, order,
predicates and filters. A predicate or filter reads the way it was declared: positional
arguments as the YAML shortcut (`Path=/api/**`), named ones as a call
(`Path(patterns=/api/**, matchTrailingSlash=true)`). A route id declared by more than one
source is badged — both definitions reach the route table, and the lowest order is matched
first. The search box narrows on route id, target or source.

**The two actions have different targets**:

| | Refresh view | Rebuild gateway routes |
| --- | --- | --- |
| Does | Re-reads the sources, re-renders this table | Publishes a `RefreshRoutesEvent`, then re-renders |
| Affects | This page only | The gateway route table used to route traffic |

What *Refresh view* picks up depends on the locator: a database or discovery source is
queried live, while a file or Config Server source serves the snapshot it last loaded — those
reload through their own plugin, never through this page.

**Export YAML** writes the routes of the sources you tick back out as a
`spring.cloud.gateway.server.webflux.routes` block, with their predicates, filters, order and
metadata. Predicates and filters take the shortcut form (`Path=/api/**`) wherever the gateway
reads it back unchanged, and the long `name`/`args` form where it would not: a named argument,
or a value holding the comma the shortcut splits on. Only *Discovery Client* is ticked to begin
with.

**This page reads its sources on every load**, so it shows what the gateway resolves *now*.
Other views use the cached inventory, refreshed in the background on every
`RefreshRoutesEvent`. A read already in flight is shared, and a source that takes more than
five seconds to answer is dropped with a warning.

**A service registering takes as long as discovery takes.** Neither action shortens it: the
discovery locator reads the registry its client holds locally, and a Eureka client refetches
that registry on its own schedule — 30 seconds by default.

### Database routes view

The page over the routes held by
[routes-database](../spring-cloud-gateway-routes/spring-cloud-gateway-routes-database/README.md):
that plugin holds the routes and decides through its `access` property what may be changed;
the console renders them.

![The database routes view](doc/routes-db-light.png)

## Route tester

Describe a request — method, path with an optional query string, headers, one `Name: value`
pair per line — and see which route would handle it. **Nothing is sent downstream**: the
request is only matched.

![The route tester](doc/route-tester-light.png)

Each route is evaluated with the predicates the gateway would apply, in the order it applies
them, and the first match wins. Each candidate is broken down predicate by predicate, so a "no
match" comes with the reason:

```
✗ no match   alpha → http://alpha.example.com        Properties   order 0
   ✓ Paths: [/alpha/**], match trailing slash: true
   ✗ Methods: [POST]
```

A `Host` header, when given, is used as the request host, so host-based and multi-tenant
routing can be tested. The tested request carries no body, and a predicate reading something
only an in-flight call has is reported as failed rather than failing the whole test.

## Traffic

Calls, average and max latency, errors and error rate per route, read through the
[metrics plugin](../spring-cloud-gateway-metrics/README.md): summary tiles, then a map, a
ranking and the exact numbers, under the coverage the figures were computed over.

![The traffic view](doc/traffic-light.png)

**4xx and 5xx are counted apart.** A 4xx is the caller being turned away (unknown path,
missing rights, malformed request); a 5xx is the gateway or the backend failing. Each has its
own tile, column and axis, and the bubble colour follows the 5xx alone, so a scanner hitting
unknown paths does not read as an outage.

**Map** — one bubble per route (ECharts), driven by a question that picks both axes:

| Question | Reads as |
| --- | --- |
| Where should I optimise? | calls × avg latency — top-right is busier *and* slower than the median route |
| Where does it break? | calls × 5xx rate — top-right fails on traffic that matters |
| Who gets rejected? | calls × 4xx rate — top-right is refused on traffic that matters |
| Which routes spike? | avg × max latency — outliers have a worst case far above their average |
| Custom… | re-opens the raw X / Y / bubble-size pickers |

Dashed lines mark the median of both axes and the quadrants are labelled in place. Only a
dozen routes are named on the plot; the tooltip names any other. **Reset zoom** puts the axes
back.

**A gateway with hundreds of routes** — one discovering its routes plots a bubble per service,
all piled in the same corner. Three controls take that apart:

| Control | What it does |
| --- | --- |
| Route filter | space-separated terms on the route id, all of which must match; a term written `-term` excludes what it matches, so `-discoveryclient` drops the discovery-locator routes |
| Show | caps the plot and the table to the busiest N routes by calls; Top 100 by default |
| Scale | `Auto` turns an axis logarithmic once its largest value is fifty times the median one, which un-stacks the cloud; `Linear` and `Logarithmic` force it either way |

The filter and the cap drive the plot, the ranking and the table; the tiles at the top stay on
the whole gateway, and the line under the plot says so whenever the two differ.

**Top 20** — what to act on is the product of the two axes of a question, which a position on
the map does not show. Each question ranks by:

| Question | Ranked by |
| --- | --- |
| Where should I optimise? | calls × average latency — the time the gateway actually spends in a route |
| Where does it break? | the absolute number of 5xx |
| Who gets rejected? | the absolute number of 4xx |
| Which routes spike? | max − average latency, the worst case above the typical one |
| Custom… | both chosen axes multiplied |

Same colours and tooltips as the map, and the caption says what the twenty add up to — *these
20 carry 87% of the time spent of the 100 routes above*. The dozen names on the map are the
head of this ranking.

**Routes** — the same data as a sortable table, with the error rate as a colour-coded badge.
Fed by `GET /ui/metrics/data` (JSON).

Routes matching `...metrics.excluded-routes` — by default the documentation routes of the
OpenAPI hub, see [the metrics README](../spring-cloud-gateway-metrics/README.md#configuration) —
are left out of the summary, the map, the table and the home page tiles.

## Runtime

Not which route carries the load, but **which instance is in trouble**: from the same provider
as [Traffic](#traffic), under the same coverage line.

![The runtime view](doc/instances-light.png)

**One row per instance, and no fleet summary**: the highest heap and the highest processor
reading rarely belong to the same instance, so the comparison is read down a column.

```
Instance            Up      Heap           CPU          Threads       GC     Files  Pools  Queue
▸ ● gateway-7f9c4   4d 2h   1.4 / 2.0 GB   34%          87 peak 112   0.4%   399    7      0
                            ▓▓▓▓▓▓▓░░░     ▓▓▓░░░░░░░                        ░░░    ▓▓▓▓▓▓▓▓▓░
▾ ● gateway-2b18d   4d 2h   0.9 / 2.0 GB   11%          81 peak 104   0.2%   377    7      0
    Route                             Pool
    service-a-route                   proxy → 323d64b065a5:8080   ▓▓▓▓▓▓▓▓▓░   47 / 50   340 ms
    petstore_updatePet, …addPet +17   proxy → c2b76b2d36a1:8443   ▓░░░░░░░░░    2 / 50     0 ms
```

`CPU`, `GC`, `Files` and `Queue` are abbreviated in the header and spelled out in its tooltip.
Every share is drawn against its own ceiling, and the dot heading a row takes the colour of
its fullest bar — amber from 70%, red from 90%. Rows are ordered by name, so they keep their
place from one refresh to the next.

**Connection pools.** A pool filling up towards a slow backend takes down every route pointing
at that address at once while the JVM still looks healthy, and nothing in the traffic view
tells that apart from a slow backend. `Pools` shows how many downstream addresses an instance
talks to over the saturation of its busiest one; opening the row lists them all, one per
connection provider and downstream address, fullest first.

**The route column** maps a pool's address back to routes. Behind Docker Swarm or Kubernetes a
pool is keyed on a container identity (`323d64b065a5:8080`), so `PoolRouteResolver` matches a
literal route URI straight from the route table and a load-balanced one (`lb://SERVICE-X`)
through the service registry. An address neither knows keeps a dash.

**The event loop line** is the WebFlux counterpart: pending tasks mean something is blocking
the loop, which slows every route down for a reason no route-level figure explains.

Pools and event loop depend on
[instrumentation the gateway leaves off](../spring-cloud-gateway-metrics/README.md#instrumentation).
While it is off, the view says so per instance and names the property to set.

## Service graph

The same traffic as [Traffic](#traffic), drawn as who calls what, read through the
[service graph plugin](../spring-cloud-gateway-service-graph/README.md).

![The service graph view](doc/service-graph-light.png)

An arrow goes from the caller to what it reached: it thickens with the number of calls and
reddens with the share answered with a 5xx. A node is sized by the calls it took part in and
coloured by how they came back — green when every one was answered, amber once some came back
4xx, red on a 5xx. Its label and tooltip say whether it is a caller or a service. A node can be
dragged to move it.

4xx and 5xx are counted apart, as on [Traffic](#traffic): each has its own tile, table column,
line in an edge's tooltip and filter switch. Only the 5xx colours an arrow and drives the error
rate.

Five ways to narrow what is drawn, all applied in the browser on the payload already fetched:

| Control | Keeps |
| --- | --- |
| Focus | One node and the edges it takes part in, the nodes listed alphabetically — clicking a node does the same |
| Keep only | The edges whose caller or callee carries the fragment |
| Min calls | The edges above a volume, for dropping the noise of a busy graph |
| 4xx | The edges that saw at least one 4xx |
| 5xx | The edges that saw at least one 5xx |

The two error switches are additive: neither on draws the whole graph, both on keep an edge
that saw either.

**Freeze layout** keeps the positions the force layout settled on: a node already drawn stays
where it is and only a new one is laid out. Off, every poll lays the whole graph out again.

**All calls** — the same edges as a sortable table, with the route each went through. Fed by
`GET /ui/service-graph/data` (JSON), with its coverage.

## Flow

The calls of the [service graph](#service-graph) laid out as they run: the callers that
reached the gateway on the left, the gateway in the middle, the services it reached on the
right. [Watch it running](https://nexsol-technologies.github.io/spring-cloud-gateway-plugins/flow.html)
on invented traffic.

![The flow view](doc/service-flow-light.png)

**A box** carries, on its strip, what the endpoint is to the gateway and what share of the
picture went through it; under it, its name and the calls it has carried. It keeps its row
while it is on the picture: a row moves only when an endpoint arrives or leaves. Nothing is
redrawn between two polls — the figures count up to their new value and light their box while
they do.

**A hop carries two colours.** Its *line* is how its last calls came back: amber or red on a
4xx or a 5xx, green again as soon as a batch comes back clean. The *box at its end* is the
worst outcome that endpoint has seen since the gateway started, and only ever gets worse — the
figures behind it are Micrometer counters, which never go down.

**Dots travel a hop when calls arrive on it**, more with more calls (growing with the square
root of the count, at most fourteen), coloured by how those calls came back. They show the
traffic since the last poll — a dot is not a call. The two legs run in order, in from the left
then on to the right: a call is counted once at each end. **The gateway's halo beats** once per
poll that carried something. Under `prefers-reduced-motion` nothing travels or beats, and the
figures are written rather than counted up to.

**The gateway is a node here** and carries the totals — calls, 4xx and 5xx — of what it
actually carried, not of what is drawn. The [graph](#service-graph) leaves it out, since it
sits on every edge. **An endpoint that both calls and is called appears on both sides**; the
graph merges the two into one node.

**Show** keeps the busiest endpoints of each column, by calls, and the legend says how many
quieter ones were left out; *Everything* puts them back. **Keep only** narrows on either
endpoint, and the **4xx** and **5xx** switches behave as on the graph. Expanded, the columns
spread over the width gained and the picture scrolls inside the card when it has more rows
than the screen has height.

Fed by the same `GET /ui/service-graph/data` as the graph, with the same coverage.

## Introspection

Six views over what this gateway is *made of*, folded under **Configuration** in the menu.
Each one reads an Actuator endpoint and draws it as a table:

| View | Path | Endpoint | Shows |
| --- | --- | --- | --- |
| Configuration | `/ui/insights/configuration` | `configprops` | The properties the gateway bound, as a folding group per prefix |
| Profile Diff | `/ui/insights/profile-diff` | `env` | Which source a value came from, and how many others declared it |
| Loggers | `/ui/insights/loggers` | `loggers` | Every logger and the level it records at |
| Beans | `/ui/insights/beans` | `beans` | Every bean, its type and what it was wired from |
| Conditions | `/ui/insights/conditions` | `conditions` | Why each auto-configuration was applied, or was not |
| Mappings | `/ui/insights/mappings` | `mappings` | The routes and handlers the gateway answers on |

![The configuration view](doc/insights-configuration-light.png)
![The loggers view](doc/insights-loggers-light.png)

The views read the endpoints over HTTP, so they show what Actuator serves and no more. A
masked value arrives masked: `configprops` and `env` answer `******` until
`management.endpoint.configprops.show-values` and `management.endpoint.env.show-values` say
otherwise. An endpoint that is not exposed is reported as unreadable, with the property that
exposes it.

**Keep only** narrows on the names each view lists, and on the message for **Conditions**,
which also narrows on the outcome: matched, not matched, or both.

**This instance is read on its loopback**, at `management.server.port` when the endpoints have
a port of their own and at the port the server bound otherwise, honouring
`management.server.address` and both base paths. Nothing is taken from the request being
served: it arrived through whatever fronts the gateway, and an instance going back out through
its own ingress gets a refused connection or a different instance.

**Another instance** is read at the address it published, which the metrics provider decides —
see
[metrics-redis](../spring-cloud-gateway-metrics/spring-cloud-gateway-metrics-redis/README.md#the-address-an-instance-publishes) —
under this instance's base path, or `insights.base-path` when set: set it when the fleet moved
its endpoints.

**The instance selector** appears once more than one instance is known, and lists what the
[runtime](#runtime) view lists. A view names an instance by id; an id that is not in that list
reads this instance instead.

## Setting a logging level

**Loggers** is the only view that writes. Each row carries the six levels as buttons, the one in
force pressed, and a last one restoring the level the application declared.

That last one re-posts the level the console first read on that instance, and clears the logger
only when it had none: posting no level to Actuator drops a logger to what its parent says, so a
logger declared `debug` would come back `info`. The button names which of the two it does, and is
disabled on a logger already at its declared level. What the console remembers is lost when it
restarts.

The write asks for an authenticated principal holding `insights.loggers-role`; an anonymous
caller is refused whatever role it carries, and `insights.loggers-writable: false` closes it for
everyone. The buttons are drawn only for a principal allowed to use them, and the write is
checked again when it arrives.

Unless one instance is picked, the level is set on **every instance** the selector lists, and the
table reports what they agree on — a logger they disagree on reads `mixed` and no level is
pressed. An instance that cannot be reached is skipped; the others are still set. The table is
then read again, since a level changes the effective level of every logger under it.

## OpenAPI

The contracts the [hub](../spring-cloud-gateway-hub-openapi/README.md) aggregates, rendered
with the bundled [Scalar](#bundled-front-end-assets), which loads no web font.

![The OpenAPI view](doc/openapi-light.png)

The page reads the list of contracts from the SpringDoc `swagger-config` endpoint — a custom
`springdoc.api-docs.path` is honoured — and offers one entry per service in the selector. The
hub rewrites each contract's `servers` to the gateway, so Scalar's request client calls the
gateway, not the service. When nothing has been aggregated, the contract of the gateway itself
is shown.

With **Auto** on, a change in the list leaves the page as it is: the count reads *list changed*
and **Refresh** is highlighted. Clicking it applies the new list, which takes Scalar back to the
first contract, the request client included.

**Vendor extensions.** Scalar renders the ones it knows (`x-internal`, `x-displayName`,
`x-badges`, `x-codeSamples`, `x-tagGroups`, the `x-enum*` family, `x-example`, `x-scalar-*`)
and drops the others. Declare each of your own under `openapi.extensions` with the label it
reads under (see [Configuration](#configuration)): an operation carrying `x-roles` then reads
`Required roles — admin, auditor`, a list shown comma-separated, an object as JSON. An
extension left out of the mapping is not shown, and adding one takes a restart. Extensions are
rendered on the document, on `info`, on a tag, on a schema and on an operation; one declared on
a path item reads on each operation under it.

**Calling the operations.** Every operation carries a *Test Request* button opening the
request client against the gateway. `openapi.try-it: false` takes it away, and the
authentication panel with it — Scalar gates that panel on the button. The routes stay reachable
the same way: what may be called is settled by the gateway's own security.

**Authentication.** The scopes ticked and the token obtained are kept in the local storage of
the console origin, so a reload keeps them. Signing out of the console removes them; a session
that merely expires leaves them in place until the next sign-out.

Which scopes come ticked is read from the `security` requirement of the document —
`security: [{ bearer-oidc: [openid, profile, email] }]` ticks those three. Only the scopes the
scheme offers are shown: those an `oauth2` scheme declares under its flow, and for an
`openIdConnect` scheme the `scopes_supported` of its discovery document.

## Audit

The tail of the exchanges the [audit plugin](../spring-cloud-gateway-audit/README.md)
captured, newest first: time, method, path, status, user, ip and trace id. A row expands into
**every** attribute collected for that exchange. Filter by status class and search across
method, path, user, ip and trace id.

![The audit view](doc/audit-light.png)

The events are copied on their way to the audit backend — the plugin's `AuditEventPublisher`
bean is wrapped in a decorator — so the view works whichever backend is configured. The tail is
an in-memory buffer of at most 500 events, cleared on restart; the backend keeps the durable
copy. Auditing must be enabled on a route or globally for anything to show up.

The console keeps its own pages, fragments and assets out of the trail — see
[audit-core](../spring-cloud-gateway-audit/spring-cloud-gateway-audit-core/README.md#where-auditing-runs).

## Passive scan

Two views over what the
[passive scan plugin](../spring-cloud-gateway-pentest/spring-cloud-gateway-pentest-passive/README.md)
found in the live traffic, grouped under **Security** in the menu. Both read the plugin's
finding store — no scan is ever issued from the console.

![The passive scan view](doc/passive-scan-light.png)

**Passive scan** lists the findings, one row per distinct problem with an occurrence count,
newest first: severity, OWASP API category, CWE, scanner, method, route, path and title. A row
expands into the rule id and confidence, the description, the remediation, a link to the
reference and the evidence the scanner recorded. Filter by severity and search across scanner,
title, route, path, category, CWE and description. Above the table, a matrix shows which of the
OWASP API Top 10 categories passive analysis can and cannot reach.

![The route scores view](doc/passive-scan-routes-light.png)

**Route scores** ranks the routes by a security score computed from their findings, worst
first, with a gauge showing the average of the routes on screen. Filter by grade, route id and
path; a row expands into the findings that cost the route its points.

With [`...pentest.store=redis`](../spring-cloud-gateway-pentest/spring-cloud-gateway-pentest-redis/README.md)
the band of both views states the coverage — `2 instances, via Redis`, or `Redis unavailable`
while Redis cannot be reached, the rows then being the last ones consolidated.

## Spring Security

When Spring Security is on the classpath, the plugin contributes its own
`SecurityWebFilterChain`, so the console keeps working behind the authentication of the
application. Nothing has to be declared.

What that chain does with the paths of the console is the **mode**: it permits them by
default, and `authenticated` puts a login page in front of them — see
[Signing in](#signing-in).

The chain permits **exactly** the paths the active views serve, never a `/ui/**` pattern: a
gateway route declared under `/ui` does not inherit the console's permissions, and a view that
is not active leaves its path closed. Each view of the console declares its endpoints and
assets through a `UiSecuredPaths` bean; another plugin declares its own through `SecuredPaths`
([below](#the-endpoints-of-the-other-plugins)).

```java
@Bean
UiSecuredPaths auditTailSecuredPaths() {
    return new UiSecuredPaths("/ui/audit", "/ui/audit/events", "/js/gateway-audit.js");
}
```

The chain is ordered at `GatewayUiSecurityAutoConfiguration.GATEWAY_UI_CHAIN_ORDER`
(`Ordered.HIGHEST_PRECEDENCE + 300`), ahead of the chains an application usually declares from
`@Order(1)`. Two escape hatches: declare your own bean named `gatewayUiSecurityWebFilterChain`,
or set `...ui.security-chain-enabled: false`.

> As with any `SecurityWebFilterChain` bean, its presence makes Spring Boot back off from its
> default "everything authenticated" chain. An application relying on that default must
> declare its own chains.

The chain is built from a `ServerHttpSecurity`, which only exists once WebFlux security is
enabled — in practice, `spring-boot-starter-security`. With the raw Spring Security jars alone
the plugin contributes nothing and the console stays under the rules of the application.

### The endpoints of the other plugins

The other plugins do not depend on this module, and this module does not know their paths:
each declares them through a `SecuredPaths` bean from
[`spring-cloud-gateway-commons`](../spring-cloud-gateway-commons/README.md#declaring-the-paths-a-plugin-serves),
and the console's chain decides what they mean.

| Kind | Declared with | What the chain does |
| --- | --- | --- |
| Read | `SecuredPaths.governed(...)` | Follows the mode: open while the console is open, behind its login once it is not |
| Open | `SecuredPaths.open(...)` | Reachable without a principal whatever the mode |
| Write, from a browser | `SecuredPaths.write(...)` | Always asks for a principal — see [below](#the-endpoints-that-change-the-gateway) |
| Write, from a client | `SecuredPaths.api(...)` | Same, and left out of the CSRF protection |

What the plugins shipped here declare:

| Endpoints | Plugin | Kind | Without this module |
| --- | --- | --- | --- |
| Swagger UI, its assets, `/swagger-config`, the aggregated contracts | hub-openapi | Read | Permitted by the plugin's own chain |
| `/v3/api-docs` and its `.json` / `.yaml` variants | hub-openapi | Open — the hub probes them itself, with no credentials to offer | Same |
| `/ui/metrics/local`, `/ui/metrics/local/instance` | metrics-discovery | Open — polled by the sibling instances, same reason | Left to the application |
| `/ui/routes/db` and its fragments | this console, over routes-database | Write, from a browser | The view is not served at all |
| `/api/gateway/routes` and the rest of the route API | routes-database | Write, from a client | Closed by the plugin's own chain |
| `/passive-scan/findings`, `/summary`, `/coverage`, `/routes`, `/export` | pentest-passive | Read | Closed by the plugin's own chain |
| `/passive-scan/findings/clear` | pentest-passive | Write, from a browser | Same |
| The MCP endpoints of the protocol in force | mcp-server | Write, from a client — unless `...mcp.security` names a user or an issuer, [then the plugin's chain answers first](../spring-cloud-gateway-mcp/spring-cloud-gateway-mcp-server/README.md#with-the-console) | Closed by the plugin's own chain |
| Its OAuth protected-resource metadata, once published | mcp-server | Open — read by a client before it holds a token | Left open by the plugin's own chain |

The chain is ordered ahead of the ones those plugins contribute for themselves, so it answers
first for the paths it takes over.

### The endpoints that change the gateway

They do not follow the mode. The chain asks for a principal — holding `required-roles` when
set — as soon as it has something to authenticate against: the local user, the user directory
of the application, or a Bearer token when an issuer is configured. When it has nothing, it
leaves them open rather than lock the deployment out of its own route management, and says so
in the logs:

```
The gateway endpoints that change its configuration are reachable without authentication:
[/api/gateway/routes, ...]. The console is open and no user directory was found ...
```

`write-mode: authenticated` closes them even then; `permit-all` makes them follow the mode
like any other path.

An open console serves no login page, so what it puts in front of those paths is HTTP Basic
against the credentials it holds, plus the Bearer tokens of the resource server when an issuer
is configured. With the mode `authenticated` they get the login page like everything else.

## Signing in

Set `security.mode: authenticated` (example under [Configuration](#configuration)) and every
path the active views serve is behind an authenticated principal; the login page and the static
assets it paints with are the only ones left open.

![The login page of the console](doc/login-light.png)

### A local user

Declared by `security.user` and held by this chain alone. It is *not* registered as a
`ReactiveUserDetailsService`, so it neither competes with nor replaces the authentication the
rest of the application is built on. The password is taken as-is when it carries the id of the
encoder that produced it (`{bcrypt}$2a$…`) and encoded at start-up otherwise. Leave it unset
and the console authenticates against whatever directory the application declared.

### An OpenID Connect provider

A button per registered provider appears on the login page, from the standard Spring Security
client registration:

```yaml
spring.security.oauth2.client:
  registration.oidc:
    client-id: gateway-console
    client-secret: ${OIDC_CLIENT_SECRET}
    scope: openid,profile,email
  provider.oidc:
    issuer-uri: https://your-idp.example.com/realms/master
```

Both ways in can be offered at once: operators sign in through the provider, and the local user
stays the way in when it is unreachable. With a provider alone and no local user, the
credentials form is left out.

On a gateway, `spring.security.oauth2.client` usually also holds the technical clients, one per
downstream realm. Three things narrow what the login page offers:

* A registration that is **not an authorization code client** is never offered: no browser
  could complete a `client_credentials` grant.
* `use` keeps only the registration ids it names, out of the ones the application declared.
* `registration` and `provider` declare the clients of the console itself and **replace** those
  of the application altogether:

  ```yaml
  spring.cloud.gateway.server.webflux.ui.security.spring.security.oauth2.client:
    use: [console]                     # or, declaring the console's own client:
    registration.console:
      client-id: gateway-console
      client-secret: ${OIDC_CLIENT_SECRET}
      client-name: Operators
      scope: openid,profile,email
    provider.console:
      issuer-uri: https://your-idp.example.com/realms/operators
  ```

  The prefix spells out the Spring keys: whatever `spring.security.oauth2.client` accepts, this
  accepts. Unlike the [resource server issuer](#a-bearer-token), an `issuer-uri` here is
  resolved at start-up, so the provider has to be answering for the gateway to come up.

The registrations of the gateway keep working for the routes that relay them. Narrowed to
nothing, the console offers no provider at all rather than falling back on the full list, and a
start-up warning says why.

What names the principal is `user-name-attribute` on the provider, wherever that provider is
declared. Keycloak issues an opaque `sub` by default, so point it at something a person
recognises or the side menu reads a UUID:

```yaml
# a provider of the application
spring.security.oauth2.client.provider.oidc.user-name-attribute: preferred_username
# a provider declared for the console
spring.cloud.gateway.server.webflux.ui.security.spring.security.oauth2.client.provider.console.user-name-attribute: preferred_username
```

### A Bearer token

Name an issuer and the endpoints of the console answer a token as well as a session, for a
script or an external dashboard reading `/ui/metrics/data` and the like. `audiences` lists what
the token's `aud` must carry one of, so a token the issuer handed out for another service is
refused:

```yaml
spring.cloud.gateway.server.webflux.ui.security.oauth2.resourceserver.jwt:
  issuer-uri: https://your-idp.example.com/realms/master
  audiences: [https://gateway.example.com/mcp]
```

This is *not* `spring.security.oauth2.resourceserver`: that property holds a single issuer for
the whole application, and on a gateway it belongs to the traffic being routed — setting it
would replace the issuer the routes depend on. `audiences` applies to the issuer named here; a
decoder the application declared keeps the audiences the application gave it.

Left unset, the console falls back on whatever `ReactiveJwtDecoder` the application declared.
An application configuring **only** the multi-tenant issuers of the
[oauth2 plugin](../spring-cloud-gateway-oauth2/README.md) declares no decoder, so the console
then quietly serves sessions alone. The issuer is asked for its keys on the first token that
arrives, never at start-up: the gateway comes up whether or not the provider is answering.

### Roles

`required-roles` narrows the console to the principals holding them, and `roles-claim` says
where a token carries its roles, as a dotted path into the claim set (`roles`,
`realm_access.roles`, `resource_access.console.roles`…). The roles read there are added to the
authorities of a Bearer token and of an OIDC session alike.

A principal signed in but holding none of them is not answered with a bare `403` — signing in
again would hand back the same roles — but sent to `/ui/forbidden`, which explains the refusal
and carries the button that ends the session:

![The page shown to a signed-in visitor holding none of the required roles](doc/forbidden-light.png)

`/ui/forbidden` and `/ui/logout` therefore require authentication but never `required-roles`,
or someone holding none could not even sign out.

### Answers, per kind of request

| Request | Unauthenticated answer |
| --- | --- |
| A page navigation | `302` to `/ui/login?unauthorized` |
| An HTMX fragment | `401` carrying `HX-Redirect`, so HTMX reloads the page instead of swapping the login form into a corner of the shell |
| Anything not accepting `text/html` — a JSON `fetch`, an `EventSource` | `401`. A script would follow a redirect and get a sign-in form instead of its data |
| A request carrying `Authorization` | `401` with `WWW-Authenticate: Bearer` |

No `Accept` header, or `*/*`, counts as a navigation, so `curl` still gets the redirect. The
login page says why it is there, reading `?unauthorized`, `?error` (credentials rejected),
`?error_oauth2` (the provider refused) and `?logout`.

Signing in resumes the navigation it interrupted. Signing out ends the session the **provider**
holds as well, through its `end_session_endpoint` — otherwise the provider would hand the same
account straight back. Two consequences: the provider must accept the console as a post-logout
destination (in Keycloak, *Valid post logout redirect URIs* covering
`<gateway>/ui/login?logout`), and this is a single sign-on session, so signing out of the
console signs out of whatever else shares it. A local user, or a provider publishing no
`end_session_endpoint`, is signed out the ordinary way.

That destination is `post-logout-redirect-uri`, where `{baseUrl}` is the scheme, host and port
the request reached the console on. Behind a proxy terminating TLS that reads `http://`; the fix
is `server.forward-headers-strategy: framework` (see [The session cookie](#the-session-cookie)),
which also puts the login redirect right. Set the property outright only when the address the
provider must see is one no header carries:

```yaml
spring.cloud.gateway.server.webflux.ui.security.post-logout-redirect-uri: https://gateway.example.com/ui/login?logout
```

### The session cookie

The console names its cookie `GATEWAY_CONSOLE_SESSION`, not `SESSION`. The gateway answers on
the same origin as the services it routes to, so under the shared name a `Set-Cookie: SESSION=`
from any of them would replace the console's cookie, and the console would hand its own to
those services on every routed request.

It goes out `HttpOnly` and `SameSite=Lax`. The console sets `Lax` itself: Spring Boot applies
`server.reactive.session.cookie.same-site` whether it is set or not, which wipes the framework's
default and sends the cookie with no `SameSite` at all. `Secure` follows the scheme of the
request, so a gateway behind a proxy terminating TLS has to be told the scheme the browser used:

```yaml
server.forward-headers-strategy: framework
```

`server.reactive.session.cookie.name` and `server.reactive.session.cookie.same-site` are
honoured when they carry a value, and `server.reactive.session.cookie.secure: true` puts the
attribute on whatever the scheme.

The cookie is scoped to the origin, not to `/ui` — the OpenID Connect round trip, the assets of
the shell and the pages of the hub all sit outside it — so a browser with the console open
attaches it to every call a routed API serves. `Cookie` is not a hop-by-hop header, so the
console takes its own cookie out of the requests the gateway sends downstream: the session id
reaches no service and no access log of theirs. Every other cookie is handed over untouched, the
session cookie of a front end included.

### Running more than one instance

WebFlux keeps sessions in memory, so the session cookie means nothing to an instance that did
not issue it: behind a load balancer, every request served by another one goes back to the
login page. Signing in through a provider fails outright — the `state` and the PKCE verifier
live in that session — and so does every form, whose CSRF token lives there too.

The console warns about this at start-up whenever it is behind its login page and finds the
sessions in memory. Give the instances a shared store rather than sticky sessions, which still
sign out everyone on an instance when it restarts — **Spring Boot's starter**, not Spring
Session's own artifact:

```xml
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-session-data-redis</artifactId>
</dependency>
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-data-redis-reactive</artifactId>
</dependency>
```

```yaml
spring.data.redis.host: ${REDIS_HOST:localhost}
spring.session:
  timeout: 30m
  data.redis.namespace: gateway:console
```

It took when the start-up warning is gone and
`redis-cli --scan --pattern 'gateway:console:*'` lists a key per session. The sign-in, the
OpenID Connect callback and the CSRF token of the forms then survive a request landing on any
instance. A single-instance gateway needs none of this.

CSRF protection is on in this mode. The forms carry the token as a hidden field, and
`gateway-ui.js` puts it on every HTMX request from the `<meta name="_csrf">` tags the shell
renders — a plugin hosting its own page inside the shell gets this for free.

## Extending the console

**A menu entry** — any `NavItem` bean in the context is collected by `GatewayUiMenu` and
rendered in the sidebar. Declare it next to the view it leads to, under the same condition, so
an entry never points at a view that is not served. The sixth argument names the group the
entry folds under; the five-argument form is the same entry with no group.

```java
@Bean
NavItem quotaNavItem() {
    // id, label, icon (SVG symbol id from the shell sprite), href, order, group
    return new NavItem("quota", "Quota", "icon-chart", "/ui/quota", 23, "Activity");
}
```

Icons reference the SVG sprite declared in `templates/dashboard/fragments/layout.html`
(`icon-home`, `icon-plugin`, `icon-route`, `icon-target`, `icon-chart`, `icon-book`,
`icon-list`, `icon-graph`, `icon-flow`, `icon-server`, `icon-shield`, `icon-award`,
`icon-gauge`, `icon-sliders`, `icon-layers`, `icon-journal`, `icon-hierarchy`, `icon-check`,
`icon-signpost`). Entries are sorted by order, then label. The built-in ones are `Home` (0),
`Routes` (5), `Database routes` (10), `Route tester` (15), `Flow` (19), `Traffic` (20),
`Metrics` (21), `Service graph` (22), `Hub` (25), `Audit` (30), `Passive scan` (30),
`Route scores` (31) and the six introspection views (40 to 45), leaving room for your own in
between. Entries carrying the same group are drawn together, and the group sits where its first
entry would have sat — `Routing` at 5, `Activity` at 19. The console ships six groups:

| Group | Holds | What it gathers |
| --- | --- | --- |
| **Routing** | [Routes](#routes), [Database routes](#database-routes-view), [Route tester](#route-tester) | What the gateway is configured to do |
| **Activity** | [Flow](#flow), [Traffic](#traffic), [Service graph](#service-graph), [Audit](#audit) | What it has carried, and what it kept of it |
| **Runtime** | [Metrics](#runtime) | The technical health of each instance |
| **OpenAPI** | [Hub](#openapi) | The contracts served through the gateway |
| **Configuration** | [The six introspection views](#introspection) | What it is made of |
| **Security** | [Passive scan, Route scores](#passive-scan) | What the traffic reveals about the API's exposure |

A group folds and remembers whether it was folded, and is rendered open when the page being read
is one of its own. Collapsed, the menu drops the headings and shows the icons on their own.

**A page inside the shell** — target the layout fragment and supply a content and a scripts
slot. The sidebar is populated by `GatewayUiModelAttributes`; the controller only sets
`activeNav` to its own entry id.

```html
<html th:replace="~{dashboard/fragments/layout :: layout('Title', ~{:: #content}, ~{:: #scripts})}">
<body>
    <div id="content"> ... page markup ... </div>
    <script id="scripts"> ... page JS (Bootstrap/HTMX already loaded) ... </script>
</body>
</html>
```

**The band a view opens with** — every view starts with the same card: the icon of its menu
entry in a circle, its name, what it shows, and, for a view reading figures from more than one
instance, the coverage line its script fills on each refresh. Open the page with the fragment
rather than a heading of your own:

```html
<div th:replace="~{dashboard/fragments/view-band :: band('icon-chart', 'Quota',
        'What each client has left of its allowance.', 'gq-coverage')}"></div>
```

The coverage is the **id** of the line, not its text: pass `''` and the line is left out. A
filter, a refresh or an auto switch goes in the card holding what it acts on, not in the band.

## Bundled front-end assets

Served from `src/main/resources/static`; nothing is fetched from a CDN at runtime.

| Library | Version | File |
| --- | --- | --- |
| [Bootstrap](https://getbootstrap.com/) | 5.3.9 | `css/bootstrap.min.css`, `js/bootstrap.bundle.min.js` |
| [htmx](https://htmx.org/) | 4.0.2 | `js/htmx.min.js` |
| [Apache ECharts](https://echarts.apache.org/) | 6.1.0 | `js/echarts.min.js` |
| [Scalar API Reference](https://github.com/scalar/scalar) (`@scalar/api-reference`) | 1.89.0 | `js/scalar.standalone.js` (4.9 MB) |

## Credits

The second version of this console takes its visual language from
[BootUI](https://github.com/jdubois/boot-ui), by Julien Dubois: the palette and its light and
dark tokens, the folding menu sections, the flow of callers through the application, and the
introspection views gathered under **Configuration**. BootUI is a development-time console for
any Spring Boot application; this one is the console of a gateway. Both can run in the same
application.

## Sample

* [gateway-ui](../spring-cloud-gateway-samples/gateway/gateway-ui/README.md) — port `8204`,
  the shell alone.
* [gateway-ui-secured](../spring-cloud-gateway-samples/gateway/gateway-ui-secured/README.md) —
  port `8213`, the console behind its login page.
* [gateway-full](../spring-cloud-gateway-samples/gateway/gateway-full/README.md) — port `8181`,
  every view lit up.
