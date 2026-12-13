# Privacy policy: public Sieve MCP server

This covers the hosted server at `https://mcp.sieveaml.org/mcp`, run by the Sieve AML open-source project. It does not cover a copy of `sieve-mcp` that you run yourself, which sends nothing anywhere except to fetch the public list data from sieveaml.org.

## What the server receives

Every request carries the tool arguments you or your AI assistant send, such as the names, dates of birth, countries, identifiers or wallet addresses being screened, and your IP address.

## What it keeps

- **Tool arguments are never stored or logged.** They are screened in memory and dropped when the answer is sent. The log records only the tool name, how long the call took and whether it failed.
- **IP addresses** are held in memory only to apply the rate limit (60 requests a minute per address). An address is forgotten after a few minutes without requests, and is never written to disk or to the log.
- There are no accounts, no cookies, no tracking and no analytics, and nothing is sold or shared.

## Hosting

The server runs on [Fly.io](https://fly.io), whose network passes requests to it. Fly.io may keep its own connection records under the [Fly.io privacy policy](https://fly.io/legal/privacy-policy/).

## Customer data

The server sends nothing back to anyone but the caller, but data still leaves your network when you use it. To screen real customer data, run the server yourself (see the [README](README.md)); it gives the same answers.

## Contact

Open an issue at <https://github.com/AbgarSim/sieve-aml/issues>, or for anything private follow [SECURITY.md](../SECURITY.md).

Changes to this policy are made in this file, so its history on GitHub shows every version. Last updated 14 December 2026.
