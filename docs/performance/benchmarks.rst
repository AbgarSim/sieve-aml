Benchmarks
==========

This page records measured runs, newest first. The first section is the scale benchmark and
the CI quality gate; the next five are runs against every list Sieve fetches, with a labelled matching evaluation; the later
sections are the earlier OFAC SDN-only results, kept for comparison.

.. contents:: On this page
   :local:
   :depth: 2

Candidate search at scale and the CI quality gate, 18 December 2026
-------------------------------------------------------------------

**Budget (roadmap 2.8).** With two million names indexed, the slowest 1% of single-thread name
screenings must finish within 1,000 ms, and the index with its search structures must hold no more
than 4,096 MB of heap. ``sieve-benchmark scale`` checks this and exits with an error when a size
goes over; the hand-run Benchmark workflow runs it as its ``scale`` job. The names are generated
(bundled given names with bundled or syllable-built surnames, a third of records with an alias),
because the real lists hold about half a million names. Half the queries are spelling variants of
indexed names and half are names never indexed. Measured on 4 CPUs with a 12 GB heap by
`run 50399173013 <https://github.com/AbgarSim/sieve-aml/actions/runs/50399173013>`_
(the first run, on 13 December, gave p99 170.1, 460.6 and 870.4 ms; the morning run of
18 December 180.3, 448.5 and 830.7 ms):

.. list-table::
   :header-rows: 1

   * - Names
     - Records
     - Build
     - Heap
     - Mean
     - p50
     - p95
     - p99
     - Max
     - Budget
   * - 500,000
     - 333,333
     - 3.7 s
     - 404 MB
     - 54.0 ms
     - 48.2 ms
     - 95.8 ms
     - 136.4 ms
     - 160.2 ms
     - within
   * - 1,000,000
     - 666,667
     - 6.1 s
     - 785 MB
     - 165.0 ms
     - 149.0 ms
     - 293.2 ms
     - 384.3 ms
     - 512.7 ms
     - within
   * - 2,000,000
     - 1,333,333
     - 11.7 s
     - 1,575 MB
     - 284.8 ms
     - 257.8 ms
     - 501.5 ms
     - 671.1 ms
     - 1044.8 ms
     - within

Latency grows about in step with the number of names, so two million names is close to the budget
on this machine; the next step for larger indexes is narrower blocking, not more hardware. The
real lists (936,472 names on 18 December) sit inside it.

**Quality gate (roadmap 2.9).** Every build runs ``MatchingQualityGateTest`` in sieve-benchmark: 80
labelled match pairs and 38 labelled non-match pairs of real listed names
(``sieve-benchmark/src/test/resources/eval/labelled-pairs.tsv``: transliterations, Cyrillic and
Arabic script, word order, typos, legal forms, namesakes, a first name shared with a listed
person), 300 seeded spelling variants and 500 seeded unlisted customer names, screened at 0.80. The
build fails when a number falls below ``eval/quality-baseline.properties``. At the first run:

.. list-table::
   :header-rows: 1

   * - Measure
     - Value
   * - Labelled pairs: recall
     - 98.75% (79 of 80)
   * - Labelled pairs: precision
     - 69.3%
   * - Labelled non-match pairs returned
     - 92.1% (35 of 38)
   * - Spelling variants: recall
     - 98.0%
   * - Unlisted customer names that alert
     - 4.6%

The non-match pairs are near-namesakes chosen to be hard, so a name-only screening returns most of
them at 0.80, as the real-list evaluation above found too; the gate's job is to stop any change from
making that worse, and a change that improves a number raises the baseline in the same pull
request.

All lists, 18 December 2026, evening
------------------------------------

Re-run the same evening after 41 more sources were merged that afternoon: 38
parliaments and legislatures, France's register of elected officials (40,169
records), Brazil's PEP list (106,443) and the US UFLPA Entity List. By the
``Benchmark`` workflow with ``sieve-benchmark real`` (seed 20261005):

- **Run:** main at ``e34952c``, `run 50399173013
  <https://github.com/AbgarSim/sieve-aml/actions/runs/50399173013>`_
- **Machine:** GitHub-hosted ``ubuntu-latest`` runner, 4 vCPUs, 15 GiB RAM;
  Java 21.0.13, 10 GB maximum heap
- **Data:** 103 lists fetched live, 734,666 records in 331 s; 731,136 records
  and 936,472 names indexed. The same 13 lists as in the morning run failed
  (the EU's download site was still down), and Ukraine's NSDC list was left
  out

Unlisted customers (2,000 generated names) raising at least one alert:

.. list-table::
   :header-rows: 1
   :widths: 40 10 10 10 10 10

   * - Facts given
     - 0.80
     - 0.85
     - 0.90
     - 0.95
   * - Name only
     - 99.4%
     - 97.5%
     - 77.1%
     - 27.8%
   * - Name and date of birth
     - 99.1%
     - 96.1%
     - 71.3%
     - 24.2%
   * - Name, date of birth and country
     - 95.0%
     - 84.8%
     - 47.0%
     - 8.7%
   * - Name, screened as a person
     - 88.6%
     - 81.3%
     - 61.6%
     - 22.1%
   * - As a person, date of birth and country
     - 77.0%
     - 63.6%
     - 32.1%
     - 5.3%

Hits per alerted name, name only: 712.8 at 0.80, 37.5 at 0.90, 12.1 at 0.95.
11.5% of the unlisted names are identical to a listed name after normalisation.

Recall, name only:

.. list-table::
   :header-rows: 1
   :widths: 40 10 10 10 10 10

   * - Query set
     - 0.80
     - 0.85
     - 0.90
     - 0.95
   * - Same entity on another list (2,000 pairs)
     - 80.4%
     - 80.2%
     - 79.0%
     - 77.6%
   * - … spelled differently (699 pairs)
     - 44.1%
     - 43.5%
     - 40.2%
     - 36.1%
   * - Spelling variants (2,000)
     - 98.2%
     - 98.2%
     - 97.9%
     - 95.0%
   * - Listed people with a date of birth (815), name only
     - 99.9%
     - 99.9%
     - 99.1%
     - 96.2%
   * - … with own date of birth and nationality
     - 100.0%
     - 100.0%
     - 99.9%
     - 98.9%

What it shows: 29% more records than the morning run move every false-alert
figure up by one to two points (name only at 0.90 from 75.1% to 77.1%, as a
person with date of birth and country from 31.1% to 32.1%) and leave recall
where it was. Speed did not suffer: the index took 10.2 s to build and 2,974
MB of heap (2,620 MB in the morning); one thread mean 69 ms, p50 56 ms, p95
167 ms, p99 244 ms; in process 15 screenings/s on one thread and 35 at 4
threads. Same-entity recall stays low until the EU lists load again.
Over HTTP (Vert.x server, its own fetch of every list: 742,367 records loaded in
414 s, 10,550 MB resident with a 10 GB heap limit, so a 10 GB heap is now the
least it needs): 6 requests/s from one client (p50 135 ms), 15 from 4 clients
(p50 209 ms, p99 962 ms) and 25 from 16 or more, with no errors.

All lists, 18 December 2026, morning
------------------------------------

A re-run on the lists as they stood on 18 December, with the lists added since
30 November (among them US SAM.gov exclusions, Poland's police
wanted list, UK disqualified directors, Brazil's CEIS register and the CIA's
world leaders). Matching changes since then (configurable evidence weights, a
topic filter, search by identifier) leave these queries' scores as they were:
the standard weights are unchanged and the queries carry no identifier. By the ``Benchmark``
workflow with ``sieve-benchmark real`` (seed 20261005):

- **Run:** main at ``4ac4536``, `run 50302922653
  <https://github.com/AbgarSim/sieve-aml/actions/runs/50302922653>`_
- **Machine:** GitHub-hosted ``ubuntu-latest`` runner, 4 vCPUs (AMD EPYC 7763),
  15 GiB RAM; Java 21.0.13, 10 GB maximum heap
- **Data:** 62 lists fetched live, 571,036 records in 757 s (Poland's police
  wanted list alone takes 12.6 minutes); 567,506 records and 770,032 names
  indexed. 13 lists failed to download that day: the three EU lists (the EU's
  download site answered with a maintenance page, so GLEIF's sanction-linked
  list, which reads the EU list, failed too), France's and Belgium's lists and South Africa's
  (connection timed out), the US State Department's two terrorist lists and
  Japan's METI list (HTTP 403), Turkey's, Israel's and India's NSE lists, and
  Ukraine's list was left out because it needs an API key. Results with the EU
  lists back will differ, most for same-entity recall

Unlisted customers (2,000 generated names, on no list) raising at least one
alert:

.. list-table::
   :header-rows: 1
   :widths: 40 10 10 10 10 10

   * - Facts given
     - 0.80
     - 0.85
     - 0.90
     - 0.95
   * - Name only
     - 99.3%
     - 97.3%
     - 75.1%
     - 25.6%
   * - Name and date of birth
     - 98.9%
     - 95.3%
     - 69.0%
     - 22.2%
   * - Name, date of birth and country
     - 94.9%
     - 84.5%
     - 45.4%
     - 8.4%
   * - Name, screened as a person
     - 87.9%
     - 80.4%
     - 59.4%
     - 20.0%
   * - As a person, date of birth and country
     - 76.4%
     - 62.9%
     - 31.1%
     - 5.4%

Hits per alerted name, name only: 542.7 at 0.80, 27.5 at 0.90, 8.8 at 0.95.
10.9% of the unlisted names are identical to a listed name after normalisation
(9.3% on 30 November), which only a date of birth, country or identifier can
clear.

Recall, name only:

.. list-table::
   :header-rows: 1
   :widths: 40 10 10 10 10 10

   * - Query set
     - 0.80
     - 0.85
     - 0.90
     - 0.95
   * - Same entity on another list (2,000 pairs)
     - 81.0%
     - 80.6%
     - 79.6%
     - 77.9%
   * - … spelled differently (696 pairs)
     - 45.5%
     - 44.3%
     - 41.4%
     - 36.6%
   * - Spelling variants (2,000)
     - 98.1%
     - 97.9%
     - 97.7%
     - 95.2%
   * - Listed people with a date of birth (850), name only
     - 99.4%
     - 99.3%
     - 99.2%
     - 96.8%
   * - … screened with the record's own type
     - 99.4%
     - 99.3%
     - 99.2%
     - 96.8%
   * - … with own date of birth and nationality
     - 99.5%
     - 99.5%
     - 99.3%
     - 98.7%

Spelling variants found at 0.80 by change: dropped letter 99.4%, dropped middle
word 93.6%, reversed word order 96.7%, swapped letters 98.6%, transliteration
99.7%, typo 98.3%.

What it shows:

- With nearly twice the records, false alerts rose: name only at 0.90 from
  71.4% to 75.1% and at 0.95 from 21.2% to 25.6%; with a date of birth and
  country at 0.90 from 29.5% to 45.4%, and as a person with a date of birth
  and country from 19.4% to 31.1%. Most of the new records come from two lists
  that give no date of birth or nationality (US SAM.gov exclusions, 169,794,
  and the Polish wanted list, 54,356), so a hit on them cannot be cleared by
  those facts.
- Spelling variants and listed people are found as well as before (98.1% and
  99.4% at 0.80), so the larger index costs no recall on the names it holds.
- Same-entity recall fell from 92.9% to 81.0%, and to 45.5% for pairs the two
  lists spell differently. The pairs are drawn from records that share an
  identifier, so the set itself changed: the EU lists, a large source of
  identifier-linked pairs, were missing, and the new lists bring their own
  pairs. This number should be read again on a run where the EU lists load.

Speed: name cache and trigram index built in 11.6 s, 2,620 MB of heap (1,036 MB
on 30 November); one thread mean 70 ms, p50 57 ms, p95 165 ms, p99 261 ms,
max 524 ms; in process 14 screenings/s on one thread and 33 at 4 threads.
Over HTTP (Vert.x server, its own fetch of every list: 578,765 records loaded in
655 s, 9,427 MB resident with a 10 GB heap limit, against 4,851 MB on 30
November): 6 requests/s from one client (p50 125 ms), 22 from 4 clients (p50
149 ms, p99 584 ms), 26 from 16 and 30 from 256, with no errors.

All lists, 30 November 2026
---------------------------

Before and after the change that made matching type-aware and graded phonetic
scores (person searches no longer match records that are organisations; a
sound-alike match scores 0.80 to 0.92 by spelling instead of a flat 0.95, see
:doc:`/algorithms`). Both runs by the ``Benchmark`` workflow on a GitHub-hosted
runner with ``sieve-benchmark real`` (seed 20261005), on the same day:

- **Before:** main at ``b39736e``, `run 46330333626
  <https://github.com/AbgarSim/sieve-aml/actions/runs/46330333626>`_ (298,175
  records), and the same code with the new person rows, `run 46338854052
  <https://github.com/AbgarSim/sieve-aml/actions/runs/46338854052>`_
- **After:** the change, `run 46331084799
  <https://github.com/AbgarSim/sieve-aml/actions/runs/46331084799>`_ (297,495
  records, 537,835 names)
- **Machine:** GitHub-hosted ``ubuntu-latest`` runner, 4 vCPUs, 15 GiB RAM;
  Java 21.0.13, 10 GB maximum heap
- **Data:** every list fetched live, about 301,000 records in 225 s; Turkey's,
  Israel's, Qatar's and Taiwan's lists failed to download that day and
  Ukraine's needs an API key. Lists change between fetches, so the two runs
  differ by a few hundred records

Unlisted customers (2,000 generated names, on no list) raising at least one
alert:

.. list-table::
   :header-rows: 1
   :widths: 40 10 10 10 10 10

   * - Facts given
     - 0.80
     - 0.85
     - 0.90
     - 0.95
   * - Name only, before
     - 99.3%
     - 96.9%
     - 78.3%
     - 52.3%
   * - Name only, after
     - 99.3%
     - 96.5%
     - 71.4%
     - 21.2%
   * - Name, screened as a person, before
     - 94.3%
     - 86.0%
     - 64.0%
     - 43.4%
   * - Name, screened as a person, after
     - 89.1%
     - 81.5%
     - 58.2%
     - 17.2%
   * - Name, date of birth and country, before
     - 89.1%
     - 73.4%
     - 39.0%
     - 18.1%
   * - Name, date of birth and country, after
     - 88.7%
     - 71.3%
     - 29.5%
     - 2.9%
   * - As a person, date of birth and country, before
     - 70.7%
     - 53.2%
     - 23.5%
     - 9.5%
   * - As a person, date of birth and country, after
     - 67.1%
     - 51.7%
     - 19.4%
     - 1.5%

Hits per alerted name, name only, at 0.90: 27.3 before, 16.3 after; at 0.95:
21.3 before, 4.4 after. 9.3% of the unlisted names are identical to a listed
name after normalisation, which only a date of birth, country or identifier can
clear.

Recall (share of same-entity and spelling queries whose expected record is
returned at or above the threshold), name only:

.. list-table::
   :header-rows: 1
   :widths: 40 10 10 10 10 10

   * - Query set
     - 0.80
     - 0.85
     - 0.90
     - 0.95
   * - Same entity on another list, before
     - 92.9%
     - 92.7%
     - 91.7%
     - 90.9%
   * - Same entity on another list, after
     - 92.9%
     - 92.7%
     - 91.3%
     - 89.4%
   * - … spelled differently, before
     - 84.5%
     - 83.9%
     - 81.8%
     - 80.0%
   * - … spelled differently, after
     - 84.5%
     - 83.9%
     - 81.0%
     - 76.7%
   * - Spelling variants, before
     - 97.6%
     - 97.6%
     - 97.2%
     - 95.9%
   * - Spelling variants, after
     - 97.8%
     - 97.6%
     - 97.2%
     - 94.4%
   * - Listed people with a date of birth, after, name only
     - 99.5%
     - 99.4%
     - 98.9%
     - 96.7%
   * - … screened with the record's own type
     - 99.5%
     - 99.4%
     - 98.9%
     - 96.7%
   * - … with own date of birth and nationality
     - 99.6%
     - 99.5%
     - 99.4%
     - 98.6%

What it shows:

- The graded phonetic score more than halves alerts at 0.95 (52.3% to 21.2%)
  and cuts them at 0.90 (78.3% to 71.4%), at a cost of a few points of recall
  at 0.95 only, for names two lists spell differently. Recall at 0.80 and 0.90
  is unchanged.
- At 0.80 name-only screening still alerts on 99.3% of names: with nearly
  300,000 records a common name almost always lands within 0.80 of some listed
  name by spelling alone. Saying the customer is a person and giving a date of
  birth and country is what brings it down, to 67.1%, and to 19.4% at 0.90.
- For person searches, records that are organisations under a person label
  (US Trade CSL rows from the BIS lists, names carrying LLC, Corporation,
  Institute and similar) no longer alert: on the old code a person search
  still alerted on 94.3% of names at 0.80, on the new code 89.1%. Together
  with the graded score, person searches at 0.95 drop from 43.4% to 17.2%.
- Screening a listed person with the record's own type finds exactly as many as
  name-only screening (99.5% at 0.80 before and after), so the type filter
  costs no recall.

Speed after the change: name cache and trigram index built in 7.7 s, 1,036 MB
of heap; one thread p50 55 ms, p95 140 ms, p99 214 ms; 36 screenings/s in
process at 4 threads; over HTTP (Vert.x server, every list loaded, 4,851 MB
resident) 26 requests/s from 4 clients, p50 131 ms.

All lists, 18 October 2026
--------------------------

The first run after screening on facts beyond the name (date of birth, place of
birth, country, address, identifiers, gender) was added. Run by the
``Benchmark`` workflow on a GitHub-hosted runner, `run 39158406158
<https://github.com/AbgarSim/sieve-aml/actions/runs/39158406158>`_, with
``sieve-benchmark real`` (seed 20261005) and ``sieve-benchmark http``.

- **Machine:** GitHub-hosted ``ubuntu-latest`` runner, 4 vCPUs, 15 GiB RAM;
  Java 21.0.12, 10 GB maximum heap
- **Data:** every list fetched live from its publisher at run time: 322,043
  records from 39 lists in 250 s (Turkey's and Israel's lists and both Indian
  lists failed to download that day; Ukraine's needs an API key and was left
  out), 318,261 distinct records and 585,808 names including aliases once
  indexed. The index is half as large again as on 5 October, mostly from lists
  added since (US HHS-OIG exclusions alone add 84,067 records)
- **Engine:** the same four-engine composite the servers use (exact, fuzzy,
  phonetic, token), called in process

Index
^^^^^

.. list-table::
   :header-rows: 1
   :widths: 60 20

   * - Measure
     - Value
   * - Name cache and trigram index built in
     - 6.4 s
   * - Heap in use for records, name cache and index (after GC)
     - 1,074 MB

Matching accuracy, name only
^^^^^^^^^^^^^^^^^^^^^^^^^^^^

The same three query sets as on 5 October, 2,000 queries each, screened by name
only. Share of same-entity and spelling queries whose expected record is
returned at or above the threshold (recall):

.. list-table::
   :header-rows: 1
   :widths: 40 10 10 10 10 10

   * - Query set
     - 0.70
     - 0.80
     - 0.85
     - 0.90
     - 0.95
   * - Same entity on another list (2,000)
     - 95.1%
     - 93.0%
     - 92.9%
     - 92.1%
     - 91.1%
   * - … of which spelled differently (920)
     - 89.2%
     - 84.8%
     - 84.5%
     - 82.7%
     - 80.7%
   * - Spelling variants (2,000)
     - 99.1%
     - 97.2%
     - 97.1%
     - 96.8%
     - 95.3%

Spelling variants by change, found at 0.80: dropped letter 98.0%, swapped
letters 98.2%, transliteration 99.2%, typo 99.2%, reversed word order 95.3%,
dropped middle word 91.2%.

Unlisted customers (2,000 generated names, on no list):

.. list-table::
   :header-rows: 1
   :widths: 40 10 10 10 10 10

   * - Measure
     - 0.70
     - 0.80
     - 0.85
     - 0.90
     - 0.95
   * - Names raising at least one alert
     - 100%
     - 99.3%
     - 97.1%
     - 78.3%
     - 52.1%
   * - Hits per alerted name
     - 599
     - 335
     - 120
     - 29.3
     - 23.3

9.1% of the unlisted names are identical to a listed name after normalisation
(5.6% on 5 October): the larger index holds more namesakes.

Screening with date of birth and country
^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^

The same queries screened again with facts beyond the name, weighed by
``EvidenceScorer`` (see :doc:`/api/screening`). Each unlisted customer gets a
random date of birth between 1940 and 1999 and a random country from twenty;
each listed person whose record gives a date of birth (1,844 of the
same-entity and spelling queries) gets that record's own first date of birth
and nationality, as a customer file would hold them.

Unlisted customers raising at least one alert:

.. list-table::
   :header-rows: 1
   :widths: 40 10 10 10 10 10

   * - Facts given
     - 0.70
     - 0.80
     - 0.85
     - 0.90
     - 0.95
   * - Name only
     - 100%
     - 99.3%
     - 97.1%
     - 78.3%
     - 52.1%
   * - Name and date of birth
     - 99.9%
     - 98.0%
     - 93.3%
     - 64.7%
     - 36.8%
   * - Name, date of birth and country
     - 99.5%
     - 89.7%
     - 75.4%
     - 40.8%
     - 19.1%

Listed people found (recall), 1,844 queries:

.. list-table::
   :header-rows: 1
   :widths: 40 10 10 10 10 10

   * - Facts given
     - 0.70
     - 0.80
     - 0.85
     - 0.90
     - 0.95
   * - Name only
     - 99.7%
     - 99.5%
     - 99.3%
     - 99.1%
     - 98.2%
   * - Name, own date of birth and nationality
     - 99.7%
     - 99.7%
     - 99.6%
     - 99.4%
     - 99.0%

**Date of birth and country halve the false alerts at 0.90 and cut them by
nearly two thirds at 0.95, without losing listed people**, whose recall rises
slightly at every threshold. At 0.80 the effect is small (99.3% to 89.7%):
an alerted name meets 335 records on average at that threshold, and a record
that states no date of birth or country is left at its name score, so one such
record is enough to keep the alert. Restricting a person's screening to
individuals, and tuning the weights, are the next steps.

Latency and throughput
^^^^^^^^^^^^^^^^^^^^^^

One name-only screening at threshold 0.80 over all 318,261 records, single
thread, 6,000 queries: mean 65.9 ms, p50 57.2 ms, p95 145.8 ms, p99 214.7 ms,
maximum 511.6 ms.

.. list-table::
   :header-rows: 1
   :widths: 20 25 25 25

   * - Threads (in process)
     - Screenings/s
     - p50
     - p99
   * - 1
     - 13
     - 57 ms
     - 229 ms
   * - 2
     - 25
     - 66 ms
     - 258 ms
   * - 4
     - 35
     - 95 ms
     - 358 ms
   * - 8
     - 33
     - 186 ms
     - 844 ms
   * - 16
     - 34
     - 381 ms
     - 1,538 ms
   * - 64
     - 33
     - 1,532 ms
     - 6,039 ms

Over HTTP, the Vert.x server loaded with every list (323,874 records loaded in
344 s; 4.6 GB resident afterwards) served the 6,000 names at threshold 0.80,
with client and server sharing the 4 vCPUs:

.. list-table::
   :header-rows: 1
   :widths: 20 20 20 20 20

   * - Clients
     - Requests/s
     - p50
     - p95
     - p99
   * - 1
     - 12
     - 73 ms
     - 198 ms
     - 297 ms
   * - 4
     - 33
     - 104 ms
     - 266 ms
     - 378 ms
   * - 16
     - 31
     - 423 ms
     - 1,153 ms
     - 1,621 ms
   * - 64
     - 31
     - 1,897 ms
     - 2,828 ms
     - 3,486 ms
   * - 256
     - 31
     - 7,836 ms
     - 8,786 ms
     - 9,415 ms

No request failed. Throughput is about 8% below 5 October in process (35
against 38 screenings a second at 4 threads) with an index half as large again.

All lists, 5 October 2026
-------------------------

Run by the ``Benchmark`` workflow (``.github/workflows/benchmark.yml``) on a
GitHub-hosted runner, `run 37382995484
<https://github.com/AbgarSim/sieve-aml/actions/runs/37382995484>`_, with
``sieve-benchmark real`` (seed 20261005).

- **Machine:** GitHub-hosted ``ubuntu-latest`` runner, 4 vCPUs (2 cores of an Intel Xeon 6973P-C,
  2 threads each), 15 GiB RAM; Java 21.0.12, 10 GB maximum heap
- **Data:** every list fetched live from its publisher at run time: 214,616 records
  from 34 lists in 261 s (Israel's list failed to download that day; Ukraine's
  needs an API key and was left out), 210,833 distinct records and 458,635 names
  including aliases once indexed
- **Engine:** the same four-engine composite the servers use (exact, fuzzy,
  phonetic, token), called in process

Index
^^^^^

.. list-table::
   :header-rows: 1
   :widths: 60 20

   * - Measure
     - Value
   * - Name cache and trigram index built in
     - 4.9 s
   * - Heap in use for records, name cache and index (after GC)
     - 790 MB

Matching accuracy
^^^^^^^^^^^^^^^^^

Three generated query sets, 2,000 queries each, screened by name only (no date
of birth, country or entity type), as the API's default request:

- **Same entity on another list:** a record's name screened to find a
  *different* list's record of the same person, company or vessel. Pairs are
  linked by a shared passport, national id, IMO number, LEI, SWIFT/BIC, tax or
  registration number, so the label does not depend on the names. 978 of the
  2,000 pairs spell the name differently on the two lists.
- **Spelling variants:** a listed multi-word name with one typo, swapped or
  dropped letter, transliteration change, reversed word order or dropped middle
  word.
- **Unlisted customers:** ordinary first-and-last names and company names
  assembled from common words, which are not on any list. Any alert on these is
  a false positive.

Share of same-entity and spelling queries whose expected record is returned at
or above the threshold (recall):

.. list-table::
   :header-rows: 1
   :widths: 40 10 10 10 10 10

   * - Query set
     - 0.70
     - 0.80
     - 0.85
     - 0.90
     - 0.95
   * - Same entity on another list (2,000)
     - 95.6%
     - 93.4%
     - 93.1%
     - 92.0%
     - 90.6%
   * - … of which spelled differently (978)
     - 91.0%
     - 86.5%
     - 85.8%
     - 83.5%
     - 80.8%
   * - Spelling variants (2,000)
     - 98.7%
     - 96.5%
     - 96.5%
     - 96.2%
     - 94.9%

Spelling variants by change, found at 0.80: dropped letter 98.0%, swapped
letters 98.9%, transliteration 99.2%, typo 97.8%, reversed word order 91.9%,
dropped middle word 91.0%.

Unlisted customers (2,000 names, 409 of them companies):

.. list-table::
   :header-rows: 1
   :widths: 40 10 10 10 10 10

   * - Measure
     - 0.70
     - 0.80
     - 0.85
     - 0.90
     - 0.95
   * - Names raising at least one alert
     - 100%
     - 99.4%
     - 95.9%
     - 73.0%
     - 44.1%
   * - Hits per alerted name
     - 384
     - 201
     - 69
     - 17.9
     - 14.5

**The false-positive rate of name-only screening is high, and this is the main
finding of the run.** Common first-and-last names screened against 210,833
records (88,000 of them politically exposed persons and their relatives) almost
always meet a listed name that is similar. Of the 2,000 unlisted names:

- 112 (5.6%) are identical to a listed name: real namesakes that only a date of
  birth, nationality or identifier can tell apart.
- 610 (30.5%) have their best hit at exactly 0.95, the fixed score of the
  phonetic engine, whose Double Metaphone codes merge many surnames (for example
  Hussain, Hassan and Hosni all encode as HSN). Only 67 of the 4,000
  same-entity and spelling queries find their expected record at exactly that
  score.
- Wikidata's politically exposed persons supply 58% of the best false hits at
  0.90; US Consolidated Screening List records supply the most for company
  names.

Screening on more than the name (date of birth, country, identifiers) and
calibrating the per-engine scores are the next matching milestones on the
roadmap. Re-run this evaluation after each of them.

Limits of the evaluation: the unlisted names are generated, not drawn from a
real customer file; the same-entity pairs are those the lists themselves tie by
an identifier, which favours sanctioned companies and vessels; and every query
is name-only.

Latency and throughput (in process)
^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^

One screening at threshold 0.80 over all 210,833 records, single thread, 6,000
queries drawn from the sets above: mean 60.6 ms, p50 51.3 ms, p95 136.4 ms,
p99 214.9 ms, maximum 370.8 ms.

.. list-table::
   :header-rows: 1
   :widths: 20 25 25 25

   * - Threads
     - Screenings/s
     - p50
     - p99
   * - 1
     - 15
     - 52 ms
     - 247 ms
   * - 2
     - 28
     - 57 ms
     - 227 ms
   * - 4
     - 38
     - 86 ms
     - 334 ms
   * - 8
     - 38
     - 166 ms
     - 688 ms
   * - 16
     - 39
     - 339 ms
     - 1,232 ms
   * - 64
     - 38
     - 1,332 ms
     - 4,979 ms

Throughput levels off at the runner's 4 vCPUs, about 38 screenings a second or 3.3 million
a day. It is far lower than the OFAC SDN-only figures below because the index
is ten times larger and holds many common names, so far more candidates reach
the fuzzy and token engines per query.

Over HTTP (Vert.x server)
^^^^^^^^^^^^^^^^^^^^^^^^^

The Vert.x server loaded with every list on the same kind of runner (`run
37386340586 <https://github.com/AbgarSim/sieve-aml/actions/runs/37386340586>`_):
loading took 293 s and the process held 3.3 GB resident afterwards (10 GB
maximum heap). ``sieve-benchmark http`` then posted the 6,000 query names at
threshold 0.80 for 20 s per level after a 5 s warm-up, with client and server
sharing the 4 vCPUs.

.. list-table::
   :header-rows: 1
   :widths: 15 20 20 20 20 10

   * - Clients
     - Requests/s
     - p50
     - p95
     - p99
     - Errors
   * - 1
     - 18
     - 46 ms
     - 122 ms
     - 182 ms
     - 0
   * - 4
     - 45
     - 74 ms
     - 199 ms
     - 281 ms
     - 0
   * - 16
     - 44
     - 295 ms
     - 785 ms
     - 1,227 ms
     - 0
   * - 64
     - 44
     - 1,376 ms
     - 1,973 ms
     - 2,562 ms
     - 0
   * - 256
     - 46
     - 5,557 ms
     - 6,366 ms
     - 6,777 ms
     - 0

A first run the same evening (`run 37384943162
<https://github.com/AbgarSim/sieve-aml/actions/runs/37384943162>`_) found the
server screening one request at a time: 11 requests a second at every client
count and 27 timeouts at 256 clients, because every connection was served by
one event loop that also ran the match. Screening now runs on Vert.x's worker
threads, and the table above is the run after that change.

Reproduce
^^^^^^^^^

Run the ``Benchmark`` workflow from the Actions tab, or locally:

.. code-block:: bash

   mvn -B package -pl sieve-benchmark -am -DskipTests
   java -Xmx10g -jar sieve-benchmark/target/sieve-benchmark-0.1.0-SNAPSHOT.jar \
     real --exclude UA_NSDC --out benchmark-report
   # with a server running and loaded:
   java -jar sieve-benchmark/target/sieve-benchmark-0.1.0-SNAPSHOT.jar \
     http --url http://localhost:8080/api/v1/screen --names benchmark-report/names.txt

``benchmark-report/queries.tsv`` lists every evaluation query with the expected
record, its score and the best hit.

OFAC SDN only, earlier results
------------------------------

The sections below are the original measurements against the OFAC SDN list
alone, on a laptop, through the Spring Boot server, and were already in the
repository on 28 April 2026. They predate the other lists and the current name
normalisation, so they are not comparable with the run above.

Test Environment
^^^^^^^^^^^^^^^^

- **Hardware:** Apple Silicon (M-series), 16GB RAM
- **JVM:** Java 21 (Eclipse Temurin)
- **Dataset:** OFAC SDN (~20,000 sanctioned entities, ~100,000 names including aliases)
- **Tool:** Custom HTTP stress test using virtual threads (``sieve-benchmark``)

Optimization Evolution
^^^^^^^^^^^^^^^^^^^^^^

.. list-table::
   :header-rows: 1
   :widths: 30 20 20 15

   * - Version
     - Single-Thread Latency
     - Peak Throughput
     - Improvement
   * - v1 — Baseline (linear scan)
     - 590ms
     - 4 req/s
     - —
   * - v2 — N-gram + name cache
     - 12ms
     - 435 req/s
     - 100×
   * - v3 — All optimizations
     - 7.5ms
     - 931 req/s
     - 230×

Detailed Results
^^^^^^^^^^^^^^^^

v1 — Baseline
"""""""""""""

Full linear scan with per-query normalization. Every query normalizes every
entity name and runs Jaro-Winkler against all ~100,000 names.

.. code-block:: text

   ═══ Phase 2: Sustained Load ═══
   Concurrency  Requests  Throughput  Avg (µs)     P50 (µs)     P99 (µs)     Errors
   200          100       4           18,007,406   17,784,685   22,290,343   0

   Peak throughput:  4 req/sec
   Avg latency:      18,007,406 µs (18 seconds)

v2 — N-gram Index + Name Cache
""""""""""""""""""""""""""""""

Pre-normalized names at index load time. Trigram inverted index reduces
candidate set from 20,000 to ~50–200 entities per query.

.. code-block:: text

   ═══ Phase 2: Sustained Load ═══
   Concurrency  Requests  Throughput  Avg (µs)  P50 (µs)  P99 (µs)  Errors
   200          100       435         131,320   125,504   225,753   0

   Peak throughput:  435 req/sec
   Avg latency:      131,320 µs

v3 — Full Optimization Suite
""""""""""""""""""""""""""""

All optimizations applied: threshold-aware early exit, ThreadLocal array
reuse, length-ratio pre-filter, memoized normalization, reduced logging.

.. code-block:: text

   ═══ Phase 1: Ramp-Up ═══
   Concurrency  Requests  Throughput  Avg (µs)  P50 (µs)   P99 (µs)   Errors
   1            250       131         7,549     7,207      12,358     0
   10           250       755         12,624    11,486     34,036     0
   50           250       903         46,084    39,016     151,771    0
   100          250       943         83,796    80,736     228,419    0

   ═══ Phase 2: Sustained Load ═══
   Concurrency  Requests  Throughput  Avg (µs)  P50 (µs)   P99 (µs)   Errors
   200          1000      931         175,530   119,844    621,418    0

   ═══ Phase 3: Threshold Sensitivity ═══
   Threshold  Throughput  Avg (µs)  P99 (µs)
   0.70       1,042       76,814    292,844
   0.80       894         84,522    364,805
   0.85       899         92,824    379,863
   0.90       1,109       71,145    266,972

   Peak throughput:  931 req/sec
   Avg latency:      175,530 µs (includes HTTP overhead)

Optimization Breakdown
^^^^^^^^^^^^^^^^^^^^^^

.. list-table::
   :header-rows: 1
   :widths: 40 30 30

   * - Optimization
     - Technique
     - Impact
   * - Pre-normalized name cache
     - ``ConcurrentHashMap`` per entity
     - Eliminates ~100k regex ops/query
   * - N-gram inverted index
     - Trigram → entity ID lookup
     - 20,000 → ~50 candidates
   * - Threshold-aware early exit
     - Length-ratio upper bound check
     - Skips impossible comparisons
   * - ThreadLocal array reuse
     - Reusable ``boolean[]`` in JaroWinkler
     - Zero GC pressure in hot path
   * - Length-ratio pre-filter
     - Skip if name lengths differ >3×
     - Further reduces candidate set
   * - Memoized normalization
     - Cached ``NameNormalizer`` results
     - No redundant regex for repeated queries
   * - Hot-path logging reduction
     - ``log.info`` → ``log.debug``
     - Eliminates string formatting overhead
   * - CompositeEngine fast path
     - Skip dedup for single engine
     - Reduces HashMap allocation

Where Time Is Spent (v3)
^^^^^^^^^^^^^^^^^^^^^^^^

At 7.5ms single-thread latency, the matching engine itself accounts for
<1ms. The remaining time is Spring Boot HTTP overhead:

.. list-table::
   :header-rows: 1
   :widths: 40 30

   * - Component
     - Estimated Time
   * - JSON deserialization (Jackson)
     - ~1–2ms
   * - Bean validation (``@Valid``)
     - ~0.5ms
   * - **Matching engine**
     - **~0.4ms**
   * - JSON serialization (response)
     - ~2–4ms
   * - HTTP/TCP + servlet dispatch
     - ~1–2ms

Running Benchmarks
^^^^^^^^^^^^^^^^^^

These runs used an HTTP stress tool that is no longer in the module; the
``http`` command above replaces it. Run JMH microbenchmarks (engine-level, no HTTP):

.. code-block:: bash

   java -jar sieve-benchmark/target/sieve-benchmark-0.1.0-SNAPSHOT.jar jmh
