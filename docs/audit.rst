Audit & Compliance
==================

Every screening decision produces an immutable audit record — including no-match outcomes.

Stored audit trail
------------------

The Spring server stores every screening in the PostgreSQL table ``screening_audit``. The Vert.x
server does the same when it is given a database (see *Vert.x server* below); without one it only
logs each screening. The
``kind`` of a record says which call made it:

.. list-table::
   :header-rows: 1
   :widths: 25 75

   * - Kind
     - Call
   * - ``NAME``
     - ``POST /api/v1/screen``
   * - ``BATCH_NAME``
     - each name of ``POST /api/v1/screen/batch`` (the records share a ``batchId``)
   * - ``IDENTIFIER``
     - ``POST /api/v1/screen/identifier``
   * - ``ADDRESS``
     - ``POST /api/v1/screen/address``
   * - ``WALLET``
     - ``POST /api/v1/screen/wallet`` (threshold 1.0: an exact lookup)
   * - ``ONBOARDING``
     - ``POST /api/v1/onboarding/screen``; the result is the whole scan response, case id included
   * - ``MONITORING``
     - a monitored customer screened when added (``PUT /api/v1/monitoring/customers/{reference}``)
       or re-screened after a dataset change; the records of one run share a ``batchId``
   * - ``DECISION`` / ``DECISION_REVIEW``
     - a hit confirmed or cleared, and a second reviewer's answer (see below)
   * - ``SUBJECT_ACCESS``
     - a subject access report made with ``POST /api/v1/subject-access/report``: the request,
       the items withheld or excluded and a hash of the report (see :doc:`personal-data`)

A record holds:

- the request exactly as sent, and who sent it: the optional ``X-Sieve-Actor`` header (user or
  system) and ``X-Sieve-Reference`` header (your customer or case id)
- the results returned: entity id, name, list, score, name score, field, algorithm and evidence
- the outcome (``MATCH`` or ``NO_MATCH``; for onboarding the scan's verdict ``CLEAR``,
  ``REVIEW`` or ``MATCH``), match count, top score, threshold and duration
- the algorithm version (Sieve version and match engine)
- the dataset version: the numbered version of the loaded data and its content digest
  (``v<number>:<digest>``, see ``GET /api/v1/datasets``), with the entities per list and last
  update stored beside it; without dataset versions, a short hash of those counts

The screening response carries ``auditId``, the id of its record. If the record cannot be written
the screening still returns, without ``auditId``, and the failure is logged at ERROR.

**Append-only and tamper-evident.** Database triggers refuse ``UPDATE``, ``DELETE`` and
``TRUNCATE`` on the table. Each record also carries a SHA-256 hash of its content chained to the
previous record's hash, so a record changed or removed by someone who bypasses the triggers is
found by the next check.

.. list-table::
   :header-rows: 1
   :widths: 40 60

   * - Endpoint
     - Purpose
   * - ``GET /api/v1/audit``
     - Records, newest first. Filters: ``from``, ``to`` (ISO-8601), ``q`` (screened value
       contains), ``outcome``, ``actor``, ``reference``; paging with ``limit`` (max 500) and
       ``before`` (the ``nextBefore`` of the previous page)
   * - ``GET /api/v1/audit/{auditId}``
     - One record
   * - ``GET /api/v1/audit/export``
     - All matching records as JSON lines, oldest first, same filters
   * - ``GET /api/v1/audit/verify``
     - Recomputes the whole chain; returns ``intact``, the record count, ``headHash`` and, after
       a retention purge, ``purgedUpTo``
   * - ``POST /api/v1/audit/{auditId}/replay``
     - Re-runs the screening against the data it used (see below)

Write down ``headHash`` from time to time (in a ticket, an email or a signed report): a later
check that still reaches that hash proves nothing up to that point was changed.

**Re-running a past screening.** The server keeps every content each record has had, tagged
with the dataset versions it was valid in (table ``entity_revision``), so the records of any
version since it started keeping them can be rebuilt. ``POST /api/v1/audit/{auditId}/replay``
rebuilds the version named in the record's ``datasetVersion``, checks the rebuilt records against
that version's content digest, runs the stored request again and compares the results:

.. code-block:: json

   {
     "auditId": "91f596dd-386e-4e11-9e03-b6f8e777276e",
     "kind": "NAME",
     "query": "John Doe",
     "datasetVersion": "v42:9c1e0b7d4a2f3e61",
     "replayed": true,
     "datasetReproduced": true,
     "records": 237796,
     "algorithmThen": "sieve 0.1.0 CompositeMatchEngine+resolution",
     "algorithmNow": "sieve 0.1.0 CompositeMatchEngine+resolution",
     "sameResults": true,
     "differences": [],
     "results": [ ... ]
   }

- ``datasetReproduced`` is ``true`` when the rebuilt data is exactly the version's data.
- ``sameResults`` is ``true`` when the same records came back with the same scores in the same
  order; otherwise ``differences`` lists each record found only once or scored differently, with
  ``scoreThen`` and ``scoreNow``, and any other change (a wallet's ``linkedTo``, an onboarding
  ``verdict``) as ``field``, ``then`` and ``now``.
- The re-run uses today's match code and settings. When ``algorithmNow`` differs from
  ``algorithmThen``, a difference may come from the code rather than the data. Entity resolution,
  when the screening used it, is run on the rebuilt data with today's merge and split decisions.
- Every kind of screening can be re-run: name, batch, identifier, address, wallet and onboarding.
  For a wallet the comparison also covers the linked holders, and for an onboarding scan the
  verdict and each party's hits (scores to two decimals, as the scan returns them). Screenings
  recorded before dataset versions were numbered, and versions older than the first kept one,
  answer ``replayed: false`` with a ``reason``.
- A server that already held data starts keeping revisions from the version it had at its first
  start with this feature. The first re-run of a version takes a few seconds while its records
  are loaded; the last rebuilt version is kept in memory.

**Checking an export yourself.** A record's ``hash`` is SHA-256 over ``prevHash`` followed by
``seq``, ``id``, ``recordedAt``, ``kind``, ``batchId``, ``actor``, ``reference``, ``query``,
``outcome``, ``matchCount``, ``topScore``, ``threshold``, ``algorithmVersion``,
``datasetVersion``, ``durationMs``, ``request``, ``result`` and ``dataset``, each written as its
UTF-8 byte length, a colon and its text (``-1:`` when absent). ``request``, ``result`` and
``dataset`` are hashed as the compact JSON text they were stored as. The first record's
``prevHash`` is 64 zeros.

**Who can read it.** The records hold every name and detail you screen, so the audit endpoints
need a bearer token: set ``sieve.audit.read-token`` (environment variable ``SIEVE_AUDIT_TOKEN``)
and send ``Authorization: Bearer <token>``. While no token is set the endpoints answer ``403`` to
every request; a missing or wrong token gets ``401``. Every read that passes is logged on the
``dev.sieve.audit.access`` logger with the path, filters, ``X-Sieve-Actor`` header and remote
address, so access to the trail is on record too. Screening itself needs no token.

.. code-block:: bash

   curl -H "Authorization: Bearer $SIEVE_AUDIT_TOKEN" \
        "http://localhost:8080/api/v1/audit/export?from=2026-12-01T00:00:00Z" > audit.jsonl

**Retention.** ``sieve.audit.retention-days`` (default ``0``: keep for ever) sets how long records
are kept; a daily job (``sieve.audit.purge-cron``, default 04:30) removes older ones, oldest
first, stopping at the first record still within the period. It is the only way records leave
the table: the trigger lets a ``DELETE`` through only inside the purge's own transaction.
Each purge writes an append-only checkpoint (``screening_audit_purge``) with the position and
hash of the last record removed, and ``verify`` then checks the chain from the record after it
and reports ``purgedUpTo``. Set the period to what your rules require, for example five years
after the business relationship ends under the EU AML rules.

.. code-block:: yaml

   sieve:
     audit:
       read-token: ${SIEVE_AUDIT_TOKEN:}
       retention-days: 1825
       purge-cron: "0 30 4 * * *"

.. note::

   Someone with full rights on the database can still disable the triggers. The hash chain is
   what shows that happened: keep the ``headHash`` that ``verify`` returns somewhere outside the
   database from time to time.

Stored audit trail on the Vert.x server
---------------------------------------

The Vert.x server keeps the same trail in the same schema when ``SIEVE_DATABASE_URL`` is set
(with ``SIEVE_DATABASE_USER`` and ``SIEVE_DATABASE_PASSWORD``), for example
``jdbc:postgresql://localhost:5432/sieve``. It migrates the schema at startup, records ``NAME``,
``BATCH_NAME``, ``IDENTIFIER`` and ``WALLET`` screenings with their ``auditId``, and serves
``/api/v1/audit``, ``/audit/{id}``, ``/audit/export``, ``/audit/verify`` and
``/audit/{id}/replay`` behind
``SIEVE_AUDIT_TOKEN`` (closed with 403 while it is empty). ``SIEVE_AUDIT_RETENTION_DAYS`` removes
older records once a day. Both servers may write to one database: the chain head is locked per
append. Without ``SIEVE_DATABASE_URL`` the server stays in memory and the audit endpoints answer
404. It keeps record revisions as lists load, so its screenings, onboarding scans included, can
be re-run like the Spring server's. Keep ``SIEVE_DATASETS_FILE`` on persistent storage next to the database, since version
numbers must not start again from 1 while revisions are kept. Alert decisions work there too
(see *Handling alerts* below), and so do customer monitoring and data quality reports.

Ongoing monitoring of customers
-------------------------------

A customer screened once can be listed tomorrow. The Spring server keeps a portfolio of customers
and re-screens all of them whenever a list refresh records a new dataset version, then reports
what changed for each customer (roadmap 4.3). The endpoints hold customer names, so they sit
behind the same bearer token as the audit trail.

.. list-table::
   :header-rows: 1

   * - Endpoint
     - What it does
   * - ``PUT /api/v1/monitoring/customers/{reference}``
     - Adds a customer under your own reference with a normal screening request (name, date of
       birth, country, identifiers, threshold...), screens it now and returns its hits: ``201``
       when added, ``200`` when an existing customer's request was replaced.
   * - ``GET /api/v1/monitoring/customers/{reference}``
     - The customer, its request and the hits it has now.
   * - ``GET /api/v1/monitoring/customers?after=&limit=``
     - Lists customers in reference order; pass ``next`` as ``after`` for the next page.
   * - ``DELETE /api/v1/monitoring/customers/{reference}``
     - Stops monitoring; the customer's logged changes and audit records stay.
   * - ``GET /api/v1/monitoring/events?reference=&after=&limit=``
     - The change log, oldest first. Poll with ``after`` set to the last ``next`` to get only
       what is new.
   * - ``POST /api/v1/monitoring/run``
     - Re-screens every customer now and returns the run.
   * - ``GET /api/v1/monitoring/status``
     - Portfolio size, settings and the last run.

**What counts as a change.** Each customer's current hits are stored with a digest of the listed
record. After a re-screen a hit is ``NEW`` (the customer did not match the record before),
``CHANGED`` (still a hit, but the list changed the record, for example a new alias or program) or
``REMOVED`` (no longer a hit, for example after a delisting). A score that moves while the record
stays the same is not a change. Every change goes to the append-only ``monitoring_event`` table
with the run, the dataset version and the audit record of the screening that found it.

**Audit trail.** Every screening of a monitored customer is stored in the audit trail as kind
``MONITORING`` with the customer's reference: on add with the caller's ``X-Sieve-Actor``, in a
run with actor ``sieve-monitoring`` and the run id as ``batchId``. These records can be re-run
with ``POST /api/v1/audit/{auditId}/replay`` like a name screening.

**Webhook.** Set ``sieve.monitoring.webhook-url`` (``SIEVE_MONITORING_WEBHOOK_URL``) and each run
that found changes is posted as JSON. Runs without changes post nothing; a customer being added
posts nothing either, since the caller already has the hits. More than 500 changes are split into
several posts with ``part`` and ``parts``.

.. code-block:: json

   {
     "text": "Sieve monitoring: 1 change for 1 customer at v42:9f1c0a7d3e5b2a10",
     "runId": "e914d8a8-2103-4a7e-abc7-b2bd69cad054",
     "cause": "DATASET",
     "datasetVersion": "v42:9f1c0a7d3e5b2a10",
     "screened": 1250,
     "changes": [
       {"id": 311, "at": "2026-12-14T03:12:09Z", "cause": "DATASET", "reference": "CUST-1",
        "change": "NEW", "list": "OFAC_SDN", "entityId": "36735", "name": "PETROV, Ivan",
        "score": 0.97, "datasetVersion": "v42:9f1c0a7d3e5b2a10",
        "auditId": "dc2efcb2-b1cd-464e-942e-3a6c2ae2e5cb"}
     ]
   }

.. code-block:: yaml

   sieve:
     monitoring:
       enabled: true          # re-screen after every new dataset version
       webhook-url: ${SIEVE_MONITORING_WEBHOOK_URL:}

Runs happen one at a time on a background thread; versions recorded while a run is waiting share
it. Each run re-screens the whole portfolio, which takes about as long as screening each customer
once.

**Vert.x server.** With ``SIEVE_DATABASE_URL`` set, the Vert.x server serves the same
``/api/v1/monitoring`` endpoints behind ``SIEVE_AUDIT_TOKEN`` and re-screens the portfolio after
every new dataset version. ``SIEVE_MONITORING_ENABLED`` (default ``true``) and
``SIEVE_MONITORING_WEBHOOK_URL`` play the roles of the settings above. Customers are monitored
with a name screening request, as on the Spring server.

Handling alerts: confirm or clear a hit
---------------------------------------

An analyst who has looked at a hit records the outcome (roadmap 4.4). A decision is taken on one
hit of a screening stored in the audit trail, for the customer that screening named in
``X-Sieve-Reference``: ``CONFIRMED`` (the hit is the customer) or ``CLEARED`` (a false
positive), always with a note and the analyst in ``X-Sieve-Actor``. Decisions sit behind the
same bearer token as the audit trail.

.. code-block:: bash

   curl -X POST http://localhost:8080/api/v1/decisions \
        -H "Authorization: Bearer $SIEVE_AUDIT_TOKEN" -H "X-Sieve-Actor: alice" \
        -H "Content-Type: application/json" \
        -d '{"auditId": "870a2130-b118-4c3d-b416-68ebef6f018e", "list": "OFAC_SDN",
             "entityId": "36735", "decision": "CLEARED",
             "note": "Customer born 1990, the listed person 1965"}'

.. list-table::
   :header-rows: 1

   * - Endpoint
     - What it does
   * - ``POST /api/v1/decisions``
     - Confirms or clears a hit (``201``). Refused with ``400`` when the screening has no
       reference, the record was not one of its hits, or there is no note or actor.
   * - ``GET /api/v1/decisions?reference=&pending=&before=&limit=``
     - Decisions, newest first; ``pending=true`` lists those waiting for a second reviewer.
   * - ``GET /api/v1/decisions/{id}``
     - One decision with its review and ``status``: ``IN_FORCE``, ``PENDING`` or ``REJECTED``.
   * - ``POST /api/v1/decisions/{id}/review``
     - ``{"approved": true, "note": "..."}`` from a second reviewer, who must not be the person
       who decided. A decision is reviewed once.

**Allow list.** A clearance in force works as an allow list entry for that customer and record:
later screenings sent with the same ``X-Sieve-Reference`` mark the hit with its ``decision``,
and ``openMatches`` counts only the hits still alerting. Monitoring logs a change on a cleared
hit with ``cleared: true`` and leaves it out of the webhook. The clearance keeps a digest of the
record as it was listed: when the list changes the record (a new alias, date of birth or
program), the clearance stops applying, the hit shows ``recordChanged: true`` and alerts again
until someone looks at it. The latest decision in force on a hit wins, so a later confirmation
replaces a clearance.

**Second reviewer.** ``sieve.decisions.second-review`` (``SIEVE_SECOND_REVIEW``) sets which
decisions need a second person before they apply: ``none`` (default), ``cleared`` (four eyes on
every clearance) or ``all``. A pending or rejected decision leaves the one before it in force.

**Record.** Decisions and reviews are append-only (``alert_decision`` and ``alert_review``,
Flyway V8) and each is also stored in the audit trail as kind ``DECISION`` (outcome the
decision) or ``DECISION_REVIEW`` (outcome ``APPROVED`` or ``REJECTED``), with the customer's
reference. Together with the screening it was taken on and that screening's dataset version, a
decision can be explained end to end.

**Vert.x server.** With ``SIEVE_DATABASE_URL`` set, the Vert.x server serves the same four
endpoints behind ``SIEVE_AUDIT_TOKEN``, reads ``SIEVE_SECOND_REVIEW`` the same way, and marks
the hits of name, batch and identifier screenings sent with ``X-Sieve-Reference``. Errors come
back as ``{"error": "..."}`` with the same status codes. Both servers can share one database, so
a decision taken on one applies to screenings on the other.

Audit events in the library and Vert.x server
---------------------------------------------

What Gets Logged
^^^^^^^^^^^^^^^^

.. list-table::
   :header-rows: 1
   :widths: 30 70

   * - Field
     - Description
   * - ``eventId``
     - UUID v4, unique per screening event
   * - ``screenedName``
     - The query name exactly as submitted
   * - ``threshold``
     - Match threshold applied
   * - ``matchCount``
     - Number of entities that exceeded the threshold
   * - ``topMatches``
     - List of ``(entityId, score, algorithm)`` tuples for the top results
   * - ``outcome``
     - ``MATCH``, ``NO_MATCH``, or ``ERROR``
   * - ``screenedAt``
     - ISO-8601 timestamp of the screening
   * - ``durationMs``
     - Wall-clock time for the screening operation

AuditEvent Record
^^^^^^^^^^^^^^^^^

.. code-block:: java

   public record ScreeningAuditEvent(
       String eventId,
       String screenedName,
       double threshold,
       int matchCount,
       List<AuditMatchEntry> topMatches,
       String outcome,
       Instant screenedAt,
       long durationMs
   ) {
       public record AuditMatchEntry(
           String entityId, double score, String algorithm) {}
   }

AuditEmitter SPI
^^^^^^^^^^^^^^^^

The ``ScreeningAuditEmitter`` interface defines a single method:

.. code-block:: java

   public interface ScreeningAuditEmitter {
       void emit(ScreeningAuditEvent event);

       static ScreeningAuditEmitter logging() { /* SLF4J INFO */ }
       static ScreeningAuditEmitter noop()    { /* discard */ }
   }

**Registering a custom emitter:**

.. code-block:: java

   ScreeningAuditEmitter kafkaEmitter = event -> {
       producer.send(new ProducerRecord<>("audit-topic",
           event.eventId(), objectMapper.writeValueAsString(event)));
   };

   var handler = new ScreeningHandler(
       matchEngine, entityIndex, objectMapper, config, kafkaEmitter);

Built-in implementations:

- ``ScreeningAuditEmitter.logging()`` — writes each event as a structured SLF4J INFO message
- ``ScreeningAuditEmitter.noop()`` — discards events silently (for testing)

Immutability & Tamper Evidence
^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^

.. warning::

   ``ScreeningAuditEvent`` is a Java ``record`` — all fields are final and the
   instance is immutable after construction. For tamper-evident audit trails,
   persist events to an append-only store (Kafka topic with compaction disabled,
   write-once S3 bucket, or an immutable ledger database) and include a
   cryptographic hash chain if your compliance framework requires it.
