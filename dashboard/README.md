# Sieve dashboard

Public dashboard for the nightly Sieve snapshot: totals per list, a world map of sanctioned entities by nationality and address, data quality, benchmarks, and a searchable list of every record with a full data card.

Built with Vite, React 18 and TypeScript; d3-geo draws the map from Natural Earth 110m geometry (`world-atlas`, bundled). The UI design comes from Claude Design.

## Data

The site is static. At runtime it reads the files written by `sieve snapshot` from `data/` next to `index.html`:

| File | Used by |
| --- | --- |
| `overview.json` | headline numbers, type mix, risk topics, scripts, identifiers, largest programs |
| `sources.json` | sources table, source pages (with each list's description), completeness heatmap, ingest timeline |
| `countries.json` | world map, unresolved country values |
| `history.json` | sparklines and day-over-day changes (shown once there are two days) |
| `search-index.json` | search, loaded on first use |
| `entities/SOURCE/N.json` | entity profiles |
| `relations.json` | association graph on the entity page, loaded on first use |
| `enforcement.json` | Enforcement page and the Watch map: published sanctions enforcement actions (OFAC civil penalties, OFSI penalties and disclosures, FinCEN actions, DOJ criminal cases) with the programs breached and the countries they target, and news of suspected breaches (`suspected`, unverified), loaded on first use |
| `changes.json` | Watch (map and Changes by night) and the About story: per night, the records that appeared, left or changed (counts per list, the first 200 records of each kind), last 30 nights, loaded on first use |
| `seen.json` | not read by the UI: when each record was first seen and last changed, with its name and type, carried from night to night |


One entity listed by several authorities is matched across lists when the snapshot is written (by name, identifiers and date of birth); the records of such an entity share a group id (`g` in `search-index.json`), which the search folds into one result and the entity page lists as the same entity on other lists. `overview.json` counts the distinct entities in `dedup`, and each list's row in `sources.json` says in `onOtherLists` how many of its records another list also carries.

The entity page is one profile of the entity across every list that carries it: a header with its type, risk topics (sanctioned, export controlled, debarred, wanted and so on) and a one-line summary; a merged property table whose values cite the lists that state them; every listing with its program and dates; the relations the lists state, both ways; and one section per list with that list's description, its own record, reasons for listing and remarks, and the record's history. Entity records carry `topics`, `relations` (with `targetKey` when the target is a published record), `linkedFrom`, and `firstSeen`, `lastSeen` and `lastChange`; index entries carry topics in `o` unless the record is only sanctioned.

`relations.json` holds the links the lists state between published records (`f` holds the link to `t`, `r` is the kind, `l` the list's wording, `p` an ownership share, `s` and `e` the dates) and the country each linked record is placed at on the graph (`home`). The entity page folds them onto entities the same way the search does.

Politically exposed persons and their associates are counted (`byTopic` in `overview.json`, and per list in `sources.json`, whose `published` field says how many of a list's records were written) but never appear in `entities/` or the search index, so the UI shows their numbers and marks those lists as counts only.

Benchmark figures are the published results in `docs/performance/benchmarks.rst`, kept in `src/data/benchmarks.ts`.

## Develop

```bash
cd dashboard
npm install
npm run dev        # http://localhost:5173
npm run build      # static site in dist/; copy a snapshot into dist/data/ to publish
```

In dev and preview, `/data/` is served from `$SIEVE_DATA_DIR`, else `../snapshot` (the default output of `sieve snapshot --out snapshot`), else `sample/`. The sample is fictional data in the real file format, and the UI marks it as sample data.

## Demo

`demo/record.mjs` records the demo from a built site. It picks from `search-index.json` the person on OFAC SDN who is on the most other lists (the person on the most lists when none is on OFAC SDN; ties go to the most relations), drives the site in a headless Chromium with a drawn pointer and captions (the sanctions watch map as it opens, a story and a country on it, a search typed letter by letter, the profile, the association graph, the dossier, a payment check, the year in review, what changed, enforcement, the data overview, a list's page and the light theme) and records a video (`walkthrough.webm` and `.mp4`), a GIF from the search through the payment check, cut shorter, then encoded coarser, to stay under 4 MB, and a screenshot per step. With `--api` it waits for a Vert.x server to report a loaded index (start the server and let it finish loading every list before recording) and records a health call, a screening of the name as listed, a misspelling and a batch; with `--cli` it runs `sieve screen` (which fetches OFAC SDN first). Everything, with timings, goes into `manifest.json` next to the files.

The demo is not part of the published site. `.github/workflows/demo.yml`, run by hand, builds the site from the branch it runs on, serves it with `demo/serve.py` (which takes the data files from the published site), records it and commits the GIF and the step screenshots to `docs/demo/` on that branch, where the README shows them.

```bash
npm run build && npm run preview                       # in one terminal: the site on a snapshot, port 4173
npm run demo -- --site http://localhost:4173/ --api none --cli none   # in another: into dist/demo, about a minute
npm run demo -- --api http://localhost:8080 --cli ../sieve-cli/target/sieve-cli-0.1.0-SNAPSHOT.jar
```

It needs `ffmpeg` and the Chromium that `npx playwright install chromium` fetches (`PLAYWRIGHT_CHROMIUM_PATH` points it at another build).

## Onboarding scan

`#/onboard` checks a new customer in one pass: it reads a passport or ID card (the machine-readable zone, every check digit verified, or a US or Canadian licence barcode), runs a basic live face check and compares the face with the document photo, then screens the customer, the people and companies behind it and its crypto wallets against the snapshot and gives one verdict with its reasons and a case record to download.

- **Nothing leaves the browser.** The face models (`@vladmandic/face-api`) and the OCR engine (`tesseract.js`) load only when a scan starts and are served from the site under `vendor/` (copied there by `vite.config.ts`), not from a CDN.
- **Plug-in points** (`src/onboarding/types.ts`): an `IdentityProvider` reads documents and compares faces, a `ScreeningProvider` screens the profile. A host page adds its own with `window.SieveOnboarding.registerIdentityProvider(p)` or `registerScreeningProvider(p)` and picks one with `?identity=<id>` or `?screening=<id>`; `?api=https://host` screens on a Sieve server (`POST /api/v1/onboarding/screen`).
- **Embedding.** In an iframe at `#/onboard?embed=1&origin=https://your.app` the page drops the site header and posts `{ type: 'sieve-onboarding-result', record }` to that origin when a scan finishes.
- **Look-alike hints.** `scripts/face-index.mjs <data dir>` (run nightly) writes `faces.json`, face descriptors of the photos lists publish for listed people. A live face very close to one is shown as an unverified hint for a reviewer; it raises the verdict to review at most, never to match.
- **Limits.** The live check (look, turn each way, look back) is basic and not certified presentation-attack detection. Face distance under 0.5 counts as the same person, 0.5 to 0.6 as unsure. Politically exposed persons are not in the public snapshot; screen on a Sieve server to include them.

## Publish

`.github/workflows/dashboard.yml` runs nightly at 03:00 UTC: it fetches every list, writes the snapshot, builds this site and deploys it to GitHub Pages. It needs **Settings → Pages → Source: GitHub Actions**. A run with the `sources` input set builds but does not deploy.

Routes, in five sections: Screen (`/search?q=&source=&topic=&country=`, `/onboard`, `/payment?example=`, `/rescreen`, `/entity/SOURCE/id`, `/entity/SOURCE/id/dossier`), Watch (`/` with `?country=&program=&layers=&shade=&win=`, `/changes`, `/review`, `/review/YEAR`), Enforcement (`/monitoring?country=`, `/report`), Data (`/data?section=`, `/sources`, `/source/SOURCE`, `/history?q=&d=`, `/testdata`, `/downloads`) and About (`/about`, with the benchmarks); `/components` is the component sheet. Old addresses redirect: `/watch` to `/`, `/overview` and `/?section=` to `/data`. The author's photo is `public/about/abgar-simonean.jpg`; the About page shows initials until it is there.

Sieve is a screening tool, not legal advice. Official lists are authoritative.
