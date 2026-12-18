---
name: add-data-source
description: Add a new sanctions, PEP, debarment or wanted list to Sieve end to end - ListSource value, provider, sample-based test, catalog, registry, server wiring, README, changelog and dashboard country codes.
---

# Add a data source

A new list is one pull request. CONTRIBUTING.md, "Adding a data source", is the authority; this
is the working order. Look at a recent source commit first (`git log --oneline -- sieve-ingest/src/main/java/dev/sieve/ingest`
and pick one with the same file format) and copy its shape.

## 1. Find out what the publisher really serves

- Record the official page, the download URL, the format (XML, JSON, CSV, XLSX, HTML, PDF), the
  licence or terms, and the legal basis of the list. Use only what the publisher states.
- Download one copy if you can and trim it to a small sample (a handful of records covering
  individuals, entities, aliases, dates, identifiers, odd cases). Save it as
  `sieve-ingest/src/test/resources/<code>_sample.<ext>`.
- If the host refuses your environment, stop and say so. Do not guess the format.

## 2. Core

- Add the value to `sieve-core/src/main/java/dev/sieve/core/model/ListSource.java` with a Javadoc
  line and display name.
- Update `ListSourceTest`: the display-name row and the count in `shouldHaveExpectedValues`.

## 3. Provider

- New package `dev.sieve.ingest.<code>` in `sieve-ingest`. Extend `AbstractListProvider` and
  implement `parseResponse(byte[])`; `source()`, `metadata()`, `fetch()` and `hasUpdates()` are
  final there.
- Give entity ids a prefix of their own (`th-amlo-`, `fbi-`) and make them stable from night to
  night: use the publisher's id, else a hash of stable fields (`StableIds`).
- Reuse helpers: `CsvRows`, `HtmlTables`, `HttpClientFactory`, `PlaywrightSupport` (only when the
  site needs a browser).
- Set entity type correctly (individual, entity, vessel, aircraft), and topics.

## 4. Tests

- `<Provider>Test` next to the provider, parsing the sample: counts, one fully checked record,
  aliases, dates, identifiers, and the odd cases in the sample.
- Add `<source>_shouldFetchAndParseEntities` to `ProviderIntegrationTest` (tagged `integration`,
  not run by default).

## 5. Wiring

- `dev.sieve.ingest.SourceCatalog`: publisher, jurisdiction, format, homepage (new
  `SourceInfo.Format` only if the file type is new).
- `ProviderRegistry.defaults()`.
- Always-on list in `createProviders` of `sieve-server/src/main/java/dev/sieve/server/SieveServer.java`.
- A new parsing library: version property and `dependencyManagement` entry in the parent pom,
  dependency in `sieve-ingest/pom.xml`; start the Spring Boot server once to catch clashes.

## 6. Text and dashboard

- README: the row in the right supported-lists table and the source counts in the text.
- `CHANGELOG.md` under `[Unreleased]` / `### Added`: the `ListSource` value, id prefix, what is
  read, what is left out, topic. Match the style of the lines already there.
- New jurisdiction: name it in `dashboard/src/data/iso.ts` and place it in a region in
  `dashboard/src/data/snapshot.ts`.
- Tick the ROADMAP box if the list completes a milestone.

## 7. Check

```bash
mvn -q test -pl sieve-ingest -am -Dtest='<Provider>Test,ListSourceTest' -Dsurefire.failIfNoSpecifiedTests=false
mvn -q spotless:apply -pl sieve-core,sieve-ingest,sieve-server -am
mvn -B -ntp verify
```

If you have network access to the publisher, also run the provider's integration test once and
report the record count in the pull request.
