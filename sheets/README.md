# Sieve for Google Sheets

Screen a column of names against the sanctions lists Sieve collects every night, from a spreadsheet.

```
=SIEVE(A2)                              one name
=SIEVE(A2:A500)                         a column of names
=SIEVE(A2:A500, B2:B500, C2:C500)       with dates of birth and two-letter countries
=SIEVE(A2:A500, , , 0.92)               a stricter threshold (0.80 to 1, default 0.88)
=SIEVE_HEADER()                         the column headings
```

Each name gives one row of five cells:

| Verdict | Listed name | Score | Lists | Record |
|---|---|---|---|---|
| `Match`, `Review` or `Clear`; a date of birth or country that contradicts the record is named, as in `Review (born 1968)` | the listed name it matched | name score, 0 to 1 | the lists that carry it | link to the record on sieveaml.org |

Matching is the same Jaro-Winkler on names and aliases as on the Sieve site; a score of 0.95 or more with no
contradicting fact is a Match, anything else above the threshold a Review.

## Install

1. In the sheet: **Extensions → Apps Script**.
2. Replace the editor's contents with [`Sieve.gs`](Sieve.gs) and save.
3. Back in the sheet, type `=SIEVE(A2)`. The first run asks to let the script connect to an external service (sieveaml.org).

## How it works and what it sends

The function needs no account or key. It reads small public files from the Sieve site, `data/lookup/<xxx>.json`,
one per three-letter start of the words in your names, and keeps them in the script's cache for six hours. Your
names never leave Google's servers: only the three-letter file names are requested. Only Latin-script names and
aliases of sanctioned records are in the files. The lists' own publications are authoritative.

To use your own Sieve dashboard, change `SIEVE_SITE` at the top of the file.
