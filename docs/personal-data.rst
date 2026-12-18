Personal Data
=============

Sieve's sanctions, wanted and debarment lists name people because an authority listed them. Its
politically exposed person (PEP) data is different. It names people because of the office they
hold, and their relatives and close associates (RCAs) because of who they are related to, not
because anyone accused them of anything. This page sets out how Sieve handles that data
(roadmap 4.6).

.. note::

   This page states how the Sieve project handles personal data. It is not legal advice. If you
   run Sieve, you are the controller of the data your deployment holds and screens against.
   Check your own legal basis and retention rules with your data protection officer.

What is held
------------

* **PEPs** come from Wikidata (CC0): living people who hold, or held in the last five years, a
  national office of the kinds in Article 3(9) of Directive (EU) 2015/849: heads of state and
  government, ministers and deputy ministers, central bank governors, chiefs of defence and
  commanders-in-chief, members of parliament, judges, ambassadors, attorneys general and party
  leaders. The heads of first-level regions, such as state governors, are included as well.
* **RCAs** are the living people Wikidata links to a PEP as spouse, partner, child, parent,
  sibling, other relative or business partner.
* For each person Sieve keeps the name and aliases, dates of birth, citizenships, the offices or
  links that make them a PEP or RCA, and the Wikidata item. It holds no contact details,
  addresses or identity document numbers for them.

* **UK company owners.** The UK PSC Sanction-Linked source reads the Companies House register
  of people with significant control, which names the living people who own or control UK
  companies, with their month and year of birth, nationality and address. Sieve uses those
  details only to recognise the parties that are already on a sanctions list. For a UK company
  that is itself on a list, it also keeps the owners the register names, so that the company's
  page shows who stands behind it: the name, whether the owner is a person or a company, the
  country of residence or registration, how the owner controls the company and since when.
  Birth dates, nationalities and addresses are not kept. An owner who is not on a list is never a
  record of their own, so screening and search never return them. About anyone else in the
  register Sieve keeps nothing.
* **Owner lookup during onboarding.** A server run with a Companies House API key looks up the
  current owners of a UK company when an onboarding scan gives its company number, and screens
  them alongside the declared parties. Their name, month and year of birth, nationality or
  country of registration and share are used for the scan and kept in that server's case file
  and audit trail, like any other party in the scan. This happens only on the server of whoever
  runs it, at their request; the public site never does it.

Where it goes
-------------

* The public site and its nightly snapshot show **counts only**: no PEP or RCA record is
  published there, in the bulk downloads or through the public MCP server.
* A Sieve server that loads the PEP list screens against it and returns these records to its
  own users. That is the deployment's processing, under the deployment's legal basis.

Legal basis
-----------

Sieve holds PEP and RCA data so that firms can meet the enhanced due diligence duties that
anti-money-laundering law places on them for PEPs, their family members and persons known to be
close associates (Articles 18, 20 to 23 of Directive (EU) 2015/849, and the EU AML Regulation
from 10 July 2027). The project relies on **legitimate interests** (Article 6(1)(f) GDPR and UK
GDPR): supporting the prevention of money laundering, terrorist financing and corruption, which
the AML rules themselves recognise as a matter of public interest. The data is limited to what
identifies the person and explains their exposure. It comes from public sources only, and it is
not published record by record.

PEP status is not special category data and is not data about criminal offences. Sieve does not
infer or store political opinions.

Because the data is not collected from the people themselves, this page also serves as the
information that Article 14 GDPR requires.

Retention
---------

* A PEP is kept while in office and for **five years** after leaving it. That is longer than the
  twelve months the EU minimum requires (Article 22 of Directive (EU) 2015/849) and in line with
  the risk-based practice most firms follow. A term with no recorded end that began more than 40
  years ago is treated as ended.
* An RCA is kept only while they are linked to a PEP who is kept.
* Each nightly refresh rebuilds the list from Wikidata, so a person who falls outside these
  rules leaves the data with the next refresh.
* A server keeps past record versions so past screenings can be re-run (roadmap 4.2). These
  are kept as long as the audit trail requires, set by ``sieve.audit.retention-days``.

Your rights and removal requests
--------------------------------

Anyone may ask whether Sieve holds data about them, ask for it to be corrected, object to it, or
ask for it to be erased. Write to **privacy@sieveaml.org** and say which record you mean (a
Wikidata item or the name and office is enough). We answer within one month.

* An owner shown on a listed UK company's page is removed the same way, under the list
  ``UK_PSC_LINKED`` and the id the page gives for the entry (``psc-`` followed by the register's
  own id). Correct the register itself through Companies House.
* A PEP or RCA record that is not also an official listing is removed when the request is
  upheld. It is added to ``removals.tsv`` in ``sieve-ingest``
  (``dev/sieve/ingest/privacy/removals.tsv``) with the list, the record id, the date and a
  ground (``erasure``, ``objection``, ``inaccurate`` or ``no-longer-pep``). The file holds ids
  only, never names or reasons in words.
* Every fetch applies the file, so the record leaves the screening index, the snapshot counts
  and every Sieve server with the next refresh, and stays out even while Wikidata still holds
  it. What other records say about the person goes too: the relation, the remark and program
  that name them, and a relative whose only link was to them.
* An official sanctions, wanted, debarment, export-control or crime listing is not removed,
  because firms are required to screen against it. The request then goes to the authority that
  publishes the list, and Sieve follows its decision with the next refresh.
* Wrong data is best corrected at the source as well. Wikidata can be edited by anyone, and
  Sieve picks the change up the next night.

A deployment can add its own removals on top of the shipped file with
``sieve.privacy.removals-file`` (``SIEVE_REMOVALS_FILE``), in the same format.

Subject access reports
----------------------

A firm that runs a Sieve server holds screening records about its own customers: what was
screened, the possible matches, the decisions its analysts took and the monitoring results. When
a customer asks for their data (Article 15 GDPR and UK GDPR), both servers can draft the answer
from those records. The endpoints need a database and sit behind the same bearer token as the
audit trail.

1. ``POST /api/v1/subject-access/items`` lists what is held. Give the day the request arrived
   (``receivedOn``, the answer is due one month later) and the customer ``references`` the
   requester is known by. ``names`` also finds screenings sent without a reference; check each
   of those, as a name can belong to someone else.
2. ``POST /api/v1/subject-access/report`` drafts the answer: the information Article 15(1) and
   (2) lists (purposes, categories, recipients, retention, rights, complaints, source, automated
   processing) and a copy of the data. ``withhold`` names the items held back under an exemption,
   for example anything that would reveal a suspicion report; ``exclude`` names those that are
   about someone else. Neither leaves a trace in the report. Add ``?format=markdown`` for the
   letter alone.

.. code-block:: json

   {
     "subjectName": "Jane Example",
     "receivedOn": "2026-12-18",
     "references": ["CUST-1042"],
     "withhold": ["decision:5c1d0a3e-2b4f-4e6a-8c7d-9e0f1a2b3c4d"],
     "controller": "Example Bank Ltd",
     "contact": "dpo@example.com",
     "supervisoryAuthority": "the Information Commissioner's Office"
   }

The response holds the ``report`` for the requester and an ``internal`` record for the firm:
the items disclosed, withheld and excluded, the items disclosed that carried a check hint (such
as a decision with an analyst's note), and the SHA-256 of the report. The same record goes into
the audit trail as a ``SUBJECT_ACCESS`` record, which later subject access searches leave out.

The report is always a draft. A person checks it, decides what the law lets the firm hold back
(in the UK, the crime exemption in Schedule 2 to the Data Protection Act 2018; in the US, a
suspicious activity report may never be disclosed), and sends it. Staff names are never part of
the copy. ``recipients`` and ``retention`` replace the default wording with the firm's own; when
``retention`` is empty, the wording follows ``sieve.audit.retention-days``.

Access logging
--------------

The Spring server writes one line to the ``dev.sieve.personal-data.access`` logger for every
response that returns a PEP or RCA record. The line holds the path, the ``X-Sieve-Actor`` header,
the remote address and the record ids, never names. It covers screening results, batch
screening and the entity pages of a list. Route the logger to its own file and keep it as long
as your rules require. It can be turned off with ``sieve.privacy.access-log=false``.

.. code-block:: yaml

   sieve:
     privacy:
       access-log: true
       removals-file: ${SIEVE_REMOVALS_FILE:}
