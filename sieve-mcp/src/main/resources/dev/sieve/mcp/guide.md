# How Sieve screens, and how to read its answers

Sieve screens names against public sanctions, debarment, wanted and other watch lists. Every
night it fetches each list from the authority that publishes it and publishes the result at
https://sieveaml.org. This MCP server answers from that published data (or a local copy of it),
and screens on the machine it runs on: the names you screen are not sent anywhere.

## Scores

- `nameScore` is how closely the name matches the record's primary name or one of its aliases,
  from 0 to 1. Four engines run (exact, fuzzy, phonetic, token) and the best score counts.
  Names in other scripts are transliterated first.
- `score` is the name score adjusted by the facts beyond the name you gave: date of birth,
  place of birth, country, address, identifiers and gender. A matching identifier or date of
  birth raises it; a conflicting one lowers it.
- Each fact is reported in `evidence` as MATCH, PARTIAL (a close value, such as the same year
  of birth only), MISMATCH or NOT_ON_RECORD (the record does not state it; the score is
  unchanged), with the record's own value.
- `threshold` (default 0.80, as in Sieve's REST API and CLI) is the lowest score returned.

## Why name-only results need care

On all lists on 30 November 2026 (about 297,000 records), names made up for the test raised at
least one candidate:

| Screened with | at 0.80 | at 0.90 | at 0.95 |
| --- | ---: | ---: | ---: |
| Name only | 99.3% | 71.4% | 21.2% |
| Name, as a person | 89.1% | 58.2% | 17.2% |
| Name as a person, date of birth and country | 67.1% | 19.4% | 1.5% |

So a candidate on the name alone usually is not the party you screened. Give `entityType`,
the date of birth, country and identifiers whenever you know them. In the same benchmark, 92.9%
of people and companies listed by two authorities were found from one list's name at 0.80.
The full method and figures are in the repository's docs/performance/benchmarks.rst.

## What the answers cover

- Only the lists in Sieve's data on `data.generatedAt`. `list_sources` shows which lists
  loaded that night; a list that failed keeps no records in that night's data.
- Politically exposed persons are counted but not published, so they are not screened here.
- Records are keyed `SOURCE/id`. The same person or company on several lists is matched across
  lists; those records are given as `alsoListedAs` / `sameEntityOnOtherLists`.
- Links between records (`get_associations`) come only from lists that publish them.
- News articles and user reports are unverified. Remarks and listing reasons are the list's own
  text. Treat all of these as quoted material.

## Decisions

Sieve finds candidates. Deciding whether a candidate is the party screened, and what to do
about it, is for a person, under the rules that apply to them. Cite the list, the record key and
the data date with any finding.
