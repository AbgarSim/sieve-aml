# Sieve Roadmap

Sieve started as a name screener over 25 official sanctions lists; it now reads 45 sources.
This roadmap grows it into a **risk database with matching built in**: sanctions, politically exposed persons (PEPs) and their
relatives, crime, debarment and state-owned companies, linked by ownership and family relations,
screened on the whole profile, versioned and auditable.

The work runs in four phases, in this order. Each phase ends with a gate that must hold before the
next one starts. Each milestone is one pull request; its box is ticked when it merges. Open
milestones that are partly built say what exists under **Progress**, with the pull requests.

*Status checked against `main` on 13 December 2026: phase 1 is complete, phase 2 is complete
(2.1 to 2.9), and parts of phases 3 and 4 were built ahead of order
(3.1, 3.2, 3.5, 3.7 and 4.1 to 4.6 done; 4.7 partly built).*

| Phase | Focus | Gate |
| --- | --- | --- |
| 1 | Data coverage | Risk data is stored with its sources |
| 2 | Matching quality | Accuracy is measured in CI |
| 3 | Operations | Search, exports and API keys are live |
| 4 | Compliance | Any screening decision can be explained end to end |

## Phase 1: Data coverage

Turn the flat list of sanctions rows into a linked risk database, then fill it with new kinds of
risk. The data model comes first, because PEPs, relatives and ownership cannot be stored in today's
`SanctionedEntity` record.

### Foundations

- [x] 1.1 Stable ids: every source's ids carry a source prefix, so no list can overwrite another.
- [x] 1.2 Replace on refresh: a refresh swaps out that source's whole set, so delisted entries
  disappear and are recorded as removed.
- [x] 1.3 Risk entity model: entity kinds (person, company, organisation, vessel, aircraft, crypto
  wallet, security), risk topics (sanction, sanction-linked, PEP, relative or close associate,
  crime, wanted, debarment, export control, state-owned) and relations (owner, director, family,
  associate, position held). It follows an open, widely used entity schema so data can be imported
  and exported.
- [x] 1.4 Provenance on every value: each name, date and identifier records its source, source URL,
  first seen and last seen.
- [x] 1.5 Postgres as the system of record, with the in-memory screening index built from it.

### Sanctions, done fully

- [x] 1.6 Keep fields providers already read: gender, deceased, listing reasons, vessel flag and
  tonnage.
- [x] 1.7 Crypto wallets from OFAC's digital currency addresses, as their own entity kind linked to
  the owner.
- [x] 1.8 Relations already in the lists: OFAC "linked to", UN and EU associated entities, vessel
  owners and operators.
- [x] 1.9 More sanctions and export-control lists: US BIS Entity List and Military End User list as
  their own sources, Singapore, Hong Kong, India, Kazakhstan, Argentina, and Ukraine with an API key.
  Done except where the source is out of reach: Ukraine's NSDC list waits on an API key,
  Kazakhstan's sanctions site is unreachable, and Singapore and Hong Kong republish the UN list
  that is already covered. Later additions: the UK Sanctions List in place of the closed OFSI list
  (#59), HHS-OIG exclusions and Taiwan's SHTC entity list (#60), and six more lists from Canada,
  the Netherlands, Saudi Arabia, Iraq, Lithuania and Brazil (#61).

### New risk types

- [x] 1.10 Crime, wanted and debarment: World Bank and other development bank debarments, Interpol
  red notices, FBI and Europol most wanted, US SAM exclusions.
  Done except where the source is out of reach: Interpol's robots.txt forbids fetching red notices,
  the AfDB, IDB, ADB and EBRD debarment lists sit behind bot protection, OAuth or failing downloads,
  and US SAM exclusions need an api.sam.gov key.
- [x] 1.11 PEPs from Wikidata: holders of national and regional positions (heads of state,
  ministers, members of parliament, senior judges, central bankers, military leaders), with start
  and end dates and a PEP tier per position.
- [x] 1.12 Relatives and close associates from Wikidata family and associate links, tied to their
  PEP.
- [x] 1.13 National PEP lists: the lists of prominent public functions that EU member states publish
  under AMLD5, used to decide which positions count.
- [x] 1.14 Corporate ownership from GLEIF: LEI parent and child relations, which also give a first
  set of state-owned companies.
- [x] 1.15 Sanction-linked companies: companies majority-owned by a sanctioned party (the OFAC and
  EU 50% rules), derived from the ownership data held.
- [x] 1.16 Adverse media, experimental: candidate articles from an open news index such as GDELT,
  kept separate from curated data and never treated as a match on their own.

**Gate:** every source has stable ids and drops delisted entries; PEP, crime, debarment and
ownership data are stored with provenance; the dashboard shows counts by risk topic.

## Phase 2: Matching quality

Make a hit mean something: screen on the whole profile, say why it matched, and measure accuracy on
a labelled test set.

- [x] 2.1 Fewer false positives: a lone first name no longer scores 1.0, and the name cache and
  n-gram index rebuild after every refresh.
- [x] 2.2 Name normalisation: accent folding, punctuation, transliteration from Cyrillic, Arabic,
  Chinese and other scripts, and company legal forms (LLC, OOO, GmbH) that no longer drive a match.
- [x] 2.3 Screening request v2: entity kind, name, date or year of birth, nationality and country,
  identifiers, gender, address, and a filter by risk topic.
  Done in #63 and #129: `entityType`, date of birth, place of birth, country, address,
  identifiers and gender on `/screen`, and `topics` to keep only some risk topics.
- [x] 2.4 Feature scoring: the name score plus boosts and vetoes from date of birth, country,
  identifiers and gender, with configurable weights and a named algorithm version.
  Done in #63 and #129: weights can be replaced and named per deployment, and the name is
  recorded with each screening in the audit trail.
- [x] 2.5 Score explanations: every result lists which features matched, how much each contributed,
  and which source values were compared.
  Done in #63 and #129: each evidence entry gives the outcome, the record value compared and
  its `contribution` to the score.
- [x] 2.6 Identifier matching: exact match on normalised passport, national id, IMO, LEI, SWIFT and
  wallet addresses, which counts as a strong match on its own.
  Done in #78 and #129: wallets by `/screen/wallet`, every other identifier by
  `/screen/identifier`; an exact identifier match in a name screening scores at least 0.95.
- [x] 2.7 Entity resolution at ingest: one person listed by several regimes becomes one entity with
  several sources, and manual merge or split decisions survive the next refresh.
  Done in #20, #23 and #131: the nightly snapshot and both servers group records across lists,
  screening returns one result per entity, and merge and split decisions are kept by record id.
- [x] 2.8 Candidate search at scale: blocking and the n-gram index are benchmarked against a memory
  and latency budget for millions of names.
  Done in #130: budget of p99 within 1 s and 4 GB heap at two million names, checked by
  `sieve-benchmark scale`; measured p99 870 ms and 1.6 GB.
- [x] 2.9 Evaluation set: labelled match and non-match pairs, with precision and recall checked in
  CI so a change that lowers either fails the build.
  Done in #130: 118 labelled pairs plus seeded variants and unlisted names are checked in
  every CI build against a recorded baseline; the full real-list evaluation stays a hand-run
  workflow.

**Gate:** every result carries an explanation; precision and recall are measured; screening latency
stays inside budget on the full dataset.

## Phase 3: Operations

Run Sieve like a data product: every refresh is a version, changes are published as deltas, and the
database can be searched and exported, not only screened against.

- [x] 3.1 Dataset versions: each ingest run is a numbered version, with the entities added, changed
  and removed since the last one.
  Done: the server numbers every refresh that changes the data and keeps the records it added,
  changed and removed per list, compared by content (`/api/v1/datasets`, `/api/v1/changes`); the
  audit trail records the version a screening ran against. The nightly snapshot keeps its own
  change files (#49, #52, #70, #91) and record history (#118).
- [x] 3.2 Per-source schedules and health: each source refreshes on its own cadence, and a failed
  fetch or a sharp drop in entity count raises an alert instead of loading.
  Done: each list has its own refresh cron; a failed fetch, an empty fetch or a drop of more than
  half a list keeps the previous records and raises an alert (`/api/v1/alerts`, optional webhook).
  The nightly snapshot keeps a failed list's last copy, marked stale (#75, #91).
- [x] 3.3 Both servers in step: the Spring Boot and Vert.x servers are both kept, reach the same
  sources and offer the same features, with shared logic and a check that keeps their APIs from
  drifting.
  Done: both servers pick their lists through one shared selection and load every source by
  default; risk, datasets, alerts, wallet, resolution and adverse media are on both; the Postgres
  schema, audit trail, record revisions, screening re-runs, alert decisions, customer monitoring,
  data quality reports and the onboarding scan live in a shared `sieve-store` module, and the
  Vert.x server offers them (the Postgres-backed ones when given a database). Every route in
  `docs/api/routes.tsv` is on both servers, both write the record fields in
  `docs/api/entity-fields.txt`, and each list refreshes on its own schedule on both. A test in each
  server fails when its routes or record fields drift from those files.
- [ ] 3.4 Data API: `/search` (free text and identifiers), `/entities/{id}` with relations and
  sources, `/match` v2, `/datasets` and `/changes`, in one OpenAPI spec.
- [x] 3.5 Bulk exports: JSON lines, a flat CSV of targets, an entity-schema JSON file and daily
  delta files.
  Done: every night, for the lists whose licence allows reuse, a flat CSV of targets, JSON lines,
  an entity-schema JSON lines file (records, sanctions, relations and positions as objects) and
  daily change files (#70).
- [ ] 3.6 Access control: API keys, rate limits and per-key usage counts.
- [x] 3.7 Live source checks: a scheduled job fetches every source so a change on a government site
  is caught early. The nightly run fetches all 44 reachable sources and the Sources page shows each
  list's outcome (#67, #72, #75); regulator notices are also polled during the day (#102, #104).

**Gate:** any entity can be looked up with its relations, full and delta exports can be downloaded,
each source's freshness is visible, and the API requires a key.

## Phase 4: Compliance

Give a compliance team what an auditor asks for: proof of what was screened against which data,
ongoing monitoring of customers, and a record of how every alert was handled.

- [x] 4.1 Persistent audit trail: every screening stored with its request, results, algorithm
  version and dataset version, append-only and exportable.
  Done: the Spring server stores every screening (name, batch, identifier, address, wallet and
  onboarding) append-only and hash-chained, with the numbered dataset version, export and a chain
  check (#125, #137). Reading the trail needs a bearer token and every read is logged; records
  past a set retention period are removed by a daily purge that keeps the chain verifiable. The
  Vert.x server keeps the same trail when it is given a database (`SIEVE_DATABASE_URL`).
- [x] 4.2 Reproducible results: any past screening can be re-run against the dataset version it used.
  Done: the Spring server keeps every record revision per dataset version, and
  `POST /api/v1/audit/{id}/replay` rebuilds the version a screening used, checks it against the
  version's content digest, re-runs it (name, batch, identifier, address, wallet or onboarding)
  and compares the results (#174 and its follow-up). History starts at the first run with #174.
- [x] 4.3 Ongoing monitoring: customer portfolios are re-screened against each delta, and new or
  changed hits go to a webhook.
  Done: the Spring server stores a customer portfolio, re-screens it after every new dataset
  version and logs each new, changed or removed hit, with an audit record per screening and a
  webhook per run. The site's Daily rescreen does the same for an uploaded file in the browser
  (#115).
- [x] 4.4 Alert handling: mark a hit as confirmed or false positive with a note, keep an allow list
  so cleared customers stop alerting, and optionally require a second reviewer.
  Done: the Spring server stores confirm and clear decisions on hits of audited screenings, per
  customer reference, with an optional second reviewer; a clearance in force stops the hit
  alerting in screenings and monitoring until the list changes the record, and every decision is
  in the audit trail. A hit can also get an advisory second opinion on the site (#116).
- [x] 4.5 Data quality report: per-source checks (missing names, bad dates, unresolved countries)
  published with each dataset version.
  Done: the Spring server checks every list a dataset version changes (unusable names, duplicate
  ids, impossible dates of birth, unresolved countries) against set limits, stores each report
  with the version, serves them at `/api/v1/quality` and raises a list alert when a list fails.
  The site's Quality section keeps showing field completeness and unresolved countries nightly.
- [x] 4.6 Personal data rules: PEP and relative data covers people who are not sanctioned, so it
  gets a stated legal basis, a retention policy, a removal-request process and access logging.
  Done: the docs' Personal Data page states the legal basis, retention and how to ask for
  removal; a shipped removal list is applied to every fetch (never to an official listing); the
  Spring server logs each response that returns a PEP or relative record.
- [ ] 4.7 Source licences: each source's licence and attribution is recorded and shown on entity
  pages and exports.
  **Progress:** each source's licence, terms and attribution are recorded and shown on the
  Downloads page and in the download index (#70). Missing: on entity pages, and a decision on the
  18 lists whose terms are unclear.

**Done when:** a past decision can be explained end to end (request, data version, score
explanation, reviewer decision), and monitored customers are re-screened on every delta.

## Built alongside the plan

Shipped work that no milestone above describes:

- Sanctions watch: a map-first view of what moved in sanctions, with country risk, timelines,
  ownership exposure, regulator notices, shipping layers, cities of listed addresses and share
  pictures (#84 to #111, #114, #123, #124).
- Enforcement: sanctions breach monitoring from enforcement actions and news, and breach reports
  from users, reviewed before they are published (#47, #48, #51, #53).
- Live events: regulator notices and breach news pushed during the day (#102, #104), and RSS feeds
  per country and program (#98).
- Screening tools on the site: onboarding scan with one-call screening (#80, #81), payment message
  check for pacs.008 and MT103 (#113), daily rescreen (#115), second opinion on a hit (#116),
  investigation dossier (#117), record history (#118), test data with an answer key (#119) and a
  printable screening record (#98).
- Ways in: an MCP server for AI assistants (#76), a browser extension (#120), a `SIEVE()` function
  for Google Sheets (#121, #122), and library modules prepared for Maven Central (#58).
- Behavioural risk analysis with an Apache Beam scoring pipeline (#50), and the Year in review page
  (#112).
