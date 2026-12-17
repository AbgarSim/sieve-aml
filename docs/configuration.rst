Configuration Reference
=======================

All ``sieve.*`` properties for both server implementations.

Matching
--------

.. list-table::
   :header-rows: 1
   :widths: 35 10 10 45

   * - Property
     - Type
     - Default
     - Description
   * - ``sieve.screening.default-threshold``
     - ``double``
     - ``0.80``
     - Minimum score to include in results
   * - ``sieve.screening.max-results``
     - ``int``
     - ``50``
     - Maximum matches returned per query
   * - ``sieve.screening.max-batch-size``
     - ``int``
     - ``1000``
     - Maximum names per batch request

Lists
-----

.. list-table::
   :header-rows: 1
   :widths: 35 10 10 45

   * - Property
     - Type
     - Default
     - Description
   * - ``sieve.load-all-lists``
     - ``bool``
     - ``true``
     - Load every list Sieve supports (the Vert.x server does the same); when
       false, only lists enabled under ``sieve.lists`` load
   * - ``sieve.lists.<list>.enabled``
     - ``bool``
     - ``true``
     - Switch one list on or off; ``<list>`` is the source in lower case with
       hyphens, e.g. ``ofac-sdn``, ``eu-consolidated``, ``ca-consolidated``
   * - ``sieve.lists.<list>.url``
     - ``URI``
     - *(official source)*
     - Override the download URL, for lists whose provider takes one
   * - ``sieve.lists.<list>.refresh-cron``
     - ``cron``
     - ``0 0 2 * * *``
     - The list's own refresh schedule

Address
-------

.. list-table::
   :header-rows: 1
   :widths: 35 10 10 45

   * - Property
     - Type
     - Default
     - Description
   * - ``sieve.address.libpostal-enabled``
     - ``bool``
     - ``true``
     - Use libpostal JNI for address parsing
   * - ``sieve.address.data-dir``
     - ``Path``
     - *(system)*
     - Override libpostal data directory

Audit
-----

.. list-table::
   :header-rows: 1
   :widths: 35 10 10 45

   * - Property
     - Type
     - Default
     - Description
   * - ``sieve.audit.enabled``
     - ``bool``
     - ``true``
     - Emit audit events after each screening
   * - ``sieve.audit.emitter``
     - ``String``
     - ``logging``
     - Emitter type: ``logging``, ``noop``, or custom bean name

Batch
-----

.. list-table::
   :header-rows: 1
   :widths: 35 10 10 45

   * - Property
     - Type
     - Default
     - Description
   * - ``sieve.batch.max-size``
     - ``int``
     - ``1000``
     - Hard limit on batch request size
   * - ``sieve.batch.timeout-ms``
     - ``long``
     - ``30000``
     - Maximum wall-clock time for a batch request

Vert.x Server (CLI / Environment)
----------------------------------

The Vert.x server reads configuration from CLI flags and environment variables
(CLI takes precedence over env vars, which take precedence over defaults).

.. list-table::
   :header-rows: 1
   :widths: 20 25 10 45

   * - Flag
     - Env Var
     - Default
     - Description
   * - ``--port``
     - ``SIEVE_PORT``
     - ``8080``
     - HTTP listen port
   * - ``--threshold``
     - ``SIEVE_THRESHOLD``
     - ``0.80``
     - Default match threshold
   * - ``--max-results``
     - ``SIEVE_MAX_RESULTS``
     - ``50``
     - Max results per query
   * - ``--max-batch-size``
     - ``SIEVE_MAX_BATCH_SIZE``
     - ``1000``
     - Max names per batch
   * - ``--ofac``
     - ``SIEVE_OFAC_ENABLED``
     - ``true``
     - Enable OFAC SDN
   * - ``--eu``
     - ``SIEVE_EU_ENABLED``
     - ``false``
     - Enable EU Consolidated
   * - ``--un``
     - ``SIEVE_UN_ENABLED``
     - ``false``
     - Enable UN Consolidated
   * - ``--uk``
     - ``SIEVE_UK_ENABLED``
     - ``false``
     - Enable UK HMT

Further Vert.x settings, from the environment only; each matches a Spring server setting:

.. list-table::
   :header-rows: 1
   :widths: 30 20 50

   * - Env Var
     - Default
     - Description
   * - ``SIEVE_REFRESH_CRON``
     - ``0 0 2 * * *``
     - Refresh schedule for every list without its own (Spring six-field cron, server time zone)
   * - ``SIEVE_REFRESH_CRON_<LIST>``
     - 
     - One list's own schedule, for example ``SIEVE_REFRESH_CRON_OFAC_SDN``; the Spring server's ``sieve.lists.<list>.refresh-cron``
   * - ``SIEVE_DATASETS_FILE``
     - ``data/dataset-versions.jsonl``
     - Dataset version log; empty keeps it in memory. Keep it on persistent storage when a database is set
   * - ``SIEVE_ALERTS_MAX_DROP_SHARE / _MIN_RECORDS / _WEBHOOK_URL``
     - ``0.5 / 20 / none``
     - List drop guard and the alert webhook
   * - ``SIEVE_DATABASE_URL / _USER / _PASSWORD``
     - none
     - PostgreSQL; turns on the audit trail, re-runs, alert decisions, monitoring and quality reports
   * - ``SIEVE_AUDIT_TOKEN``
     - none
     - Bearer token for the audit, decision and monitoring endpoints; they answer 403 while it is empty
   * - ``SIEVE_AUDIT_RETENTION_DAYS``
     - ``0``
     - Remove audit records older than this once a day; 0 keeps them
   * - ``SIEVE_SECOND_REVIEW``
     - none
     - Which decisions need a second reviewer: ``none``, ``cleared`` or ``all``
   * - ``SIEVE_MONITORING_ENABLED / _WEBHOOK_URL``
     - ``true / none``
     - Re-screen monitored customers after each new dataset version, and where changes are posted
   * - ``SIEVE_QUALITY_UNUSABLE_NAME / _BAD_BIRTH_DATE / _UNRESOLVED_COUNTRY``
     - ``0.01 / 0.01 / 0.05``
     - Data quality limits
   * - ``SIEVE_ONBOARDING_CASE_FILE``
     - ``data/onboarding-cases.jsonl``
     - Where onboarding scans are appended; empty keeps none
   * - ``SIEVE_ONBOARDING_MAX_HITS``
     - ``10``
     - Most hits shown per party in an onboarding scan
   * - ``SIEVE_ONBOARDING_ALLOWED_ORIGINS``
     - ``https://sieveaml.org``
     - Comma-separated pages allowed to call the onboarding scan from a browser
   * - ``SIEVE_COMPANIES_HOUSE_API_KEY``
     - none
     - Free Companies House API key. With it, an onboarding scan that gives ``ukCompanyNumber``
       also screens the company's current owners from the UK register

Spring Boot Auto-Configuration
------------------------------

The Spring Boot server auto-registers all beans (``EntityIndex``, ``MatchEngine``,
``AddressMatchService``, ``IngestionOrchestrator``) based on ``@ConfigurationProperties``
bound to the ``sieve.*`` namespace. See :doc:`spring-integration` for details.
