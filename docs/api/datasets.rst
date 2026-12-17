Dataset versions and list health
================================

Both servers number every refresh that changes the loaded data, keeps what each one added,
changed and removed, and raises an alert when a list fails to load or shrinks sharply. These
endpoints let a system that mirrors Sieve's data catch up on changes, and let an operator see
which lists need attention.

.. contents:: On this page
   :local:
   :depth: 2

Dataset versions
----------------

After each refresh the server compares the refreshed lists with what was loaded before, record by
record. A record counts as **changed** only when its listed content changed (names, dates,
addresses, identifiers, programmes, remarks, relations and so on); fetching the same record again
with a new timestamp is not a change. A refresh that changes nothing makes no version.

Each version has a number counting from 1, the time it was made, the number of records loaded
after it, and a ``contentDigest`` of every record's content: two versions with the same digest hold
the same data. Versions are appended to ``sieve.datasets.file`` (default
``data/dataset-versions.jsonl``) and numbering continues from that file after a restart. The
most recent 500 versions are served from memory.

The screening audit trail records the version a screening ran against, as
``v<number>:<contentDigest>`` in ``datasetVersion``, so a past result can be tied to the exact
data behind it.

``GET /api/v1/datasets``
   Versions, newest first, with counts and the lists that changed.

   .. code-block:: json

      [
        {
          "number": 12,
          "createdAt": "2026-12-13T02:00:41Z",
          "totalEntities": 318204,
          "contentDigest": "3f9c0a1b2c3d4e5f",
          "added": 4,
          "changed": 9,
          "removed": 1,
          "lists": ["OFAC_SDN"]
        }
      ]

``GET /api/v1/datasets/{number}``
   One version with the ids of every record it added, changed and removed, per list. 404 for an
   unknown version.

   .. code-block:: json

      {
        "number": 12,
        "createdAt": "2026-12-13T02:00:41Z",
        "totalEntities": 318204,
        "contentDigest": "3f9c0a1b2c3d4e5f",
        "sources": {
          "OFAC_SDN": {
            "entities": 18421,
            "added": ["OFAC_SDN-55102"],
            "changed": ["OFAC_SDN-36092"],
            "removed": ["OFAC_SDN-12007"]
          }
        }
      }

``GET /api/v1/changes?since=N&limit=10000``
   Every record change in the versions after ``since``, oldest first, as
   ``{"version", "listSource", "id", "change"}`` with ``change`` one of ``ADDED``, ``CHANGED``,
   ``REMOVED``. Poll with the last version you processed. ``limit`` is capped at 100,000; a page
   always ends on a whole version unless one version alone is larger than the limit.

Refresh schedule per list
-------------------------

Each list is refreshed on its own cron, ``sieve.lists.<list>.refresh-cron`` (Spring cron format,
six fields). A list without its own cron is refreshed daily at 02:00. Each run fetches that list
alone, so a slow or failing site does not hold up the others.

.. code-block:: yaml

   sieve:
     lists:
       ofac-sdn:
         refresh-cron: "0 0 */4 * * *"   # every four hours
       un-consolidated:
         refresh-cron: "0 30 2 * * *"

List alerts
-----------

On the Vert.x server the same settings come from the environment: ``SIEVE_DATASETS_FILE``
(default ``data/dataset-versions.jsonl``; empty keeps versions in memory only),
``SIEVE_ALERTS_MAX_DROP_SHARE``, ``SIEVE_ALERTS_MIN_RECORDS`` and ``SIEVE_ALERTS_WEBHOOK_URL``.
Each list refreshes on its own schedule on the Vert.x server too: ``SIEVE_REFRESH_CRON_<LIST>``,
else ``SIEVE_REFRESH_CRON``, else 2 AM daily. It runs the data quality checks below
only when it has a database (``SIEVE_DATABASE_URL``), since the reports are stored there; without
one it raises no ``QUALITY_FAILED`` alerts.

A refresh keeps the previously loaded records of a list, and raises an alert, when:

* the fetch or the parse fails (``FETCH_FAILED``);
* the fetch returns no records while the list had some, or loses more than
  ``sieve.alerts.max-drop-share`` of a list's records (default 0.5, that is half) on a list of at
  least ``sieve.alerts.min-records`` records (default 20) (``SHARP_DROP``). A genuine large
  delisting is then loaded only after the limit is raised or the list is reloaded by hand;
* the records were loaded but fail a data quality check (``QUALITY_FAILED``, see below).

``GET /api/v1/alerts`` lists the most recent 200 alerts since the server started, newest first:

.. code-block:: json

   [
     {
       "source": "UN_CONSOLIDATED",
       "kind": "SHARP_DROP",
       "message": "UN Consolidated dropped from 1002 to 120 records (more than 50%); keeping the previous list",
       "previousCount": 1002,
       "fetchedCount": 120,
       "at": "2026-12-13T02:30:12Z"
     }
   ]

When ``sieve.alerts.webhook-url`` is set, each alert is also posted there as the same JSON object
(``Content-Type: application/json``). Delivery is best effort: a failed post is logged and not
retried.

Data quality
------------

Every dataset version is published with a quality report for each list it changed (roadmap 4.5).
The checks look for what makes screening on a list less reliable:

.. list-table::
   :header-rows: 1

   * - Check
     - Fails when
   * - ``records``
     - the list holds no record
   * - ``unusable-name``
     - more than ``sieve.quality.unusable-name`` (1%) of records have a blank primary name or one
       without a letter, such as ``18``
   * - ``duplicate-id``
     - two records share an id
   * - ``bad-birth-date``
     - more than ``sieve.quality.bad-birth-date`` (1%) of dates of birth lie in the future or
       before 1880
   * - ``unresolved-country``
     - more than ``sieve.quality.unresolved-country`` (5%) of nationality, citizenship and address
       country values resolve to no country (lists write some places as regions or former
       countries, hence the higher limit)

Each check reports its count, the number of values it looked at, the share, the limit and up to
five failing examples. A report also gives completeness for information: the share of
individuals with a date of birth, and of records with a country, an identifier or an alias. A
list that fails a check is still loaded, and a ``QUALITY_FAILED`` alert goes to
``GET /api/v1/alerts`` and the alert webhook. On its first start with stored data the server
checks every list once.

``GET /api/v1/quality`` gives each list's latest report and whether all pass;
``GET /api/v1/datasets/{number}/quality`` gives the reports published with one version. The
Vert.x server serves both when it has a database, with the limits in
``SIEVE_QUALITY_UNUSABLE_NAME``, ``SIEVE_QUALITY_BAD_BIRTH_DATE`` and
``SIEVE_QUALITY_UNRESOLVED_COUNTRY``; it checks every list once after its first load.

.. code-block:: json

   {
     "passed": false,
     "failing": ["UN_CONSOLIDATED"],
     "lists": [
       {
         "source": "UN_CONSOLIDATED", "version": 42, "checkedAt": "2026-12-14T02:31:05Z",
         "records": 1002, "passed": false,
         "checks": [
           {"name": "unresolved-country",
            "description": "Nationality, citizenship or address country that resolves to no country",
            "count": 61, "total": 980, "share": 0.0622, "limit": 0.05, "passed": false,
            "examples": ["Kashmir", "Netherlands Antilles"]}
         ],
         "completeness": {"dateOfBirth": 0.91, "country": 0.88, "identifier": 0.64, "alias": 0.77}
       }
     ]
   }

Configuration
-------------

.. code-block:: yaml

   sieve:
     datasets:
       file: data/dataset-versions.jsonl   # empty keeps versions in memory only
     alerts:
       webhook-url: ""                     # e.g. a Slack or Teams incoming webhook
       max-drop-share: 0.5                 # 1.0 turns the drop check off
       min-records: 20
     quality:                              # highest share of failing values that still passes
       unusable-name: 0.01
       bad-birth-date: 0.01
       unresolved-country: 0.05
