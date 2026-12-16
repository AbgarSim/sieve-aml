Entity resolution
=================

One party is often listed by several regimes: the same person can be on the OFAC, EU, UK and
Canadian lists, each spelling the name its own way. Both servers group such records into one
**resolved entity** and collapse screening results to the best-scoring record per entity, so an
analyst sees the party once with every listing attached.

.. contents:: On this page
   :local:
   :depth: 2

How records are grouped
-----------------------

After every refresh (the servers check every 30 seconds whether the loaded records changed),
records are grouped by the cross-list matcher the nightly snapshot also uses: names compared
word by word after normalisation, with an agreeing date of birth or a shared identifier needed for
anything short of a near-exact name, never two records of one list in one entity, and never a
person with a company. Reviewers' decisions are then applied on top (see below).

A resolved entity's id is ``entity-<lead record id>``, where the lead is the record on the earliest
list with the lowest id, so the id stays the same from one refresh to the next while that record
is listed.

Until the first grouping after startup finishes, screening returns every record as before.

In screening results
--------------------

``/screen`` and ``/screen/batch`` return one result per resolved entity: the record that scored
best, with two more fields:

.. list-table::
   :header-rows: 1
   :widths: 25 15 60

   * - Field
     - Type
     - Description
   * - ``results[].resolvedId``
     - string
     - The resolved entity the record belongs to
   * - ``results[].otherListings[]``
     - array
     - The same party's records on other lists: ``id``, ``listSource``, ``primaryName``. Absent
       when the party is on one list only

To screen without grouping, turn it off: ``sieve.resolution.enabled: false`` on the Spring server,
``SIEVE_RESOLUTION_ENABLED=false`` on Vert.x.

GET /api/v1/resolution/entities/{id}
------------------------------------

The resolved entity a record belongs to (both servers): ``resolvedId``, every grouped record as
``records[]`` (earliest list first) and the reviewers' ``decisions[]`` that name any of them.

Merge and split decisions
-------------------------

Automatic grouping can miss a match or join two different people. A reviewer's decision corrects
it and is kept by record id, so it applies again after every refresh, including after a record
leaves a list and comes back.

- ``MERGE``: the two records are the same party; their entities are joined.
- ``SPLIT``: the two records are different parties; the second is taken out of the first's entity.

Decisions apply oldest first, so a later decision about the same records wins. A merge between a
person and a company is skipped.

.. code-block:: http

   POST /api/v1/resolution/decisions HTTP/1.1
   Content-Type: application/json
   X-Sieve-Actor: analyst-7

   {
     "kind": "SPLIT",
     "entityId": "ofac-sdn-12345",
     "otherEntityId": "eu-6789",
     "note": "Different dates of birth on the source documents"
   }

The response (201) is the stored decision with its ``id``, ``decidedAt`` and ``decidedBy`` (the
``X-Sieve-Actor`` header when the body names nobody). Grouping runs again within seconds.
``GET /api/v1/resolution/decisions`` lists every decision; ``DELETE
/api/v1/resolution/decisions/{id}`` withdraws one, so automatic matching decides that pair again.

Decisions are kept in a tab-separated file, ``data/resolution-decisions.tsv`` by default
(``sieve.resolution.decisions-file``; ``SIEVE_RESOLUTION_DECISIONS`` on Vert.x). Both servers
serve the decision endpoints; with resolution off, the Vert.x server answers them with 404.
