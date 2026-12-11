# sieve-events: live events during the day

The sanctions lists are fetched once a night. Regulators and the press publish during the day,
so this small service follows those sources on its own clock and pushes new items to the
Sanctions watch page as they appear.

| Source | What | Read every |
| --- | --- | --- |
| OFAC recent actions, FinCEN advisories, OFSI notices (GOV.UK) | Regulator notices: designations, removals, licences, advisories | 60 s |
| DOJ press releases | Criminal cases about sanctions breaches | 60 s |
| BIS news | Penalties and export or sanctions cases | 5 min |
| EU Council press releases, UN press releases and UN News (RSS) | Sanctions announcements: new listings, renewals, committee decisions | 2 min |
| GOV.UK: FCDO sanctions news, OTSI notices | UK designations and trade sanctions notices | 2 min |
| GDELT news files | News of suspected breaches, **unverified** | checked every 60 s; GDELT publishes a file every 15 min |
| Google News and Bing News searches (RSS) | News of suspected breaches, **unverified**, minutes after publication | 2 min |

Items dated within the last two days count as live, and the service keeps 48 hours of them.
Nothing here changes a list: listings and delistings still come from the nightly snapshot, and
the nightly run picks up the same notices and releases into `enforcement.json`.

## Endpoints

- `GET /events/stream`: Server-Sent Events. A `snapshot` event on connect (`{generatedAt,
  sources, items}`), then one `item` event per new item, and a comment line every 20 s to keep
  proxies from closing the stream. Browsers reconnect by themselves.
- `GET /events`: the same snapshot as JSON.
- `GET /health`: `ok`.

An item: `{id, type: NOTICE|ENFORCEMENT|NEWS, source, title, url, published?, seenAt, seeded?,
verified, programs, targets}`. `seeded` marks items that were already there when the service
started, so `seenAt` is the start time rather than when they appeared. `verified` is false for
news: it is what an article says, not a finding by any authority.

## Settings

| Variable | Default | |
| --- | --- | --- |
| `PORT` | 8080 | |
| `SIEVE_EVENTS_ORIGINS` | `https://sieveaml.org,https://www.sieveaml.org,http://localhost:5173` | Sites allowed to read it from a browser; `*` for any |
| `SIEVE_EVENTS_NOTICES_SECONDS` | 60 | 0 turns a source off |
| `SIEVE_EVENTS_DOJ_SECONDS` | 60 | |
| `SIEVE_EVENTS_BIS_SECONDS` | 300 | |
| `SIEVE_EVENTS_NEWS_SECONDS` | 60 | |
| `SIEVE_EVENTS_FEEDS_SECONDS` | 120 | EU Council, UN, FCDO, OTSI feeds |
| `SIEVE_EVENTS_NEWS_FEEDS_SECONDS` | 120 | News searches |
| `SIEVE_EVENTS_WINDOW_HOURS` | 48 | How long an item is kept |

## Run it

```sh
mvn -pl sieve-events -am package -DskipTests
java -jar sieve-events/target/sieve-events.jar
# or
docker run -p 8080:8080 ghcr.io/abgarsim/sieve-events:latest
```

The image is built and published by `.github/workflows/events.yml` on every change to main.
It needs about 300 MB of memory and one shared CPU. It must run all the time (not scale to
zero), because it reads the sources on its own clock and holds the open streams.

### Fly.io

```sh
fly launch --no-deploy --copy-config --name sieve-events   # from sieve-events/
fly deploy --image ghcr.io/abgarsim/sieve-events:latest
fly certs add events.sieveaml.org                          # then add the CNAME it prints
```

### Any server with Docker

```sh
docker run -d --restart=always -p 8080:8080 --name sieve-events ghcr.io/abgarsim/sieve-events:latest
```

Put it behind a TLS proxy such as Caddy (`events.sieveaml.org { reverse_proxy localhost:8080 }`)
and turn off response buffering for `/events/stream` if the proxy buffers.

## Turn it on in the dashboard

Set the repository variable `SIEVE_EVENTS_URL` (Settings > Secrets and variables > Actions >
Variables), for example `https://events.sieveaml.org`. The next Dashboard build passes it to
the site as `VITE_EVENTS_URL`; the Sanctions watch feed then shows a Live indicator and marks
the items seen during the day. Without the variable the site shows the nightly data only.
