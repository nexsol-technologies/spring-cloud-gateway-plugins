# spring-cloud-gateway-ui

A web console for Spring Cloud Gateway, served under `/ui`. Each
plugin lights up its own view automatically when it is present on the classpath, and this is
also where the HTTP endpoints of the other plugins are governed.

![The home page of the console](doc/home-light.png)

Built with Thymeleaf, Bootstrap, HTMX and plain CSS/JS, served as static resources — no CDN,
offline friendly.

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

Nothing else to set up: start the gateway and open `http://<host>:<port>/ui`.

## The views

Each one activates on its own, from what is on the classpath, so the console only ever shows
what the application actually runs.

| View | Path | Activates when |
| --- | --- | --- |
| [Home](#home) | `/ui` | always |
| [Routes](#routes) | `/ui/routes` | the gateway route definition types are present |
| [Database routes](#database-routes-view) | `/ui/routes/db` | `spring-cloud-gateway-routes-database` is present |
| [Route tester](#route-tester) | `/ui/routes/test` | the gateway route table type is present |
| [Traffic](#traffic) | `/ui/metrics` | Micrometer is present |
| [Runtime](#runtime) — *Metrics* in the menu | `/ui/metrics/instances` | Micrometer is present and `...metrics.instance.enabled` is not `false` |
| [Service graph](#service-graph) | `/ui/service-graph` | `spring-cloud-gateway-service-graph-core` is present |
| [Flow](#flow) | `/ui/service-graph/flow` | `spring-cloud-gateway-service-graph-core` is present |
| [Configuration, and five others](#introspection) | `/ui/insights/*` | Actuator is on the classpath |
| [OpenAPI](#openapi) — *Hub* in the menu | `/ui/openapi` | `spring-cloud-gateway-hub-openapi` is present and enabled |
| [Audit](#audit) | `/ui/audit` | `spring-cloud-gateway-audit-core` is present and `...audit.enabled` is not `false` |
| [Passive scan](#passive-scan) | `/ui/passive-scan` | `spring-cloud-gateway-pentest-passive` is present and `...pentest.passive.enabled` is `true` |
| [Route scores](#passive-scan) | `/ui/passive-scan/routes` | same as above |

**A view that refreshes on its own says so.** One switch does it everywhere — *Auto*, on
[Traffic](#traffic), [Runtime](#runtime), [Flow](#flow), [OpenAPI](#openapi), [Audit](#audit),
[Passive scan](#passive-scan) and [Route scores](#passive-scan) — and the same pulsing **Live**
badge sits beside it, going away when the switch is turned off. The console does not move
figures under a reader without saying that it is doing so.

## Configuration

The console needs no configuration to run. These are the properties it reads, all under
`spring.cloud.gateway.server.webflux.ui`.

```yaml
spring.cloud.gateway.server.webflux.ui:
  # Put the login page in front of the console.
  security:
    mode: authenticated
    user:
      name: superadmin
      password: ${ADMIN_PASSWORD}
      roles: [ADMIN]
    roles-claim: realm_access.roles
    required-roles: [ADMIN]
  openapi:
    try-it: false
    extensions:
      x-roles: Required roles
      x-from-application-version: Since
  # Your own logo on the login page and the home page, in place of the neXsol lockup.
  branding:
    logo: /img/acme.png
    logo-dark: /img/acme-dark.png
    name: Acme
```

| Property | Default | What it does |
| --- | --- | --- |
| `...ui.security-chain-enabled` | `true` | Whether the plugin contributes its own `SecurityWebFilterChain` |
| `...ui.openapi.try-it` | `true` | Whether the OpenAPI view offers to call the operations it documents |
| `...ui.openapi.extensions.<x-name>` | — | Vendor extension rendered by the OpenAPI view, and the label it reads under |
| `...ui.branding.logo` | — | Logo drawn in place of the neXsol lockup on the login page and the home page; a path the application serves, starting with `/`, or an absolute URL |
| `...ui.branding.logo-dark` | — | The drawing for the dark theme; unset, the light one is drawn on both themes |
| `...ui.branding.name` | — | Name of the organisation, read out in place of the logo by screen readers; unset, they read `Logo` |

The security properties are described under [Signing in](#signing-in), which is where they
only start to matter.

## The shell

* **Collapsible side menu** — the toggle in the top-left corner switches between icon+label
  and icon only. The choice is remembered across page loads.
* **Light and dark theme** — the switch at the bottom of the menu flips the whole console,
  side menu included, starting from what the operating system reports and remembering the
  choice. It is applied before the page paints, so nothing ever flashes light first.
* **Version** — read from the manifest of the jar the console ships in, next to the
  repository link. Absent when the classes are not read from a jar, which is what running
  from an IDE does.
* **Remembered controls** — the switches and drop-downs of a view are restored as they were
  last left. Search boxes are not: a query kept across page loads would hide rows without the
  reader knowing why.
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
runs every plugin at once; the two of the login page come from
[gateway-ui-secured](../spring-cloud-gateway-samples/gateway/gateway-ui-secured/README.md).
They are re-captured with [tools/console-screenshots.mjs](../tools/README.md).

## Home

An overview of the gateway rather than a welcome text: the uptime, one tile per figure
contributed by the active views — routes and their sources, calls, average latency, client
errors, server errors, audited exchanges — and a link to every view that lit up. Client and
server errors get a tile each, because a wave of 404 and a backend outage call for different
actions.

Any module can add a tile by declaring an `OverviewContribution` bean next to its view,
guarded by the same condition; one that fails is dropped rather than failing the page.

```java
@Bean
OverviewContribution quotaOverviewContribution(QuotaService quotaService) {
    // label, value (already formatted), one-line detail, sort weight
    return () -> Flux.just(new OverviewStat("Quota", quotaService.used() + "%", "of the monthly budget", 60));
}
```

## Your own logo

Set `branding.logo` and the login page and the home page carry the logo of your organisation
where they carried the neXsol lockup. The plugins then sign the page in a corner — "Powered
by neXsol Technologies" at the foot of the login card, a small "powered by neXsol" pill under
the uptime of the home band — and nowhere else: the side menu keeps its icon. Leave the
property unset and nothing changes, signature included.

```yaml
spring.cloud.gateway.server.webflux.ui:
  branding:
    logo: /img/acme.png            # src/main/resources/static/img/acme.png of the application
    logo-dark: /img/acme-dark.png  # optional; the light one is drawn on both themes without it
    name: Acme
```

* **Where the file comes from.** A path is served by the application: Spring Boot serves
  whatever `src/main/resources/static/` holds at the root, so `/img/acme.png` is
  `static/img/acme.png`. It starts with `/` and names one file — a wildcard is refused at
  start-up; a query string such as `?v=2` is allowed. An absolute URL is served by whoever
  hosts it. A path is opened in the security chain of the console along with the other
  assets of the login page, since a logo behind the login it illustrates would never be
  drawn; a URL is not the console's to open.
* **Size.** Both pages scale the drawing to fit a box of **280 × 120 CSS pixels**: a wide
  wordmark takes the width, an emblem stacked over a name takes the height. Supply a file at
  twice that at most, **560 × 240 pixels**, for it to stay sharp on high-density screens, and
  crop it to the drawing — padding in the file is padding on the page, and a logo drawn
  small in a large canvas comes out small. PNG or SVG with a transparent background, under
  100 KB: an opaque background shows as a rectangle on the card. A logo whose text is dark
  needs a `logo-dark` drawn for a dark page; one that reads on both grounds needs nothing.

## Routes

Every route definition the gateway resolves, **attributed to the source it was read from** —
properties, database, YAML/JSON files, OpenAPI contracts, Config Server or any third-party
locator. This is what answers "which configuration actually won" when several sources declare
routes at once.

![The routes view](doc/routes-light.png)

**Columns** — route (its id, with the target it resolves to under it), source, order,
predicates and filters. A predicate or filter is rendered the way it was declared: positional
arguments read back as the YAML shortcut (`Path=/api/**`), named ones as a call
(`Path(patterns=/api/**, matchTrailingSlash=true)`). A route id declared by more than one
source is badged — both definitions do reach the route table, and the lowest order is matched
first. The search box narrows on route id, target or source.

**The two actions have different targets**, each named after what it refreshes:

| | Refresh view | Rebuild gateway routes |
| --- | --- | --- |
| Does | Re-reads the sources, re-renders this table | Publishes a `RefreshRoutesEvent`, then re-renders |
| Affects | This page only | The gateway route table used to route traffic |

What *Refresh view* picks up depends on the locator: a database or discovery source is
queried live, while a file or Config Server source serves the snapshot it last loaded — those
reload through their own plugin, never through this page.

**Export YAML** writes the routes back out as gateway configuration: pick the sources to keep
— *Discovery Client*, *Properties*, *File*, *Open Api*, whatever this gateway resolves —
and the download is the `spring.cloud.gateway.server.webflux.routes` block declaring the same
routes, with their predicates, filters, order and metadata. Predicates and filters take the
shortcut form (`Path=/api/**`) wherever the gateway reads it back as what was exported, and
the long `name`/`args` form where it would not: a named argument, or a value holding the comma
the shortcut splits on. *Discovery Client* is the one source ticked to begin with: the routes a
registry hands the gateway are the ones nobody has written down yet, and every other source is
already a file somewhere.

**This page reads its sources on every load.** It is opened to find out what the gateway
resolves *now* — a service that has just registered, a file that has just changed — and a
cached table is the one thing that cannot answer that. Other views are served from the cached
inventory instead, which is refreshed in the background on every `RefreshRoutesEvent`. A read
already in flight is shared, and a source given more than five seconds to answer is dropped
with a warning.

**A service registering takes as long as discovery takes.** Neither action here shortens it:
the discovery locator reads the registry its client holds locally, and a Eureka client refetches
that registry on its own schedule — 30 seconds by default. Between starting a service and seeing
its route, that wait is the registry's, not the console's.

### Database routes view

The page over the routes held by
[routes-database](../spring-cloud-gateway-routes/spring-cloud-gateway-routes-database/README.md),
served at `/ui/routes/db`: that plugin holds the routes, the console renders them.

![The database routes view](doc/routes-db-light.png)

What is published still follows what the plugin decides through its `access` property — under
`read-only` the page renders without the buttons that would change a route, and under `none`
it does not appear at all.

## Route tester

Describe a request — method, path with an optional query string, headers, one `Name: value`
pair per line — and see which route would handle it. **Nothing is sent downstream**: the
request is never dispatched, only matched.

![The route tester](doc/route-tester-light.png)

The verdict comes from the route table itself: each route is evaluated with the very
predicates the gateway would apply, in the very order it applies them, and the first match
wins. Each candidate is then broken down predicate by predicate, so a bare "no match" comes
with the reason:

```
✗ no match   alpha → http://alpha.example.com        Properties   order 0
   ✓ Paths: [/alpha/**], match trailing slash: true
   ✗ Methods: [POST]
```

A `Host` header, when given, is used as the request host, so host-based and multi-tenant
routing can be tested. The tested request carries no body, and a predicate reading something
only an in-flight call has is reported as failed against that predicate rather than failing
the whole test.

## Traffic

Calls, average and max latency, errors and error rate per route, read through the
[metrics plugin](../spring-cloud-gateway-metrics/README.md). The page reads top to bottom —
summary, then map, then ranking, then the exact numbers — and is headed by the coverage the
figures were computed over.

![The traffic view](doc/traffic-light.png)

**4xx and 5xx are counted apart.** A 4xx is the caller being turned away (unknown path,
missing rights, malformed request); a 5xx is the gateway or the backend failing. Summing them
would make a scanner hitting unknown paths look like an outage, so each has its own tile,
column and axis, and the bubble colour stays on the 5xx.

**Map** — one bubble per route (ECharts, vendored locally), driven by a named question that
picks the metrics of both axes:

| Question | Reads as |
| --- | --- |
| Where should I optimise? | calls × avg latency — top-right is busier *and* slower than the median route |
| Where does it break? | calls × 5xx rate — top-right fails on traffic that matters |
| Who gets rejected? | calls × 4xx rate — top-right is refused on traffic that matters |
| Which routes spike? | avg × max latency — outliers have a worst case far above their average |
| Custom… | re-opens the raw X / Y / bubble-size pickers |

Dashed lines mark the median of both axes and the quadrants are labelled in place, so a
bubble's position is readable without a legend. **Auto** polls every 5 seconds; the age beside
it says how old the figures are.

**A gateway with hundreds of routes** — one that discovers its routes plots a bubble per
discovered service, and they all pile up in the same corner. Three controls take that apart:

| Control | What it does |
| --- | --- |
| Route filter | space-separated terms on the route id, all of which must match; a term written `-term` excludes what it matches, so `-discoveryclient` drops the discovery-locator routes |
| Show | caps the plot and the table to the busiest N routes by calls; Top 100 by default |
| Scale | `Auto` turns an axis logarithmic as soon as its largest value is fifty times the median one, which is what un-stacks the cloud; `Linear` and `Logarithmic` force it either way |

**Expand** gives the plot the whole content column, the menu keeping its place; the same
button, or Escape, brings the page back.

Only a dozen routes are named on the plot — the tooltip names any other one. **Ctrl + scroll**
zooms, drag pans, **Reset zoom** puts the axes back; a wheel without ctrl is left to the page,
which is what keeps a plot this tall from trapping the scroll.
The filter and the cap drive the plot and the table together; the tiles at the top stay on
the whole gateway, and the line under the plot says so whenever the two differ.

**Top 20** — the ranking the map cannot draw. A position shows both factors of a question;
what has to be acted on is their product, and a product is a diagonal the eye does not read.
Each question ranks on its own grandeur:

| Question | Ranked by |
| --- | --- |
| Where should I optimise? | calls × average latency — the time the gateway actually spends in a route |
| Where does it break? | the absolute number of 5xx |
| Who gets rejected? | the absolute number of 4xx |
| Which routes spike? | max − average latency, the worst case above the typical one |
| Custom… | both chosen axes multiplied |

Same routes, same colours and same tooltips as the map, over the same filtered set, and the
caption says what the twenty add up to — *these 20 carry 87% of the time spent of the 100
routes above*. The dozen names the map carries are the head of that same ranking.

**Routes** — the same data as a sortable table, with the error rate as a colour-coded
badge. The view is fed by `GET /ui/metrics/data` (JSON).

Routes carrying no traffic worth reading are left out through
`...metrics.excluded-routes`, which defaults to the documentation routes of the OpenAPI hub —
see [the metrics README](../spring-cloud-gateway-metrics/README.md#configuration). The
exclusion applies to the summary, the map, the table and the home page tiles alike.

## Runtime

The other half of the metrics plugin: not which route carries the load, but **which instance
is in trouble**. Served at `/ui/metrics/instances`, from the same provider as the traffic view
and under the same coverage line, which the band states. How old the figures on screen are is
written above the table instead, next to the controls that read them again. That age keeps
counting between two refreshes: a poll that stopped answering must not leave a view looking
live.

Every polling view behaves the same way. A read that fails leaves the figures of the last one
on screen and turns the age red — *read failed · figures from 40s ago* — rather than drawing
an empty view; a read refused because the session ended loads the page again, which lands on
the login page. A tab that is hidden stops polling and reads once when it is shown again.

![The runtime view](doc/instances-light.png)

**One table, one row per instance, and no summary above it.** Behind a load balancer every
instance carries traffic and the question is always comparative — which of them is closest to a
ceiling. A figure aggregated over the fleet answers that for nobody: the highest heap and the
highest processor reading rarely belong to the same instance, so a row of maxima would describe
an instance that does not exist. Read down a column instead, the same figure on every instance
is one glance, and it stays one glance at twenty of them.

```
Instance            Up      Heap           CPU          Threads       GC     Files  Pools  Queue
▸ ● gateway-7f9c4   4d 2h   1.4 / 2.0 GB   34%          87 peak 112   0.4%   399    7      0
                            ▓▓▓▓▓▓▓░░░     ▓▓▓░░░░░░░                        ░░░    ▓▓▓▓▓▓▓▓▓░
▾ ● gateway-2b18d   4d 2h   0.9 / 2.0 GB   11%          81 peak 104   0.2%   377    7      0
    Route                             Pool
    service-a-route                   proxy → 323d64b065a5:8080   ▓▓▓▓▓▓▓▓▓░   47 / 50   340 ms
    petstore_updatePet, …addPet +17   proxy → c2b76b2d36a1:8443   ▓░░░░░░░░░    2 / 50     0 ms
```

`CPU`, `GC`, `Files` and `Queue` are abbreviated in the header and named in full in its
tooltip: spelled out they are wider than the figures under them, and the table stops fitting
the page.

Every share is drawn against its own ceiling, and the dot at the head of a row is the colour of
the fullest bar on it — amber past 70%, red past 90%. The dots sit in one column, so the
instance to open is found without reading the twenty. Rows are ordered by name, which is the
order they keep from one refresh to the next.

**The connection pools are why this view exists.** A pool filling up towards a slow backend
takes down every route pointing at that address at once, while the JVM itself still looks
perfectly healthy — nothing in the traffic view separates that from the backend being slow, and
nothing in a generic JVM dashboard shows it at all. The `Pools` column carries how many
downstream addresses an instance talks to over the saturation of its busiest one; opening the
row lists them all, one per connection provider and downstream address, fullest first.

**The route column** turns that address into something a reader knows. Behind Docker Swarm or
Kubernetes a pool is keyed on a container identity (`323d64b065a5:8080`), so
`PoolRouteResolver` maps it back: a literal route URI is matched straight from the route table,
a load-balanced one (`lb://SERVICE-X`) through the service registry. An address neither knows
keeps a dash rather than being attributed to a route it may not serve.

The event loop line is the WebFlux counterpart: pending tasks are what says something is
blocking the loop, which slows every route down for a reason no route-level figure explains.

Both sections depend on
[instrumentation the gateway leaves off](../spring-cloud-gateway-metrics/README.md#instrumentation).
When it is off the view says so, per instance, and names the property to set — an empty pool
table would otherwise read as "no downstream called yet".

## Service graph

The same traffic as the traffic view, drawn as who calls what rather than as figures per
route, read through the
[service graph plugin](../spring-cloud-gateway-service-graph/README.md).

![The service graph view](doc/service-graph-light.png)

An arrow goes from the caller to what it reached: it thickens with the number of calls and
reddens with the share answered with a 5xx. A node is sized by the calls it took part in and
coloured by how they came back — green when every one was answered, amber once some came back
4xx, red on a 5xx. What a node stands for, a caller or a service, is in its label and its
tooltip.
**Ctrl + scroll** zooms, drag pans, a node is dragged to move it; a wheel without ctrl is left
to the page, which is what keeps a picture this tall from trapping the scroll.

The 4xx and the 5xx are counted apart, the way the traffic view counts them: each has its own
tile, its own column in the table, its own line in the tooltip of an edge and its own filter
switch. Only the 5xx colours an arrow and drives the error rate — a caller asking for what it
may not have says nothing about the health of the service that refused it.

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

**Expand** gives the picture the whole content column — the menu keeps its place, the filters
keep theirs, and the description above it folds away. The same button, now reading *Exit full
screen*, or Escape, brings the page back. The [traffic](#traffic) and [flow](#flow) views carry
the same button.

**Auto** polls every 5 seconds and can be turned off; the age beside it says how old the
figures are and the *Live* badge says it is still polling.

**Freeze layout** keeps the positions the force layout settled on, so a poll or a refresh
redraws the same picture instead of shuffling it: a node already drawn is pinned where it is,
and only a node that just appeared is laid out. Off, every poll lays the whole graph out again.

**All calls** — the same edges as a sortable table, with the route each one went through. The
view is fed by `GET /ui/service-graph/data` (JSON) and states its coverage.

## Flow

The calls of the [service graph](#service-graph) laid out as they run, at
`/ui/service-graph/flow`: the callers that reached the gateway on the left, the gateway in the
middle, the services it reached on the right.

![The flow view](doc/service-flow-light.png)

A picture of it is a poor likeness of a view whose point is that it moves:
[watch it running](https://nexsol-technologies.github.io/spring-cloud-gateway-plugins/flow.html)
on invented traffic, in the console's own stylesheet and under the view's own script.

**Nothing is redrawn between two polls.** Every box, every line and every figure on them is
created once and kept, so a poll moves the numbers — which count up to the new value, and light
their box while they do — rather than replacing the picture under the reader.

**A box** carries, on its strip, what the endpoint is to the gateway and what share of the
picture went through it; under it, its name and the calls it has carried. Strip, border and
figure are tinted by the worst outcome that endpoint has ever seen: green answered, amber a
4xx, red a 5xx.

**A box keeps its row** for as long as it is on the picture. Which endpoints are drawn is
decided by their calls, under *Show*; where they sit is decided once, so a row moves only when
an endpoint arrives or leaves. Two endpoints a few calls apart would otherwise trade places
every three seconds, sliding through each other on the way.

**Dots travel a hop when calls arrive on it**, roughly as many as the square root of them and
capped at fourteen, coloured by how those calls came back. It is the traffic since the last
poll, not a replay of one request — a dot is not a call. **The two legs run in order**, in from
the left and then on to the right: a call is counted once at each end, so the dots reaching the
gateway and the dots leaving it are the same traffic.

**The halo of the gateway beats** once per poll that carried something, and a hop that carried
nothing stays still. The picture only moves when the gateway is carrying something, which is
what makes it worth watching.

**A hop carries two colours.** Its *line* is how its last calls came back: amber or red on a
4xx or a 5xx, green again as soon as a batch comes back clean. The *box at its end* is
everything that endpoint has carried since the gateway started, and only ever gets worse — the
figures behind it are Micrometer counters, which never go down. So a hop that has misbehaved
stays recognisable once its line has gone green again.

**Auto** polls every three seconds and can be turned off; the age beside it says how old the
figures are and the *Live* badge says it is still polling. Under `prefers-reduced-motion`
nothing travels, nothing beats, and the figures are written rather than counted up to.

**The gateway is a node here**, and carries the totals of the picture — calls, 4xx and 5xx.
Those are what it actually carried, not what is drawn: the cut made by *Show* hides quiet
endpoints, it does not un-count their calls. The [graph](#service-graph) leaves the gateway
out: it sits on every edge, which is what lets it count them.

**An endpoint that both calls and is called appears on both sides** — once as what it reached,
once as what reached through the gateway. The graph view merges the two into one node.

**Show** keeps the busiest endpoints of each column and says in the legend how many quieter ones
were left out; the cut is by calls. *Everything* puts them back.

**Keep only** narrows on either endpoint, and the **4xx** and **5xx** switches behave as they do
on the graph view.

**Expand** gives the picture the whole content column, the menu keeping its place; the same
button, or Escape, brings the page back. The columns spread over the width it gains, and the
picture scrolls inside the card when it has more rows than the screen has height.

Both views are fed by the same `GET /ui/service-graph/data` and state the same coverage.

## Introspection

Six views over what this gateway is *made of*, folded under **Configuration** in the menu.
Each one is an Actuator endpoint, read and drawn as a table:

| View | Path | Endpoint | Shows |
| --- | --- | --- | --- |
| Configuration | `/ui/insights/configuration` | `configprops` | The properties the gateway bound, as a folding group per prefix |
| Profile Diff | `/ui/insights/profile-diff` | `env` | Which source a value came from, and how many others declared it |
| Loggers | `/ui/insights/loggers` | `loggers` | Every logger and the level it records at |
| Beans | `/ui/insights/beans` | `beans` | Every bean, its type and what it was wired from |
| Conditions | `/ui/insights/conditions` | `conditions` | Why each auto-configuration was applied, or was not — narrowable to either outcome |
| Mappings | `/ui/insights/mappings` | `mappings` | The routes and handlers the gateway answers on |

![The configuration view](doc/insights-configuration-light.png)
![The loggers view](doc/insights-loggers-light.png)

The views read the Actuator endpoints over HTTP, so they show what Actuator serves and no
more. A masked value arrives masked: `configprops` and `env` answer `******` until
`management.endpoint.configprops.show-values` and `management.endpoint.env.show-values` say
otherwise. An endpoint that is not exposed is reported as unreadable, with the property that
exposes it.

**Keep only** narrows on the names each view lists, and on the message for **Conditions**.
**Conditions** also narrows on the outcome: matched, not matched, or both.

**This instance is read on its loopback**, at `management.server.port` when the endpoints have
a port of their own and at the port the server bound otherwise, honouring
`management.server.address` and both base paths. Nothing is taken from the request being
served: it arrived through whatever fronts the gateway, and an instance sent back out through
its own ingress to reach itself gets a refused connection or a different instance.

Another instance is read at the address it published, which the metrics provider decides — see
[metrics-redis](../spring-cloud-gateway-metrics/spring-cloud-gateway-metrics-redis/README.md#the-address-an-instance-publishes).
Nothing here can know how that instance configured its own management server, so
`insights.base-path` applies to it: set it when the fleet moved its endpoints.

**The instance selector** appears once more than one instance is known, and lists what the
[runtime](#runtime) view lists — whichever provider the metrics plugin resolved. A view names an
instance by id; an id that is not in that list reads this instance instead.

## Setting a logging level

**Loggers** is the only view that writes. Each row carries the six levels as buttons, the one in
force pressed, and a last one restoring the level the application declared.

That last one re-posts the level the console first read on that instance, and clears the logger
only when it had none. Posting no level to Actuator drops a logger to what its parent says, so a
logger declared `debug` would come back `info`. The button names which of the two it does, and is
disabled on a logger already at its declared level. What the console remembers is what its first
read saw, and it is lost when the console restarts.

The write asks for an authenticated principal holding `ADMIN`, configurable through
`loggers-role`; `loggers-writable: false` closes it for everyone. An anonymous caller is refused
whatever role it carries. The buttons are drawn only for a principal allowed to use them, and
the write is checked again when it arrives.

Unless one instance is picked, the level is set on **every instance** the selector lists, and the
table reports what they agree on — a logger they disagree on reads `mixed` and no level is
pressed. An instance that cannot be reached is skipped; the others are still set.

Setting a level re-reads the table, since it changes the effective level of every logger under
the one that was set. The page keeps its place.

All properties are under `spring.cloud.gateway.server.webflux.ui.insights`.

| Property | Default | What it does |
| --- | --- | --- |
| `...insights.enabled` | `true` | Master switch for the six views |
| `...insights.base-path` | `/actuator` | Where the endpoints are exposed |
| `...insights.timeout` | `5s` | How long an endpoint is given to answer |
| `...insights.loggers-writable` | `true` | Master switch over the write; `false` closes it for everyone |
| `...insights.loggers-role` | `ADMIN` | The role a principal must hold to change a level, without its `ROLE_` prefix. Empty, any authenticated principal may |
| `...insights.max-payload` | `8MB` | Payload ceiling — the condition and bean reports of a full gateway run past a megabyte, where the web client stops at 256 KB |

## OpenAPI

The contracts the [hub](../spring-cloud-gateway-hub-openapi/README.md) aggregates, rendered
with [Scalar](https://github.com/scalar/scalar) at `/ui/openapi`.

![The OpenAPI view](doc/openapi-light.png)

The page reads the list of contracts from the SpringDoc `swagger-config` endpoint and feeds
them to Scalar as its document sources: one entry per service in the selector. Since the hub
rewrites each contract's `servers` section to the gateway, Scalar's request client calls the
gateway and not the service directly. When nothing has been aggregated, the contract of the
gateway itself is shown. A custom `springdoc.api-docs.path` is honoured.

With **Auto** on, the list is read again every 15 seconds, and a change in it leaves the page
as it is: the count reads *list changed* and **Refresh** is highlighted. Clicking it applies
the new list, which takes Scalar back to the first contract, the request client included.

**Vendor extensions.** Scalar renders the ones it knows about (`x-internal`, `x-displayName`,
`x-badges`, `x-codeSamples`, `x-tagGroups`, the `x-enum*` family, `x-example`, `x-scalar-*`)
and drops the others — so what a service documents of its own would not be displayed. Declare
each extension with the label it reads under:

```yaml
spring.cloud.gateway.server.webflux.ui.openapi.extensions:
  x-roles: Required roles
  x-from-application-version: Since
```

An operation carrying `x-roles` then reads `Required roles — admin, auditor`: a list shown
comma-separated, an object as JSON. An extension left out of the mapping is not shown, and
adding one takes a restart. Extensions are rendered on the document, on `info`, on a tag, on a
schema and on an operation — a path item is not one of Scalar's rendering points, so an
extension declared there does not reach the operations under it.

**Calling the operations.** Every operation carries a *Test Request* button, which opens the
request client against the gateway. To take it away:

```yaml
spring.cloud.gateway.server.webflux.ui.openapi.try-it: false
```

The authentication panel goes with it — the renderer gates that panel on the button. The routes
are reached the same way with the button gone: what may be called is settled by the gateway's
own security.

**Authentication.** The scopes ticked and the token obtained are kept in the local storage of
the console origin, so a reload does not throw them away. That storage outlives the console
session, so signing out of the console removes them. A session that merely expires leaves them
in place until the next sign-out.

Which scopes come ticked is read from the `security` requirement of the document —
`security: [{ bearer-oidc: [openid, profile, email] }]` ticks those three. Only the scopes the
scheme offers are shown: those an `oauth2` scheme declares under its flow, and for an
`openIdConnect` scheme the `scopes_supported` of its discovery document.

The Scalar bundle ships with the plugin (`@scalar/api-reference` 1.75.0, 4.6 MB) and its
default web fonts are switched off, so the view works on an isolated network.

## Audit

The tail of the exchanges the [audit plugin](../spring-cloud-gateway-audit/README.md)
captured, newest first: time, method, path, status, user, ip and trace id. A row expands into
**every** attribute collected for that exchange.

![The audit view](doc/audit-light.png)

Filter by status class and search across method, path, user, ip and trace id; the **Auto**
switch polls every 3 seconds, and the age beside it says how old the rows are.

The events are read on their way to the audit backend — the plugin's `AuditEventPublisher`
bean is wrapped in a decorator that keeps a copy — so the view works whichever backend is
configured. The tail is a bounded in-memory buffer of at most 500 events, cleared on restart:
it shows the gateway's own recent traffic without querying the backend, which keeps the
durable copy. Auditing must be enabled on a route or globally for anything to show up.

The console keeps itself out of the trail: its pages, the HTMX fragments they poll and its
static assets are added to `...audit.web-filter.exclude-paths`. The exclusions are the exact
paths the active views declare, never a `/ui/**` pattern, so a gateway route declared under
`/ui` keeps being audited.

## Passive scan

Two views over what the
[passive scan plugin](../spring-cloud-gateway-pentest/spring-cloud-gateway-pentest-passive/README.md)
found in the live traffic, grouped under **Security** in the menu.

![The passive scan view](doc/passive-scan-light.png)

**Passive scan** lists the findings, collapsed to one row per distinct problem with an
occurrence count, newest first: severity, OWASP API category, CWE, scanner, method, route, path
and title. A row expands into the rule id and confidence, the description, the remediation, a
link to the reference and the evidence the scanner recorded. Filter by severity and search
across scanner, title, route, path, category, CWE and description; the **Auto** switch polls
every 3 seconds, and the age beside it says how old the rows are. Above the table, a matrix shows which of the OWASP API Top 10 categories
passive analysis can and cannot reach.

![The route scores view](doc/passive-scan-routes-light.png)

**Route scores** ranks the routes by a security score computed from their findings, worst
first, with a gauge showing the average of the routes on screen. Filter by grade, route id and
path; a row expands into the findings that cost the route its points. **Auto** polls every 3
seconds, and the age beside it says how old the scores are.

Both views read the plugin's finding store directly — no scan is ever issued from the console.
With `...pentest.store=redis` that store is the consolidated view of every instance, and the
band of both views states its coverage: `2 instances, via Redis`, or `Redis unavailable` while
Redis cannot be reached — the rows are then the last ones consolidated.

## Spring Security

When Spring Security is on the classpath, the plugin contributes its own
`SecurityWebFilterChain` so the console keeps working behind the authentication of the
application. Nothing has to be declared.

What that chain does with the paths of the console is the **mode**: it permits them by
default, and `authenticated` puts a login page in front of them instead — see
[Signing in](#signing-in).

The chain permits **exactly** the paths the active views serve, never a `/ui/**` pattern: a
gateway route declared under `/ui` must not inherit the console permissions, and a view that
is not active leaves its path closed. Each view declares its own endpoints and assets through
a `UiSecuredPaths` bean, and a plugin hosting its own page inside the shell does the same:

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

The console is also where the other plugins have their HTTP endpoints governed. They do not
depend on this module, and this module does not know their paths: each declares them through a
`SecuredPaths` bean from
[`spring-cloud-gateway-commons`](../spring-cloud-gateway-commons/README.md), and the chain
above decides what they mean.

| Kind | Declared with | What the chain does |
| --- | --- | --- |
| Read | `SecuredPaths.governed(...)` | Follows the mode: open while the console is open, behind its login once it is not |
| Open | `SecuredPaths.open(...)` | Reachable without a principal whatever the mode |
| Write, from a browser | `SecuredPaths.write(...)` | Always asks for a principal — see the write mode below |
| Write, from a client | `SecuredPaths.api(...)` | Same, and left out of the CSRF protection |

What the plugins shipped here declare:

| Endpoints | Plugin | Kind | Without this module |
| --- | --- | --- | --- |
| Swagger UI, its assets, the aggregated contracts | hub-openapi | Read | Permitted by the plugin's own chain |
| `/v3/api-docs` and its `.json` / `.yaml` variants | hub-openapi | Open — the hub probes them itself, with no credentials to offer | Same |
| `/ui/metrics/local`, `/ui/metrics/local/instance` | metrics-discovery | Open — polled by the sibling instances, same reason | Left to the application |
| `/ui/routes/db` and its fragments | this console, over routes-database | Write, from a browser | The view is not served at all |
| `/api/gateway/routes` and the rest of the route API | routes-database | Write, from a client | Closed by the plugin's own chain |
| `/passive-scan/findings`, `/summary`, `/coverage`, `/routes`, `/export` | pentest-passive | Read | Closed by the plugin's own chain |
| `/passive-scan/findings/clear` | pentest-passive | Write, from a client | Same |

The chain is ordered ahead of the ones those plugins contribute for themselves, so it answers
first for the paths it takes over. A gateway assembled without this module keeps whatever each
plugin declares on its own.

### The endpoints that change the gateway

They do not follow the mode. Publishing a console without a login is a decision an operator
makes; publishing an API that reconfigures the routing table without one is not. The chain
asks for a principal as soon as it has something to authenticate against — the local user, the
user directory of the application, or a Bearer token when an issuer is configured — and says
so in the logs when it has nothing:

```
The gateway endpoints that change its configuration are reachable without authentication:
[/api/gateway/routes, ...]. The console is open and no user directory was found ...
```

Closing a door with no key behind it would lock a deployment out of its own route management,
so that case stays open and visible rather than broken. `write-mode` is the way out:

```yaml
spring.cloud.gateway.server.webflux.ui.security:
  # auto (default): close them as soon as there is a way in
  # authenticated:  close them whether or not there is
  # permit-all:     treat them as any other path, and follow the mode
  write-mode: authenticated
```

An open console serves no login page, so what it puts in front of those paths is HTTP Basic
against the credentials it holds, plus the Bearer tokens of the resource server when an issuer
is configured. Turning the mode to `authenticated` gives them the login page like everything
else.

## Signing in

The console can carry its own login page rather than borrowing the authentication of the
application. One property switches it on:

```yaml
spring.cloud.gateway.server.webflux.ui.security:
  mode: authenticated
  user:
    name: superadmin
    password: ${ADMIN_PASSWORD}
```

Every path the active views serve is then behind an authenticated principal; the login page
and the static assets it paints with are the only ones left open.

![The login page of the console](doc/login-light.png)

All properties are under `spring.cloud.gateway.server.webflux.ui.security`.

| Property | Default | What it does |
| --- | --- | --- |
| `...ui.security.mode` | `permit-all` | `authenticated` puts the login page in front of the console |
| `...ui.security.write-mode` | `auto` | How the endpoints that change the gateway are treated: `auto` closes them as soon as there is a way in, `authenticated` always, `permit-all` never |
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

### A local user

Declared by the properties above and held by this chain alone. It is *not* registered as a
`ReactiveUserDetailsService`, so it neither competes with nor replaces the authentication the
rest of the application is built on. The password is taken as-is when it carries the id of the
encoder that produced it (`{bcrypt}$2a$…`) and encoded at start-up otherwise. Leave it unset
and the console authenticates against whatever directory the application declared.

### An OpenID Connect provider

Nothing to configure beyond the standard Spring Security client registration — a button per
registered provider appears on the login page on its own:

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
credentials form is left out rather than shown unable to succeed.

On a gateway, though, `spring.security.oauth2.client` rarely holds the console alone — it is
where the technical clients live, one per downstream realm, and a button per one of those is a
list of internal plumbing shown to whoever opens the console. Three things narrow it:

* A registration that is **not an authorization code client** is never offered: a button
  starting a `client_credentials` grant is one no browser could complete.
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

  The prefix spells out the Spring keys on purpose: whatever `spring.security.oauth2.client`
  accepts, this accepts, so a registration moves from one to the other by moving the lines.
  Unlike the resource server issuer below, an `issuer-uri` here is resolved at start-up, so the
  provider has to be answering for the gateway to come up.

Left out of the console's chain does not mean left out of the application: the registrations of
the gateway keep working for the routes that relay them. Narrowed to nothing, the console
offers no provider at all rather than falling back on the list it was told to leave out, and a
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
script or an external dashboard reading `/ui/metrics/data` and the like:

```yaml
spring.cloud.gateway.server.webflux.ui.security.oauth2.resourceserver.jwt:
  issuer-uri: https://your-idp.example.com/realms/master
```

This is deliberately *not* `spring.security.oauth2.resourceserver`. That property holds a
single issuer for the whole application, and on a gateway it belongs to the traffic being
routed — setting it would replace the issuer the routes depend on.

A valid token of the issuer is not necessarily one meant for this gateway: `audiences` lists
what its `aud` must carry one of, and a token the issuer handed out for another service is
refused. It applies to the issuer named here; a decoder the application declared keeps the
audiences the application gave it.

```yaml
spring.cloud.gateway.server.webflux.ui.security.oauth2.resourceserver.jwt:
  issuer-uri: https://your-idp.example.com/realms/master
  audiences: [https://gateway.example.com/mcp]
```

Left unset, the console falls back on whatever `ReactiveJwtDecoder` the application already
declared. An application configuring **only** the multi-tenant issuers of the
[oauth2 plugin](../spring-cloud-gateway-oauth2/README.md) declares no decoder at all, so the
console then quietly serves sessions alone. The issuer is asked for its keys on the first token
that arrives, never at start-up: the gateway comes up whether or not the provider is answering.

### Roles

`required-roles` narrows the console to the principals holding them, and `roles-claim` says
where a token carries its roles, as a dotted path into the claim set (`roles`,
`realm_access.roles`, `resource_access.console.roles`…). The roles read there are added to the
authorities of a Bearer token and of an OIDC session alike.

```yaml
spring.cloud.gateway.server.webflux.ui.security:
  roles-claim: realm_access.roles
  required-roles: [ADMIN]
```

Left empty, any authenticated principal is let through. A principal signed in but holding none
of them is not answered with a bare `403` — signing in again would hand back the same roles —
but sent to `/ui/forbidden`, which explains the refusal and carries the button that ends the
session:

![The page shown to a signed-in visitor holding none of the required roles](doc/forbidden-light.png)

`/ui/forbidden` and `/ui/logout` are therefore behind *authentication* and never behind
`required-roles`: gating them on the roles would trap someone who holds none, unable even to
sign out.

### Answers, per kind of request

| Request | Unauthenticated answer |
| --- | --- |
| A page navigation | `302` to `/ui/login?unauthorized` |
| An HTMX fragment | `401` carrying `HX-Redirect`, so HTMX reloads the page instead of swapping the login form into a corner of the shell |
| Anything not accepting `text/html` — a JSON `fetch`, an `EventSource` | `401`. A script cannot read a redirect: it would follow it and get a sign-in form instead of its data |
| A request carrying `Authorization` | `401` with `WWW-Authenticate: Bearer` |

No `Accept` header, or `*/*`, counts as a navigation, so `curl` still gets the redirect. The
login page says why it is there, reading `?unauthorized`, `?error` (credentials rejected),
`?error_oauth2` (the provider refused) and `?logout`.

Signing in resumes the navigation it interrupted. Signing out ends the session the **provider**
holds as well, through its `end_session_endpoint` — without that, the provider would hand the
same account straight back on the next sign-in. Two things follow: the provider must accept the
console as a post-logout destination (in Keycloak, *Valid post logout redirect URIs* covering
`<gateway>/ui/login?logout`), and this is a single sign-on session, so an operator signing out
of the console signs out of whatever else shares it. A local user, or a provider publishing no
`end_session_endpoint`, is signed out the ordinary way.

That destination is `post-logout-redirect-uri`, `{baseUrl}/ui/login?logout` by default, where
`{baseUrl}` is the scheme, host and port the request reached the console on. Behind a proxy
terminating TLS that reads `http://`, and the fix is `server.forward-headers-strategy:
framework` (see [The session cookie](#the-session-cookie)), which also puts the login redirect
right. Set the property outright only when the address the provider must see is one no header
carries:

```yaml
spring.cloud.gateway.server.webflux.ui.security.post-logout-redirect-uri: https://gateway.example.com/ui/login?logout
```

### The session cookie

The console names its cookie `GATEWAY_CONSOLE_SESSION`, not the `SESSION` every Spring
application uses. The gateway answers on the same origin as the services it routes to, so under
the shared name a `Set-Cookie: SESSION=` coming back from any of them would land on the browser
as the cookie of the console, and the console would hand its own to those services on every
routed request.

It goes out `HttpOnly` and `SameSite=Lax`. The attribute is the console's doing: Spring Boot
applies `server.reactive.session.cookie.same-site` whether it is set or not, which wipes the
`Lax` the framework defaults to and sends the cookie with no `SameSite` at all. `Secure` follows
the scheme of the request, so a gateway behind a proxy terminating TLS has to be told that the
scheme it serves is not the one the browser used:

```yaml
server.forward-headers-strategy: framework
```

An application that decides for itself keeps what it set: `server.reactive.session.cookie.name`
and `server.reactive.session.cookie.same-site` are honoured when they carry a value, and
`server.reactive.session.cookie.secure: true` puts the attribute on whatever the scheme.

The cookie is scoped to the origin, not to `/ui` — the OpenID Connect round trip, the assets of
the shell and the pages of the hub all sit outside it — so a browser with the console open
attaches it to every call a routed API serves. `Cookie` is not a hop-by-hop header, so the
console takes its own cookie out of the requests the gateway sends downstream: the id an
operator signed in with reaches no service and no access log of theirs, and it stops surfacing
in penetration tests aimed at the APIs. Every other cookie is handed over untouched, the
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
`redis-cli --scan --pattern 'gateway:console:*'` lists a key per session. From then on the
session cookie is worth the same on every instance, and the sign-in, the OpenID Connect
callback and the CSRF token of the forms all survive a request landing anywhere. A
single-instance gateway needs none of this, which is why the plugin asks for nothing and only
warns.

CSRF protection is on in this mode, since the console is then behind a session cookie. The
forms carry the token as a hidden field, and `gateway-ui.js` puts it on every HTMX request from
the `<meta name="_csrf">` tags the shell renders — a plugin hosting its own page inside the
shell gets this for free.

## Extending the console

**A menu entry** — any `NavItem` bean in the context is collected by `GatewayUiMenu` and
rendered in the sidebar. Declare it next to the view it leads to, under the same condition, so
an entry never points at a view that is not served:

```java
@Bean
NavItem routesNavItem() {
    // id, label, icon (SVG symbol id from the shell sprite), href, order
    return new NavItem("routes", "Database routes", "icon-plugin", "/ui/routes/db", 10);
}
```

Icons reference the SVG sprite declared in `templates/dashboard/fragments/layout.html`
(`icon-home`, `icon-plugin`, `icon-route`, `icon-target`, `icon-chart`, `icon-book`,
`icon-list`, `icon-graph`, `icon-flow`, `icon-server`, `icon-shield`, `icon-award`,
`icon-gauge`). The built-in entries are ordered
`home` (0), `Routes` (5), `Database routes` (10), `Route tester` (15), `Flow` (19), `Traffic`
(20), `Metrics` (21), `Service graph` (22), `Hub` (25) and `Audit` (30), leaving room for
your own in between. A group sits where its first entry would have sat, so `Routing` opens at 5
and `Activity` at 19.

**A menu group** — a sixth argument names the heading the entry folds under. Entries carrying
the same name are drawn together under it, and the group as a whole sits where its first entry
would have sat, so an entry joins a group without any of them knowing about the others:

```java
@Bean
NavItem quotaNavItem() {
    return new NavItem("quota", "Quota", "icon-chart", "/ui/quota", 23, "Activity");
}
```

The five-argument form is the same entry with no group. The console ships six groups:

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
slot. The sidebar is populated automatically by `GatewayUiModelAttributes`; the controller only
sets `activeNav` to its own entry id.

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
        'What each client has left of its allowance.', 'gq-coverage', ~{})}"></div>
```

The coverage is the **id** of the line, not its text: pass `''` and the line is left out.
Nothing else belongs in the band: a filter, a refresh, an auto switch go in the card holding
what they act on, which is where every view puts them.

## Samples

[gateway-ui](../spring-cloud-gateway-samples/gateway/gateway-ui/README.md) — port `8204`, the
shell alone.
[gateway-ui-secured](../spring-cloud-gateway-samples/gateway/gateway-ui-secured/README.md) —
port `8213`, the console behind its login page.
[gateway-full](../spring-cloud-gateway-samples/gateway/gateway-full/README.md) — port `8181`,
every view lit up.

## Bundled front-end assets

The console serves its front-end libraries from `src/main/resources/static`; nothing is fetched
from a CDN at runtime.

| Library | Version | File |
| --- | --- | --- |
| [Bootstrap](https://getbootstrap.com/) | 5.3.8 | `css/bootstrap.min.css`, `js/bootstrap.bundle.min.js` |
| [htmx](https://htmx.org/) | 4.0.0 | `js/htmx.min.js` |
| [Apache ECharts](https://echarts.apache.org/) | 6.1.0 | `js/echarts.min.js` |
| [Scalar API Reference](https://github.com/scalar/scalar) | 1.75.0 | `js/scalar.standalone.js` |

## Credits

The second version of this console takes its visual language from
[BootUI](https://github.com/jdubois/boot-ui), by Julien Dubois: the palette and its light and
dark tokens, the folding menu sections, the flow of callers through the application, and the
introspection views gathered under **Configuration**.

BootUI is a development-time console for any Spring Boot application. This one is the console of
a gateway, and adds what a gateway carries: its routes, the traffic through them, and who called
what. Both can run in the same application.
