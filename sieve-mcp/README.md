# Sieve MCP server

A [Model Context Protocol](https://modelcontextprotocol.io/) server that lets an AI assistant screen names against Sieve's lists. It works with Claude (Claude Code and Claude Desktop), GitHub Copilot in VS Code and Visual Studio, and any other MCP client that can start a local server.

It reads the data the nightly run publishes on [sieveaml.org](https://sieveaml.org/), keeps a copy on disk and screens on your machine with the same matching engines as Sieve's REST API. The server itself sends nothing but downloads of the public files. Your assistant still sends the conversation, including the names you ask about and the results, to its model provider, so check that this is allowed before you screen customer data with a hosted model.

## Public server

A hosted copy runs at **`https://mcp.sieveaml.org/mcp`** (Streamable HTTP, no sign-in) with the nightly data already in memory, so nothing needs installing:

- **Claude (web, desktop, phone)**: Settings > Connectors > Add custom connector, and paste the address.
- **Claude Code**: `claude mcp add --transport http sieve https://mcp.sieveaml.org/mcp`
- **VS Code**: MCP: Add Server > HTTP, and paste the address.

It allows 60 requests a minute per address after a burst of 20. The names you screen are sent to it, though never logged (see the [privacy policy](PRIVACY.md)); for customer data, run the server yourself as below.

## Try it on Glama

[![Sieve sanctions screening MCP connector](https://glama.ai/mcp/connectors/org.sieveaml.mcp/sieve-sanctions-screening/badges/score.svg)](https://glama.ai/mcp/connectors/org.sieveaml.mcp/sieve-sanctions-screening)
[![AbgarSim/sieve-aml MCP server](https://glama.ai/mcp/servers/AbgarSim/sieve-aml/badges/score.svg)](https://glama.ai/mcp/servers/AbgarSim/sieve-aml)

The public server is listed on [Glama](https://glama.ai/mcp/connectors/org.sieveaml.mcp/sieve-sanctions-screening), where you can browse its tools, see its quality score and call it from the browser with the MCP Inspector before adding it to your own assistant.

## Tools

All tools are read-only.

| Tool | What it does |
| --- | --- |
| `screen_name` | Screens one name, with optional type, date and place of birth, country, address, identifiers and gender. Returns candidates with `score`, `nameScore` and per-field `evidence` (MATCH, PARTIAL, MISMATCH, NOT_ON_RECORD). |
| `screen_names` | Screens up to 100 names in one call. |
| `get_entity` | One record as its list publishes it, the same person or company on other lists, and any news matched to it (marked unverified). |
| `get_associations` | Owners, directors, family and associates the lists state, one or two levels deep. |
| `list_sources` | Every list: authority, whether last night's fetch loaded, record counts, reuse terms. |
| `recent_changes` | Records added, removed or changed night by night (last 30 nights), by list or by record. |
| `search_enforcement` | Published sanctions penalties and cases (OFAC, OFSI, HMRC, BIS, FinCEN, DOJ), plus unverified user reports and news on request. |

The server also offers a guide resource (`sieve://guide`) on how to read the scores, and two prompts: `screen_counterparty` and `review_alert`.

Every answer carries the date of the data it came from. Results are candidates for a person to review, never a verdict. A search on the name alone raises many candidates that turn out to be different people (see [the benchmarks](../docs/performance/benchmarks.rst)), so give the assistant the date of birth, country and identifiers when you know them.

## Build

Java 21 is needed to build and run it.

```bash
mvn -pl sieve-mcp -am package -DskipTests
# -> sieve-mcp/target/sieve-mcp.jar (one self-contained file)
```

Check that it starts (it prints its options to standard error):

```bash
java -jar sieve-mcp/target/sieve-mcp.jar --help
```

The first start downloads the search index. Lookups (sources, records, changes, enforcement) answer as soon as it is read; screening uses the full matching indexes, which take a few more seconds to build (longer on a small machine). A screening that arrives before then waits up to 2 seconds and otherwise answers at once from a quick scan of every record's names, marked `"matching": "quick"` with a note; the quick scan ignores word order and accents but does not transliterate other scripts, match phonetic spellings or weigh date of birth, country and identifiers, so screen again once the indexes are built for the full result. After that the copy in `~/.cache/sieve-mcp` is used and checked for a newer version every 6 hours. If the site can't be reached, the server keeps working with its last copy.

Replace `/path/to/sieve-mcp.jar` below with the jar's full path. On Windows, write it as `C:\\tools\\sieve-mcp.jar` in JSON.

## Claude Code

```bash
claude mcp add sieve -- java -jar /path/to/sieve-mcp.jar
```

To share it with everyone working in a repository, put this in `.mcp.json` at the repository root:

```json
{
  "mcpServers": {
    "sieve": {
      "command": "java",
      "args": ["-jar", "/path/to/sieve-mcp.jar"]
    }
  }
}
```

## Claude Desktop

Open **Settings > Developer > Edit Config** and add the server to `claude_desktop_config.json`, then restart Claude Desktop:

```json
{
  "mcpServers": {
    "sieve": {
      "command": "java",
      "args": ["-jar", "/path/to/sieve-mcp.jar"]
    }
  }
}
```

## VS Code (GitHub Copilot)

Run **MCP: Add Server** from the Command Palette, choose **Command (stdio)**, and enter `java -jar /path/to/sieve-mcp.jar` with the id `sieve`.

Or add it to your user configuration, `~/.copilot/mcp-config.json`:

```json
{
  "mcpServers": {
    "sieve": {
      "type": "stdio",
      "command": "java",
      "args": ["-jar", "/path/to/sieve-mcp.jar"]
    }
  }
}
```

Then pick the Sieve tools in Copilot Chat's agent mode.

## Visual Studio

Visual Studio 2026, or Visual Studio 2022 17.14 and later, reads `%USERPROFILE%\.mcp.json` for every solution, or `.mcp.json` in a solution's folder:

```json
{
  "servers": {
    "sieve": {
      "type": "stdio",
      "command": "java",
      "args": ["-jar", "C:\\tools\\sieve-mcp.jar"]
    }
  }
}
```

Visual Studio turns new tools off by default. Turn the Sieve tools on in the tools list of Copilot Chat's agent mode.

## Other data

| Option | Environment variable | Default |
| --- | --- | --- |
| `--data-url URL` | `SIEVE_MCP_DATA_URL` | `https://sieveaml.org/data/` |
| `--data-dir DIR` | `SIEVE_MCP_DATA_DIR` | none |
| `--cache-dir DIR` | `SIEVE_MCP_CACHE_DIR` | `~/.cache/sieve-mcp` |
| `--refresh-hours N` | `SIEVE_MCP_REFRESH_HOURS` | `6` |

`--data-dir` reads a directory written by `sieve snapshot` (your own nightly run, for example) and never touches the network. To try the server without downloading anything, point it at the sample data in the repository:

```bash
java -jar sieve-mcp/target/sieve-mcp.jar --data-dir dashboard/sample
```

## Hosted server (Streamable HTTP)

The same jar runs as a long-lived server that MCP clients reach by URL, such as Claude's custom connectors on the web and on phones:

```bash
java -jar sieve-mcp/target/sieve-mcp.jar --port 8080
# MCP endpoint http://localhost:8080/mcp, health http://localhost:8080/health
```

It keeps the search index and the matching indexes in memory for as long as it runs, so after start-up every screening is answered at once instead of waiting for a fresh copy to load. It checks for newer data every `--refresh-hours`, skips data it already holds, and loads new data beside the old: questions are answered from the old copy until the new one is indexed, so a reload never makes a screening wait or fail. `/health` answers 200 only once the data is loaded and indexed, so a host sends traffic to a new copy only when it is ready.

The server is stateless (no MCP sessions), so several copies can sit behind one address. It is meant to be public, so it is read-only and guards itself:

| Option | Environment variable | Default | What it does |
| --- | --- | --- | --- |
| `--port N` | `SIEVE_MCP_PORT` | none (stdio) | Serve MCP over HTTP on port N |
| `--rate-per-minute N` | `SIEVE_MCP_RATE_PER_MINUTE` | `60` | Requests per minute per client address, once its burst is spent |
| `--burst N` | `SIEVE_MCP_BURST` | `20` | Requests a client may make at once |
| `--max-concurrent N` | `SIEVE_MCP_MAX_CONCURRENT` | `16` | Requests answered at the same time; others wait up to 10 s, then get 503 |
| `--client-ip-header H` | `SIEVE_MCP_CLIENT_IP_HEADER` | none | Header the proxy in front sets to the client's address, such as `Fly-Client-IP`; without it the connection's address is used |

A client over its rate gets HTTP 429 with `Retry-After`. Request bodies are capped at 256 KB. The log records each tool call's name and time, never its arguments, so the names screened are not kept. They are still sent to the host, unlike with the local server, so screen customer data on a server you run yourself.

`Dockerfile.mcp` builds the hosted image, published as `ghcr.io/abgarsim/sieve-mcp-hosted` on a release tag or a manual run of the Hosted MCP server workflow, and `sieve-mcp/fly.toml` runs it on Fly.io with zero-downtime deploys. `sieve-mcp/hosted-smoke.sh` runs it on the real data and reports start time, memory, latency and a reload under traffic; the Hosted MCP server workflow runs it on each change to the module.

## Limits

- It covers the lists in Sieve's published data. Records of politically exposed persons are counted on the site but not published, so they are not screened here.
- It screens from the search index, which holds every published record's names, type, countries, programs, topics, birth dates and places, identifiers, addresses and gender. Records are matched on full names, as on the site's search page, so a score can differ slightly from the REST API's when a list gives names in parts.
- Run locally, it works over standard input and output; the hosted mode above serves clients that only take a URL.
