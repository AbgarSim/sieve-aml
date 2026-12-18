---
name: run-locally
description: Start Sieve locally to see a change working - the CLI, the Vert.x or Spring Boot REST server, the MCP server or the dashboard - with sample or real list data.
---

# Run Sieve locally

Build the jars once (skip tests for speed; run them separately):

```bash
mvn -B -ntp -q package -DskipTests
```

## CLI

```bash
java -jar sieve-cli/target/sieve-cli-0.1.0-SNAPSHOT.jar fetch
java -jar sieve-cli/target/sieve-cli-0.1.0-SNAPSHOT.jar screen "John Doe"
# exit code: 0 no match, 1 match, 2 error
```

## REST servers

Both expose `/api/v1/screen`, `/api/v1/lists`, `/api/v1/health` and more (README, "Endpoints").

```bash
# Vert.x, in memory
java -jar sieve-server/target/sieve-server-0.1.0-SNAPSHOT.jar

# Spring Boot, in memory unless the postgres profile is active
java -jar sieve-spring-server/target/sieve-spring-server-0.1.0-SNAPSHOT.jar

curl -s localhost:8080/api/v1/health
curl -s -X POST localhost:8080/api/v1/screen -H 'Content-Type: application/json' \
  -d '{"name":"John Doe","threshold":0.85}'
```

Check the jar names under each module's `target/` if a version changed. PostgreSQL for the
Spring server or its tests: `docker compose up postgres` (database, user and password `sieve`).
Both servers fetch the lists at start; without network access to the publishers they start
with empty or partial lists and say so in the log.

## Dashboard

```bash
cd dashboard
npm ci
npm run dev       # http://localhost:5173
```

Data comes from `$SIEVE_DATA_DIR`, else `../snapshot`, else the fictional `dashboard/sample/`
(the UI marks it as sample data). To write a real snapshot for a few lists:

```bash
java -jar sieve-cli/target/sieve-cli-0.1.0-SNAPSHOT.jar snapshot --out snapshot \
  --source OFAC_SDN,UN_CONSOLIDATED --no-wikidata --no-news --no-enforcement
```

## MCP server

See `sieve-mcp/README.md`. It reads the nightly data published on sieveaml.org, so it needs
network access to that site.

## Look at it

Report what you saw: the command, the response or a screenshot. "It should work" is not a
result.
