# tools

Scripts kept for the maintenance of this repository. Nothing here ships in a jar.

## console-screenshots.mjs

Re-captures the screenshots of the gateway console that the READMEs embed —
[spring-cloud-gateway-ui/doc](../spring-cloud-gateway-ui/doc) — in both themes. A console
running with `ui.security.mode=authenticated` answers the login page to everything, which
`chrome --headless --screenshot` cannot get past: the script signs in over HTTP, hands the
session cookie to Chrome through the DevTools Protocol, and shoots each view.

Node 22 or later and a Chrome or Chromium; no package to install.

## Run it

Start the gateway you want to photograph first. The screenshots in the READMEs come from
[gateway-full](../spring-cloud-gateway-samples/gateway/gateway-full/README.md), which runs
every plugin at once:

```console
cd spring-cloud-gateway-samples/gateway/gateway-full
mvn spring-boot:run
```

Then, from the root of the repository:

```console
node tools/console-screenshots.mjs --base=http://localhost:8181            # every view
node tools/console-screenshots.mjs --base=http://localhost:8181 --views=traffic
```

It writes `<view>-light.png` and `<view>-dark.png` into `spring-cloud-gateway-ui/doc`,
overwriting what is there, and prints each file as it goes.

## Options

| Option | Default | What it does |
| --- | --- | --- |
| `--base` | `http://localhost:8181` | Where the gateway is listening |
| `--out` | `spring-cloud-gateway-ui/doc` | Where the PNGs are written |
| `--user`, `--password` | `superadmin` / `superadmin` | The console user to sign in as; ignored when the console is open |
| `--views` | every view | Comma-separated: `home`, `collapsed`, `routes`, `routes-db`, `route-tester`, `traffic`, `instances`, `service-graph`, `service-flow`, `audit`, `openapi`, `insights-configuration`, `insights-profile-diff`, `insights-loggers`, `insights-beans`, `insights-conditions`, `insights-mappings`, `passive-scan`, `passive-scan-routes`, `forbidden`, `login` |
| `--themes` | `light,dark` | Which drawings to produce |
| `--width`, `--height` | `1600`, `860` | The viewport, for the views that do not ask for one of their own |
| `--settle` | `4000` | Milliseconds a view is given to draw before it is shot |
| `--port` | `9222` | The Chrome debugging port |
| `--chrome` | found automatically | Path to the Chrome binary, or set `CHROME` |

## What it takes care of

* **The session.** It signs in at `/ui/login` with the CSRF token the form needs, and keeps
  the cookie the authentication hands back, since signing in changes the session id. A console
  answering `200` at `/ui` is open, and shot anonymously; `login` is always shot without a
  session.
* **The theme.** It emulates `prefers-color-scheme`, which the shell follows when nothing was
  stored, rather than driving the switch in the side menu.
* **The collapsed menu.** `collapsed` stores the side-menu state and reloads, so the menu is not
  caught mid-animation. It is shot light only.
* **The two states of the runtime view.** The light shot keeps every row of `instances` closed,
  for the fleet table; the dark one opens them all, for the pool tables.
* **The frame each view needs.** The five introspection views that list rows, the flow and the
  passive scan view take a taller frame, the route scores a narrower one. Those sizes live in
  the `VIEWS` table of the script; `--width` and `--height` move only the views that ask for
  nothing else.

## What it cannot take care of

The *content* of a view is whatever the gateway you pointed it at holds: a bare `gateway-full`
shows no calls, no audited exchanges and no database routes. Bring the environment up first —
the
[`eureka`](../spring-cloud-gateway-samples/eureka) and
[`service-a`](../spring-cloud-gateway-samples/service-a) samples, the `eureka` profile, the
routes in the database — and send some traffic through the gateway before shooting.

## demo-site.mjs

Assembles the console published to
[GitHub Pages](https://nexsol-technologies.github.io/spring-cloud-gateway-plugins/): every view
that reads JSON — Flow, Traffic, Service graph, Audit, Metrics, the OpenAPI hub, Passive scan,
Route scores and the six Configuration views — in the console's own shell and side menu, over a
gateway simulated in the page.

```console
node tools/demo-site.mjs --version=1.19.0        # writes target/demo-site
open target/demo-site/index.html
```

| Option | Default | What it does |
| --- | --- | --- |
| `--out` | `target/demo-site` | Where the assembled site is written; the directory is emptied first |
| `--version` | `SNAPSHOT` | The version the side menu reports |

**Nothing in those pages is a copy of the console.** The static files are the module's own;
the shell is its layout template, and each view is read out of its own template with the `th:`
attributes dropped — so a view changed in the module is a demo changed with it. The script
supplies what only a server could fill (the side menu, the band of each view, the model of the
Configuration views, the severity row of the passive scan), and fails rather than guessing when
a template no longer carries what it reads.

[tools/demo/gateway.js](demo/gateway.js) stubs `fetch` with one simulated gateway — five
routes, six callers, two instances — whose traffic advances with the clock, so every view reads
the same calls. Each page says it is a simulation.

The views a server renders — Routes, Route tester, Database routes and Home — are left out:
their markup is produced by Thymeleaf and htmx at request time. The export links of the passive
scan lead nowhere for the same reason.

Adding a view means an entry in the `VIEWS` table of the script, and an answer in
`gateway.js` for each endpoint it reads.

They are published by
[publish-demo-pages.yml](../.github/workflows/publish-demo-pages.yml), which the release
workflow calls and which can be started on its own. A deployment replaces the site whole, so
nothing else may publish to Pages.

## docs-site.mjs

Gathers the READMEs git tracks into `target/docs-src`, from which MkDocs builds the
documentation published under
[docs/](https://nexsol-technologies.github.io/spring-cloud-gateway-plugins/docs/) on the same
site, with a navigation per module and a search.

```console
node tools/demo-site.mjs                          # first: it empties target/demo-site
node tools/docs-site.mjs                          # writes target/docs-src
pip install 'mkdocs<2' 'mkdocs-material==9.*'
mkdocs build --strict -f tools/mkdocs.yml         # writes target/demo-site/docs
```

| Option | Default | What it does |
| --- | --- | --- |
| `--out` | `target/docs-src` | Where the READMEs are gathered; the directory is emptied first |

A link between READMEs and a link to a screenshot work on the site as they do on GitHub. A link
to any other file — a `docker-compose.yml`, a sample directory without a README — is pointed at
that file on GitHub, on `main`. A link to a file that does not exist fails the script, and a
link to a heading that does not exist fails `mkdocs build --strict`: write anchors the way
GitHub derives them, and both sides agree.

The site is built by the same
[publish-demo-pages.yml](../.github/workflows/publish-demo-pages.yml) as the demo pages.
