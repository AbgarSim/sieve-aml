REST API Reference
==================

Sieve exposes a RESTful API at ``/api/v1`` for sanctions screening, list
management, and health checks. All endpoints accept and return JSON.

**Base URL:** ``http://localhost:8080/api/v1``

**Swagger UI:** ``http://localhost:8080/swagger-ui.html`` (interactive docs
available when the server is running)

.. toctree::
   :maxdepth: 2

   screening
   resolution
   datasets
   lists
   pep
   health

Two servers, one API
--------------------

Sieve ships two servers, Spring Boot (``sieve-spring-server``) and Vert.x
(``sieve-server``), and both are supported. They load the same lists and offer
the same routes, listed in `routes.tsv <routes.tsv>`_; each server has a test
that fails when its routes and that table disagree. The endpoint logic and the
PostgreSQL stores live in shared modules (``sieve-store`` above all), so both
answer with the same fields.

The Spring server always uses PostgreSQL. The Vert.x server keeps everything in
memory unless ``SIEVE_DATABASE_URL`` is set; the audit trail, re-runs, alert
decisions, customer monitoring and data quality reports need it and answer 404
without it. The other differences: the Vert.x server answers errors with
``{"error": "..."}`` rather than a problem detail, and takes its settings from
environment variables (see :doc:`../configuration`). Both servers write list
records with the same fields, listed in ``entity-fields.txt`` and checked by a
test in each server.

Error Handling
--------------

All errors follow `RFC 7807 Problem Details <https://www.rfc-editor.org/rfc/rfc7807>`_:

.. code-block:: json

   {
     "type": "about:blank",
     "title": "Bad Request",
     "status": 400,
     "detail": "Name must not be blank",
     "instance": "/api/v1/screen"
   }

Common HTTP Status Codes
------------------------

.. list-table::
   :header-rows: 1
   :widths: 15 85

   * - Code
     - Meaning
   * - ``200``
     - Request succeeded
   * - ``400``
     - Invalid request parameters (validation failure)
   * - ``500``
     - Internal server error
