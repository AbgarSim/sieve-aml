# Instructions for AI coding agents

This file is for AI coding agents and LLM-based tools working on Sieve (Claude Code, Codex,
Copilot, Cursor, Gemini, Aider and others that read `AGENTS.md`). People read it too: it is the
short version of [CONTRIBUTING.md](CONTRIBUTING.md), which stays the full reference. Where the
two differ, CONTRIBUTING.md wins; fix this file in the same pull request.

## What Sieve is

An open-source (MIT) sanctions and AML screening platform: it downloads official sanctions,
PEP, debarment and wanted lists from their publishers, normalises them into one model, matches
names and other details against them, and serves the results through a CLI, two REST servers,
an MCP server and a static dashboard published nightly at <https://sieveaml.org>.

Java 21, Maven multi-module, package root `dev.sieve`. The dashboard is Vite, React and
TypeScript under `dashboard/`.

## Modules

| Module | What it holds |
| --- | --- |
| `sieve-core` | Domain records (`SanctionedEntity`, `ListSource`, ...), entity index, match SPI. Depends on `slf4j-api` only. |
| `sieve-address` | Address parsing and normalisation (optional libpostal JNI binding). |
| `sieve-ingest` | One `ListProvider` per list in `dev.sieve.ingest.<code>`, `SourceCatalog`, `ProviderRegistry`. |
| `sieve-match` | Matching engines (exact, Jaro-Winkler, Double Metaphone, token), name normalisation, evidence scoring. |
| `sieve-risk` | Behavioural risk scoring of a subject's transactions. |
| `sieve-store` | PostgreSQL schema and stores shared by both servers (audit trail, compliance records). |
| `sieve-spring-server` | Spring Boot REST API. |
| `sieve-server` | Vert.x REST API. Both servers are kept; a new server feature should work on both. |
| `sieve-cli` | picocli CLI: `fetch`, `screen`, `stats`, `export`, `snapshot`, `media`. `snapshot` writes the dashboard data. |
| `sieve-mcp` | Model Context Protocol server over the nightly published data (stdio and Streamable HTTP). |
| `sieve-events` | Small always-on service pushing intraday regulator and enforcement items as Server-Sent Events. |
| `sieve-beam` | Apache Beam pipeline that screens and risk-scores transaction batches. |
| `sieve-benchmark` | JMH and real-data benchmarks, matching evaluation. |
| `dashboard/` | The public site and the demo recorder. |
| `extension/`, `sheets/` | Browser extension and Google Sheets add-on that call the public API. |
| `docs/` | Sphinx documentation with Doxygen Java API pages. |

Dependencies point one way: core at the bottom; address, ingest and match depend on core and not
on each other; servers, CLI and tools sit on top. Do not add a dependency to `sieve-core` or make
`sieve-match` depend on `sieve-ingest` without an issue first.

## Set up and build

Prerequisites: Java 21, Maven 3.9+, Node 22 and npm. Docker is optional (PostgreSQL).

```bash
mvn -B -ntp verify                        # what CI runs: all modules, unit tests, Failsafe ITs
mvn -q test -pl sieve-match -am           # one module; -am is required (the parent pom is not installed)
mvn -q test -pl sieve-core -am -Dtest=ListSourceTest -Dsurefire.failIfNoSpecifiedTests=false
mvn -q spotless:apply -pl sieve-ingest -am   # format the modules you changed (CI does not run it)

cd dashboard && npm ci && npm run build && npm test   # what CI runs for the dashboard
npm run dev                                           # http://localhost:5173, sample data if no snapshot
```

Real data for the dashboard: `mvn -B -ntp -q package -pl sieve-cli -am -DskipTests`, then
`java -jar sieve-cli/target/sieve-cli-0.1.0-SNAPSHOT.jar snapshot --out snapshot --source OFAC_SDN,UN_CONSOLIDATED --no-wikidata --no-news --no-enforcement`
(needs network access to the publishers; drop `--source` and the `--no-*` flags for the full
nightly set, which takes much longer and needs `-Xmx10g`).
Without it the dashboard serves the fictional data in `dashboard/sample/`.

Tests tagged `integration` reach real publisher URLs and are excluded by default. Run them only
on purpose: `mvn -q test -pl sieve-ingest -am -Dgroups=integration -Dtest.excludedGroups=none`.

## Rules for changes

- Read the code around a change before writing it, and copy the shape of its neighbours. The
  closest existing provider, engine or page is the best template.
- Code conventions (CONTRIBUTING.md has the full list): records for value objects with
  `Objects.requireNonNull`; no `null` from public methods (use `Optional` or an empty
  collection); constructor injection; package-private by default; no Lombok or MapStruct; SLF4J
  structured logs like `log.info("Fetched list [source={}, count={}]", source, count)`; no
  `System.out` outside CLI entry points. The compiler runs with `-Xlint:all`; add no warnings.
- Tests: JUnit 5, AssertJ, Mockito, named `shouldDoSomethingWhenCondition`. Unit tests never
  touch the network: a provider test parses a trimmed sample of the real file kept in
  `src/test/resources`.
- Only the servers (through `sieve-store` and `sieve-spring-server`) use a database: plain JDBC
  and Flyway migrations, no JPA. Everything else stays in memory.
- Keep a change to one purpose. Do not reformat, rename or "tidy" code the change does not need;
  if Spotless flags files you did not touch, leave them.
- Never invent data. List names, publishers, URLs, legal bases, counts and benchmark numbers come
  from the source or from a run you made, and the pull request says which. If you could not
  reach a publisher, say so instead of guessing its format.
- Do not weaken, skip or delete a failing test to get a green build. Fix the cause, or stop and
  report what fails.
- No secrets, API keys or personal data in code, tests, fixtures or logs. Test fixtures are
  samples of public lists, or fictional.
- Public text (README, docs, dashboard, changelog) describes Sieve on its own terms and does not
  compare it with named commercial or open-source products.

## Checklists for common tasks

**Adding a data source** touches about a dozen places: `ListSource` and `ListSourceTest` in
core, the provider and its sample-based test in ingest, `ProviderIntegrationTest`,
`SourceCatalog`, `ProviderRegistry.defaults()`, the Vert.x `SieveServer`, the README tables and
counts, `CHANGELOG.md`, and for a new country `dashboard/src/data/iso.ts` and `snapshot.ts`.
Follow the numbered list in CONTRIBUTING.md, "Adding a data source". Claude Code users have it
as the `add-data-source` skill in `.claude/skills/`.

**Changing the dashboard**: `dashboard/README.md` describes the data files and routes. Run
`npm run build` (typecheck plus Vite) and `npm test`. Check the page in a browser at desktop and
phone widths; benchmark figures in `src/data/benchmarks.ts` must match
`docs/performance/benchmarks.rst`.

**Changing a command, flag, list or number** that the README or `docs/` mention: change them in
the same pull request.

## Before you open a pull request

1. `mvn -B -ntp verify` passes (or, for a dashboard-only change, `npm run build` and `npm test`).
2. Spotless is clean on the modules you changed.
3. Tests cover the change, and they fail without it.
4. `CHANGELOG.md` has a line under `[Unreleased]`.
5. The description follows `.github/pull_request_template.md`: "Before:", "After:", "How:",
   then the checklist. Report what you ran and its result, not what should happen.
6. Say in the description that an AI tool helped and which parts it wrote. The person opening
   the pull request has read every line, can explain it, and signs off each commit
   (`git commit -s`) under the Developer Certificate of Origin. An agent cannot sign off for a
   person.

Commit subjects are one plain imperative sentence saying what the change does for the reader,
for example "Add Thailand List (AMLO designated persons)".
