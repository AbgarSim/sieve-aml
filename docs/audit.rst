Audit & Compliance
==================

Every screening decision produces an immutable audit record — including no-match outcomes.

Stored audit trail (Spring server)
----------------------------------

The Spring server stores every screening in the PostgreSQL table ``screening_audit``. The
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

Write down ``headHash`` from time to time (in a ticket, an email or a signed report): a later
check that still reaches that hash proves nothing up to that point was changed.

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
