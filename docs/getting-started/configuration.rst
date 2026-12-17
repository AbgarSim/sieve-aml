Configuration
=============

Sieve is configured via ``application.yml`` (or environment variables following
Spring Boot's relaxed binding rules).

Sanctions Lists
---------------

Both servers load every list Sieve supports by default, the same set in each.
Each list can be switched off, pointed at a custom URL (for lists whose provider
takes one), and given its own refresh schedule. A list is named by its source
in lower case with hyphens, for example ``ca-consolidated`` or ``wikidata-pep``;
lists not named under ``sieve.lists`` refresh at 2 AM daily. Set
``load-all-lists: false`` (or ``SIEVE_LOAD_ALL_LISTS=false``) to load only the
lists enabled under ``sieve.lists``. The Ukraine NSDC list loads only when
``SIEVE_NSDC_API_KEY`` is set.

.. code-block:: yaml

   sieve:
     load-all-lists: true
     lists:
       ofac-sdn:
         enabled: true
         url: https://sanctionslistservice.ofac.treas.gov/api/PublicationPreview/exports/SDN.XML
         refresh-cron: "0 0 2 * * *"    # 2 AM daily
       eu-consolidated:
         enabled: true
         url: https://webgate.ec.europa.eu/fsd/fsf/public/files/xmlFullSanctionsList_1_1/content?token=dG9rZW4tMjAxNw
         refresh-cron: "0 0 3 * * *"
       un-consolidated:
         enabled: true
         url: https://scsanctions.un.org/resources/xml/en/consolidated.xml
         refresh-cron: "0 0 4 * * *"
       uk-hmt:
         enabled: true
         url: https://sanctionslist.fcdo.gov.uk/docs/UK-Sanctions-List.xml
         refresh-cron: "0 0 5 * * *"
       wikidata-pep:
         enabled: false                 # example: leave one list out

Screening
---------

.. code-block:: yaml

   sieve:
     screening:
       default-threshold: 0.80   # Score cutoff when client omits threshold
       max-results: 50           # Maximum matches returned per request

Index Storage
-------------

The Spring server stores every entity in PostgreSQL, its system of record, and builds the
in-memory screening index from it at startup. PostgreSQL must be reachable when the server
starts; Flyway creates and upgrades the schema.

.. code-block:: yaml

   spring:
     datasource:
       url: jdbc:postgresql://${POSTGRES_HOST:localhost}:${POSTGRES_PORT:5432}/${POSTGRES_DB:sieve}?reWriteBatchedInserts=true
       username: ${POSTGRES_USER:sieve}
       password: ${POSTGRES_PASSWORD:sieve}

Address Normalization
---------------------

.. code-block:: yaml

   sieve:
     address:
       libpostal-enabled: false          # Requires native libpostal installation
       libpostal-data-dir: /opt/libpostal-data

Server
------

.. code-block:: yaml

   server:
     port: 8080

   logging:
     level:
       dev.sieve: INFO
       root: WARN

All properties can be overridden via environment variables using Spring Boot's
relaxed binding. For example:

.. code-block:: bash

   SIEVE_LISTS_OFAC_SDN_ENABLED=true
   SIEVE_SCREENING_DEFAULT_THRESHOLD=0.85
   SERVER_PORT=9090
