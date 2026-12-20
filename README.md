<p align="center">
  <a href="https://sieveaml.org/">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="docs/sieve-aml-wordmark-dark.svg">
      <img src="docs/sieve-aml-wordmark-light.svg" alt="Sieve AML" width="460">
    </picture>
  </a>
</p>

<p align="center"><b>Open-source sanctions screening, rebuilt every night from the official lists.</b></p>

<p align="center">
  <a href="https://github.com/AbgarSim/sieve-aml/actions/workflows/ci.yml"><img src="https://github.com/AbgarSim/sieve-aml/actions/workflows/ci.yml/badge.svg" alt="CI"></a>
  <a href="https://sieveaml.org/"><img src="https://github.com/AbgarSim/sieve-aml/actions/workflows/dashboard.yml/badge.svg" alt="Nightly site build"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-blue.svg" alt="License: MIT"></a>
  <img src="https://img.shields.io/badge/Java-21-orange.svg" alt="Java 21">
  <a href="https://scorecard.dev/viewer/?uri=github.com/AbgarSim/sieve-aml"><img src="https://api.scorecard.dev/projects/github.com/AbgarSim/sieve-aml/badge" alt="OpenSSF Scorecard"></a>
  <a href="https://glama.ai/mcp/servers/AbgarSim/sieve-aml"><img src="https://glama.ai/mcp/servers/AbgarSim/sieve-aml/badges/score.svg" alt="Sieve MCP server on Glama" height="20"></a>
  <a href="https://github.com/AbgarSim/sieve-aml/releases/latest"><img src="https://img.shields.io/github/v/release/AbgarSim/sieve-aml?sort=semver" alt="Latest release"></a>
</p>

<p align="center">
  <a href="https://sieveaml.org/"><b>Live site</b></a> ·
  <a href="#quick-start"><b>Quick start</b></a> ·
  <a href="#demo"><b>Demo</b></a> ·
  <a href="#data-sources"><b>Data sources</b></a> ·
  <a href="#performance-and-accuracy"><b>Accuracy</b></a> ·
  <a href="ROADMAP.md"><b>Roadmap</b></a>
</p>

<p align="center">
  <a href="https://sieveaml.org/"><img src="https://sieveaml.org/share/hero.png" alt="Sanctions watch: the latest listings drawn on a world map from each listing authority to the countries they concern" width="100%"></a>
  <br><sub>The <a href="https://sieveaml.org/">Sanctions watch</a>, pictured every night from the live data.</sub>
</p>

Sieve fetches sanctions, export-control, debarment, wanted-person and politically exposed person (PEP) lists from 311 official sources, turns them into one entity model with relations and provenance, and screens names, crypto wallets, customers and payment messages against them. It runs as a CLI, two REST servers, an MCP server for AI assistants and a public site, **[sieveaml.org](https://sieveaml.org/)**, rebuilt from the lists every night. MIT licensed.

## Why Sieve

- **The lists are public, but hard to use.** Each authority publishes in its own format (XML, JSON, CSV, XLSX, ODS, HTML, PDF), spells names its own way and changes its files from time to time. Sieve reads all of them into one model, every night, and keeps where every value came from.
- **Screening should be checkable.** The matching engines, the thresholds and the measured accuracy on the real lists are all in this repository, and every screening on the Spring server is stored in a hash-chained audit trail.
- **A name is not enough.** Date of birth, country, identifiers, address and gender are weighed into the score, wallet addresses are matched exactly, and records of the same party on different lists are joined into one profile with its links.
- **Free to run anywhere.** In memory for speed, on PostgreSQL as a system of record, in a browser on the published data, or inside an AI assistant.

## Quick start

**Try it without installing anything:** search a name or wallet at [sieveaml.org/#/search](https://sieveaml.org/#/search), or check a payment message at [sieveaml.org/#/payment](https://sieveaml.org/#/payment). Nothing typed there leaves the browser.

**Run it yourself** (Java 21 and Maven 3.9):

```bash
mvn clean verify -DskipTests

# Screen a name: exit 0 no match, 1 match, 2 error
java -jar sieve-cli/target/sieve-cli-0.1.0-SNAPSHOT.jar screen "John Doe"

# Or serve the REST API on :8080
java -jar sieve-server/target/sieve-server-0.1.0-SNAPSHOT.jar
```

**Or with Docker:** `docker compose up sieve-server` (in memory) or `docker compose up sieve-spring` (with PostgreSQL).

More: [CLI](#cli), [REST API](#rest-api), [AI assistants (MCP)](#ai-assistants-mcp), [more ways in](#more-ways-in).

## Demo

A recording of the [public site](#the-public-site) on the real lists: the sanctions watch map as it opens with the latest night's listings, a story and a country on it, screening a name, one profile combining a person's records across lists, that person's association graph and investigation dossier, a payment message check, the year in review, what changed overnight, enforcement actions, the data overview and a list's own page. It is kept in [`docs/demo/`](docs/demo/) and re-recorded by the Demo workflow when the site changes.

<p align="center">
  <img src="docs/demo/walkthrough.gif" alt="Walkthrough: screening a name, one profile across lists, the association graph, the dossier and a payment check" width="640">
</p>

<p>
  <img src="docs/demo/watch-country.png" alt="Sanctions watch with one country picked: its listed parties placed at the cities of their addresses, and the country's risk profile" width="49%">
  <img src="docs/demo/payment.png" alt="Payment message check: every party and bank on a payment's route screened" width="49%">
</p>
<p>
  <img src="docs/demo/entity.png" alt="Entity profile combining the records of one person across lists" width="32%">
  <img src="docs/demo/graph.png" alt="Association graph of an entity's relations" width="32%">
  <img src="docs/demo/review.png" alt="The year in review: every new listing of the year on a map" width="32%">
</p>

The recorder is [`dashboard/demo/record.mjs`](dashboard/demo/record.mjs); `npm run demo` in `dashboard/` records one locally against `npm run preview` (see [dashboard/README.md](dashboard/README.md#demo)).

## The public site

**[sieveaml.org](https://sieveaml.org/)** is rebuilt every night from every list by the Dashboard workflow. Everything runs in the reader's browser on the published data: nothing typed or opened on it is uploaded. Politically exposed persons are counted but their records are not published there. Its five sections:

- **Watch** (the opening page): a full-screen map of what moved in sanctions, opening with the latest night's new listings drawn as lines from each authority to the countries they concern. Layers for listings, delistings, enforcement actions, regulator notices and unverified breach news; association arcs, vessel owners to flags, shipping lanes, chokepoints, ship-to-ship transfer areas, ports, critical-mineral sites and diversion corridors; country shading by listed entities, AML country risk, vessel flags, export controls or ownership; stories (Russia oil, Russia, Iran shadow fleet, Export controls, Ownership 50%) and program focus. A picked country shows its risk profile and splits into the cities of its listed parties' addresses. Beside it, the change log night by night and the **year in review**.
- **Screen**: a typo-tolerant search of every record by name or wallet address with date of birth, country, identifiers and address weighed in, and a printable screening record; one profile per party across lists with its association graph and a printable **investigation dossier**; **onboarding** (a passport or ID read from a photo, a basic live face check, then the customer, owners, directors and wallets screened in one go); a **payment message** check for ISO 20022 pacs.008 and SWIFT MT103; a **daily rescreen** of a customer file; and an optional second opinion on a hit, with rule checks first and Claude's advisory reading only with the reader's own API key.
- **Enforcement**: published penalties and criminal cases from OFAC, OFSI, FinCEN and the DOJ, news of suspected breaches marked unverified, and a form to report one, published only after review.
- **Data**: totals per list, data quality, benchmarks, a page per list, record history (was a name on a list on a given night), test data with listed parties in disguise and an answer key, and the nightly [bulk downloads](https://sieveaml.org/#/downloads) as CSV, JSON Lines and a [FollowTheMoney](https://followthemoney.tech/) entity file (`entities.jsonl.gz`).
- **About**: the project and its author.

The data comes from `sieve snapshot`; the site lives in [`dashboard/`](dashboard/README.md).

```bash
# Write the data files, then serve the site on them
java -jar sieve-cli/target/sieve-cli-0.1.0-SNAPSHOT.jar snapshot --out snapshot
cd dashboard && npm install && npm run dev
```

## Data sources

**311 list sources**: sanctions, terrorism, wanted, debarment and regulatory lists from national governments and agencies, the United Nations, INTERPOL's public Red Notices, the European Union (Europol's most wanted and two ESMA registers among them), the World Bank, the Inter-American, Asian and African Development Banks and the EBRD; politically exposed persons from more than 150 parliaments, chambers and legislatures (the European Parliament, the US Congress and the 50 US state legislatures among them), Wikidata, the CIA's directory of world leaders, France's register of elected officials and Brazil's PEP list; GLEIF for state-owned and sanction-linked companies; and the UK company register for companies that listed parties control; ships banned or detained under three port State control agreements. 241 are fetched every night; Ukraine's NSDC list waits on an API key. Each source's licence is checked before its records go into the [nightly downloads](https://sieveaml.org/#/downloads).

| Region | Lists | Includes |
|--------|------:|----------|
| International | 9 | UN Security Council consolidated list, INTERPOL Red Notices, Asian Development Bank sanctions, African Development Bank debarments and EBRD ineligible entities (all four fetched on the project's own runner), Inter-American Development Bank sanctions with the World Bank, ADB, AfDB and EBRD debarments it enforces, ships banned from the ports of the Paris MoU region and ships detained in the Tokyo and Black Sea MoU regions over the last twelve months (all three fetched on the project's own runner) |
| North America | 61 | OFAC SDN and Non-SDN, US Consolidated Screening List, BIS Entity and Military End-User lists, UFLPA Entity List, CBP forced-labor Withhold Release Orders and Findings, HHS-OIG, SAM.gov, Pennsylvania, New York, Kentucky, Maryland, Montana, Vermont, Washington, Missouri, Michigan and Arkansas Medicaid exclusions, OCC and Federal Reserve enforcement actions, SEC PAUSE alerts and parties to SEC distributions to harmed investors, State Department terrorist lists, Cuba Restricted and Prohibited Accommodations lists and anti-kleptocracy visa restrictions, FBI wanted, US Congress and state legislators, OPM PLUM data on federal policy positions, Canada's sanctions, terrorist list, House of Commons and Senate, District of Columbia excluded parties, FDA disqualified clinical investigators, BIS antiboycott cases, FinCEN special measures, Colorado, Kansas, Massachusetts, Ohio and Tennessee Medicaid terminations and exclusions, ORI research misconduct actions, FDIC failed banks, SEC litigation releases, DEA fugitives, State Department senior officials (these ten fetched on the project's own runner), United States (including Secret Service most wanted), United States (including ICE most wanted), United States (including FinCEN enforcement actions), United States (including CFTC enforcement actions), United States (including the BIS antiboycott Requester List), United States (including South Carolina Medicaid exclusions), United States (including North Dakota Medicaid exclusions), United States (including Indiana Medicaid terminations), United States (including Wyoming Medicaid exclusions), Canada (including heads of foreign missions), United States (including Nebraska Medicaid exclusions), United States (including Delaware Medicaid sanctioned providers) |
| Europe and global registries | 102 | EU consolidated, Official Journal, Sanctions Map and travel bans, ESMA sanctions and trading suspensions registers, UK (including the NCA most wanted list), Switzerland, France, Belgium (including the Flemish Parliament), Czech Republic (including the national sanctions list), Poland (including the Senate), Latvia, Ukraine (GUR War and Sanctions, SFMS terrorist list), Monaco, Moldova, Netherlands (including the police most wanted list), Slovenia (KPK business restrictions), Germany (BKA wanted persons), Lithuania (including state-owned enterprise managers), Estonia (Government sanctions), Europol most wanted, World Bank debarment, the European Parliament and 33 national and regional parliaments, French elected officials, Wikidata PEPs, CIA world leaders, GLEIF, Norges Bank's exclusions from the Government Pension Fund Global, Albania (Kuvendi), Montenegro (Skupština), the EU's Early Detection and Exclusion System, members of the European Committee of the Regions, FINMA final rulings, Germany's banned extremist organisations, Monaco's National Council, Moldova's procurement ban list (these six fetched on the project's own runner), Netherlands (including the Senate), Germany (including the Bundesrat), Liechtenstein (Landtag), San Marino (Great and General Council), Andorra (General Council), Belarus (Council of the Republic), Russia (Federation Council), Azerbaijan (Milli Məclis), Guernsey (disqualified directors), Luxembourg (CSSF administrative sanctions), UK (including the Russia financial and investment restrictions list), Liechtenstein (including Entsendegesetz violations), Azerbaijan (including the domestic sanctions list), Denmark (Finanstilsynet PEP list), Luxembourg (including communal mayors and aldermen), Russia (including the State Duma), Lithuania (including illegal gambling operators) |
| Asia-Pacific | 61 | Australia (including both houses of Parliament), New Zealand (including Parliament), Japan (including both houses of the Diet), Taiwan (including the Legislative Yuan), India (including the Lok Sabha), Indonesia (including the Regional Representative Council), the Philippines (Senate), Thailand, Malaysia (Bank Negara Malaysia alert list, Securities Commission investor alert list and Audit Oversight Board sanctions), the Philippines' GPPB procurement blacklist, Mongolia (State Great Khural), Kyrgyzstan (Jogorku Kenesh), Uzbekistan (Senate), Uzbekistan (Legislative Chamber), Bhutan (National Council), Australia (including the Parliament of Victoria), Pakistan's Senate, Kiribati's parliament; fetched on the project's own runner: the parliaments of New South Wales, South Australia, Western Australia and Tasmania and the ACT and Northern Territory assemblies, Hong Kong's Legislative Council, Singapore's Parliament and terrorism designations, Malaysia's Parliament, Nepal's Federal Parliament, Pakistan's National Assembly, Bangladesh's Parliament, Tonga's Legislative Assembly, the Marshall Islands' Nitijela, Kazakhstan's Kurultai, Turkmenistan (Mejlis), Tajikistan (Majlisi milli), Sri Lanka (Parliament), Timor-Leste (National Parliament), Solomon Islands (National Parliament), Macao (Legislative Assembly), Vanuatu (Parliament), Hong Kong (ICAC wanted persons), Hong Kong (Principal Officials), Hong Kong (including CEDB targeted financial sanctions), Micronesia (Congress), China (National People's Congress) |
| Middle East & Africa | 48 | Israel (including crypto seizures), Turkey (including the Grand National Assembly), Qatar (including the Shura Council), South Africa (including both houses of Parliament), Saudi Arabia, Iraq, Kenya (including both houses of Parliament), Nigeria, Tunisia, Egypt, Madagascar (National Assembly), DR Congo (National Assembly), Morocco (House of Representatives), Benin's National Assembly, Tunisia's National Council of Regions and Districts; fetched on the project's own runner: Tunisia's Assembly of the Representatives of the People, Bahrain's Council of Representatives, Saudi Arabia's Shura Council, the UAE Cabinet, Algeria's Council of the Nation, Palestine's national terrorist designations, the parliaments of Tanzania, Zambia and Zimbabwe, Rwanda (both chambers of Parliament), Ghana (Parliament), Côte d'Ivoire (Senate), Chad (Senate), Cameroon (National Assembly), Yemen (House of Representatives), Somalia (Senate), Burkina Faso (Legislative Assembly of the People), Gabon (Senate), Gabon (including the National Assembly), Cameroon (including the Senate), Kenya (including High Court judges), Senegal (National Assembly), Côte d'Ivoire (including the National Assembly), Kenya (including Court of Appeal judges), Kenya (including Environment and Land Court judges), Kenya (including Employment and Labour Relations Court judges) |
| Latin America | 29 | Argentina terrorism registry, Senate and Chamber of Deputies, Brazil slave labour register, debarment register (CEIS), Clean Company Act register (CNEP), TCU lists of firms unfit to bid and of people barred from office, Central Bank registers of people barred from bank boards and of prohibited auditors, PEP list, Chamber of Deputies and Senate, Chile's and Bolivia's chambers of deputies, Colombia's Senate and Chamber of Representatives, Paraguay's Congress, Honduras's National Congress, Peru's Congress, Nicaragua's National Assembly, Suriname's National Assembly, Bolivia's Senate, Panama's National Assembly and Uruguay's General Assembly (these three fetched on the project's own runner), Trinidad and Tobago (Parliament), Cayman Islands (including Grand Court judges), Cayman Islands (including Court of Appeal judges), Cayman Islands (including magistrates) |

<details>
<summary><b>Every list, with its publisher, format and size</b></summary>

### International

| Provider | Source | Format | Entities |
|----------|--------|--------|----------|
| UN Consolidated | UN Security Council; parties the comments cite by reference number become relations, typed by the words before them (member of, brother of, leader of) | XML | ~800 |
| IDB Sanctions | Inter-American Development Bank Group — sanctioned firms and individuals, plus the World Bank, ADB, AfDB and EBRD debarments it enforces; sanctions in force only | CSV | ~1,300 |
| INTERPOL Red Notices | INTERPOL — public extracts of Red Notices (people wanted for extradition): name, date of birth, nationalities | JSON | ~6,400 |
| ADB Sanctions | Asian Development Bank — debarred and sanctioned firms and individuals, with the cross-debarments it enforces; sanctions not yet lapsed only | JSON | ~1,500 |
| AfDB Debarred | African Development Bank Group — debarred firms and individuals, with the World Bank, ADB, IDB and EBRD debarments it enforces; debarments in force or marked ongoing | JSON | ~1,400 |
| EBRD Ineligible Entities | European Bank for Reconstruction and Development — firms and individuals ineligible for EBRD-financed projects: its own debarments, third-party findings and the World Bank, ADB, AfDB and IDB debarments it enforces; periods not yet ended only; fetched on the project's own runner | JSON | ~1,240 |
| Paris MoU Banned Ships | Paris MoU on Port State Control, published through EMSA — ships refused access to every port and anchorage of the Paris MoU region after multiple detentions, a jumped detention, a missed repair yard or no valid ISM certificate, with IMO number, flag, ISM company and each ban in force; fetched on the project's own runner | JSON | ~150 |
| Tokyo MoU Detentions | Tokyo MoU on Port State Control (APCIS) — ships detained in the ports of its Asia-Pacific member Authorities over the last twelve months, one vessel per IMO number with flag, type, gross tonnage, company and each detention; fetched on the project's own runner | HTML | ~1,500 |
| Black Sea MoU Detentions | Black Sea MoU on Port State Control — ships detained in the ports of Bulgaria, Georgia, Romania, the Russian Federation, Turkiye and Ukraine over the last twelve months, one vessel per IMO number with flag, type, tonnage, company and each detention; fetched on the project's own runner | HTML | ~180 |

### North America

| Provider | Source | Format | Entities |
|----------|--------|--------|----------|
| OFAC SDN | U.S. Treasury — Specially Designated Nationals; every digital currency address an entry lists is also a crypto wallet entity of its own, linked to its holder; the "Linked To" names in an entry's remarks and the owner a vessel record names become relations to the entries they name | XML | ~20,500 (incl. ~1,050 wallets) |
| OFAC Non-SDN | U.S. Treasury — Non-SDN Consolidated; same parser as the SDN list, so entries carry aliases, addresses, identifiers and wallets, and "Linked To" names in remarks become relations to the entries they name | XML | ~500 |
| US Trade CSL | U.S. Commerce Dept — Consolidated Screening List | JSON | ~12,500 |
| US BIS Entity List | U.S. Commerce Dept — Bureau of Industry and Security Entity List (from the CSL) | JSON | ~3,400 |
| US BIS MEU | U.S. Commerce Dept — Bureau of Industry and Security Military End-User List (from the CSL) | JSON | ~70 |
| US HHS-OIG LEIE | U.S. Dept of Health and Human Services, Office of Inspector General — people and businesses excluded from Medicare, Medicaid and other federal health care programs, with date of birth, NPI, address and the exclusion authority | CSV | ~84,000 |
| US SAM Exclusions | U.S. General Services Administration — SAM.gov exclusions: people, companies and vessels excluded from federal contracts and assistance, with excluding agency, exclusion type, UEI, CAGE code, address and dates | CSV | ~150,000 |
| US OCC Enforcement Actions | U.S. Office of the Comptroller of the Currency — enforcement actions against national banks, federal savings associations and their affiliated people and companies (orders, agreements, penalties, prohibitions), one record per subject with every action, penalty and termination date | JSON | ~4,100 |
| US Federal Reserve Enforcement Actions | Board of Governors of the Federal Reserve System — enforcement actions against banking organisations and their affiliated people (written agreements, cease-and-desist orders, penalties, prohibitions, Section 19 letters), one record per person or organisation with every action, its dates and a link to the order or press release | CSV | ~2,700 |
| US Pennsylvania Medicheck List | Pennsylvania Department of Human Services — people and businesses precluded from the Medical Assistance (Medicaid) program, with licence number, NPI, employer number, the business a person worked for and the preclusion dates; reinstated providers left out | CSV | ~6,700 |
| US Arkansas Excluded Provider List | Arkansas Department of Human Services — people and facilities excluded from doing business with the department (Medicaid, child care and nutrition programs), with the excluding division, facility and city | CSV | ~2,700 |
| US Michigan Sanctioned Provider List | Michigan Department of Health and Human Services — providers whose sanction (suspension, exclusion, termination, licence action) bars Medicaid payment, with provider category, NPI, licence number, city, sanction dates, sanctioning bodies and reason | XLSX | ~4,300 |
| US New York OMIG Exclusions | New York State Office of the Medicaid Inspector General — people and businesses excluded from New York Medicaid, with provider type, licence number, NPI and the date the exclusion took effect | XLSX | ~9,300 |
| US Kentucky Medicaid Terminations | Kentucky Department for Medicaid Services — people and practices terminated from or excluded in Kentucky Medicaid, with NPI, licence number, effective date and reason | XLSX | ~400 |
| US Maryland Sanctioned Providers | Maryland Department of Health — people and businesses terminated or sanctioned in Maryland Medicaid, with profession, sanction type, NPI, licence number, date and address | XLSX | ~1,600 |
| US SEC PAUSE | U.S. Securities and Exchange Commission — Public Alert: Unregistered Soliciting Entities: firms falsely claiming U.S. registration, fictitious regulators and impersonators of genuine firms, with category and a link to each alert; fetched on the project's own runner | HTML | ~1,800 |
| US SEC Distributions to Harmed Investors | U.S. Securities and Exchange Commission — companies and people named in enforcement actions whose funds the SEC may distribute to harmed investors, split from the case captions, with every case and a link to its page; fetched on the project's own runner | HTML | ~890 |
| US Montana Medicaid Exclusions | Montana Department of Public Health and Human Services — people and businesses excluded or terminated from Montana Medicaid, with profession, NPI, effective date and basis (HHS-OIG exclusion or state termination) | XLSX | ~170 |
| US Vermont Medicaid Exclusions | Department of Vermont Health Access — people and businesses excluded for cause from Vermont Medicaid, with provider id, NPI, provider type, city and state, reason and effective date | XLSX | ~70 |
| US Washington Medicaid Terminations | Washington State Health Care Authority — people and businesses terminated from or excluded in Apple Health (Medicaid), with licence number, NPI or ProviderOne number, date and action | XLSX | ~245 |
| US Missouri Medicaid Sanctions | Missouri Medicaid Audit and Compliance — people and businesses terminated from Missouri Medicaid, with NPI, licence number, termination date, provider type and reason | XLSX | ~270 |
| US Tennessee TennCare Terminated Providers | Tennessee Division of TennCare — people and businesses terminated from TennCare (Medicaid), with NPI, effective date and reason | JSON | ~20 |
| US ORI PHS Administrative Actions | U.S. Dept of Health and Human Services, Office of Research Integrity — researchers under PHS administrative actions for research misconduct (debarment, no advisory service, supervision), with the date each runs until | HTML | ~30 |
| US FDIC Failed Banks | Federal Deposit Insurance Corporation — insured banks that have failed since October 2000, with city, state, certificate number, closing date and acquiring institution | CSV | ~580 |
| US State Department Senior Officials | U.S. Department of State — senior officials and envoys from the biographies collection, with position and bureau (politically exposed persons) | HTML | ~240 |
| US DEA Fugitives | U.S. Drug Enforcement Administration — fugitives wanted for alleged federal violations, with the violations | HTML | ~510 |
| US Colorado Medicaid Terminated Providers | Colorado Department of Health Care Policy and Financing — people and businesses terminated for cause from Health First Colorado (Medicaid), with NPI, termination authority and effective date | XLSX | ~320 |
| US Kansas Medicaid Terminated Providers | Kansas Department of Health and Environment — people and businesses terminated from the Kansas Medical Assistance Program, with provider type, KMAP numbers, NPI, date and reason | XLSX | ~230 |
| US Massachusetts MassHealth Suspensions and Exclusions | Massachusetts Executive Office of Health and Human Services — people and businesses suspended or excluded from MassHealth (Medicaid), with provider type, NPI, reason and effective date | XLSX | ~300 |
| US Ohio Medicaid Excluded and Suspended Providers | Ohio Department of Medicaid — individuals and organisations excluded, suspended or terminated from Ohio Medicaid, with date of birth or address, NPI, provider ids, status and action date | XLSX | ~2,100 |
| US SEC Litigation Releases | U.S. Securities and Exchange Commission — companies and people named as defendants in its litigation releases since 1995, with release numbers, dates and links | HTML | parties of ~12,000 releases |
| US UFLPA Entity List | US DHS — Uyghur Forced Labor Prevention Act Entity List: entities whose goods are presumed made with forced labor and barred from US import | HTML | ~190 |
| US CBP Withhold Release Orders | US Customs and Border Protection — producers, prisons and fishing vessels named in Withhold Release Orders and Findings, whose goods are held at the border as made with forced labor (19 U.S.C. 1307); fetched on the project's own runner | CSV | ~70 |
| Canada Consolidated | Global Affairs Canada (SEMA, FACFOA, Terrorists) | XML | ~2,700 |
| CA Listed Terrorists | Public Safety Canada — entities listed as terrorist under section 83.05 of the Criminal Code, with aliases and the listing text | XML (Atom) | ~90 |
| US State FTO | U.S. Department of State — Foreign Terrorist Organizations under INA section 219, with designation dates; "aka" names and acronyms become aliases, delisted groups are left out | HTML | ~100 |
| US State TEL | U.S. Department of State — Terrorist Exclusion List (USA PATRIOT Act section 411); "a.k.a." and "f.k.a." names become aliases, delisted groups are left out | HTML | ~55 |
| US State Cuba Lists | U.S. Department of State — Cuba Restricted List (31 CFR 515.209) of entities tied to the Cuban military, intelligence and security services, and Cuba Prohibited Accommodations List (31 CFR 515.210) of hotels and casas, with addresses; fetched on the project's own runner, as the State Department refuses GitHub's | HTML | ~670 |
| US State Anti-Kleptocracy and Human Rights Visa Restrictions | U.S. Department of State — officials of foreign governments and their family members publicly designated under section 7031(c) for significant corruption or gross violations of human rights, from the yearly public listings, with country and relationship; fetched on the project's own runner | HTML | ~550 |
| US FBI Wanted | U.S. Federal Bureau of Investigation — wanted persons (open posters naming a suspect) | JSON | ~500 |
| Canada House of Commons Members | House of Commons of Canada — current MPs from the member search export, with riding and caucus (politically exposed persons; not on the public site) | XML | ~340 |
| Canada Senate Members | Senate of Canada — sitting senators from the Senate's list of senators, with affiliation, province or territory, appointment and retirement dates (politically exposed persons; not on the public site); fetched on the project's own runner | HTML | ~92 |
| US State Legislators | Open States — current members of the 50 state legislatures, DC and Puerto Rico, one CSV file per state (politically exposed persons; not on the public site) | CSV | ~7,400 |
| US Congress Members | congress-legislators project — current members of the US Senate and House of Representatives, with Bioguide id (politically exposed persons; not on the public site) | JSON | ~540 |
| US PLUM Policy and Supporting Positions | US Office of Personnel Management — people in filled policy and supporting positions of the federal executive branch (5 U.S.C. 3330f), with agency, position, appointment type and pay (politically exposed persons; not on the public site) | CSV | ~6,900 |
| US DC Excluded Parties List | DC Office of Contracting and Procurement — individuals and companies suspended or debarred from District contracts, with address, dates, agency and reason | HTML | ~26 |
| US FDA Disqualified Clinical Investigators | U.S. Food and Drug Administration — clinical investigators disqualified or restricted from receiving investigational products, with FDA center, city, state, status and date | HTML | ~181 |
| US BIS Antiboycott Violations | U.S. Commerce Dept — Bureau of Industry and Security: companies in Office of Antiboycott Compliance cases, with case id, order date and the order | HTML | ~100 |
| US FinCEN Special Measures | U.S. Treasury FinCEN — jurisdictions, financial institutions and transaction classes of primary money laundering concern under special measures, with finding and rule dates | HTML | ~22 |
| US Secret Service Most Wanted | U.S. Secret Service — most wanted fugitives, with reward offered and photo | HTML | ~31 |
| US ICE Most Wanted | U.S. Immigration and Customs Enforcement — active most wanted fugitives, with charges and photo | HTML | ~30 |
| US FinCEN Enforcement Actions | Financial Crimes Enforcement Network — Bank Secrecy Act enforcement actions against banks, casinos, money services businesses and their owners since 1999, one record per subject with each action's matter number and order | HTML | ~117 |
| US CFTC Enforcement Actions | Commodity Futures Trading Commission — people and companies named in enforcement action documents (complaints, orders, judgments), one record per party with every document | HTML | unknown |
| US BIS Antiboycott Requester List | U.S. Commerce Dept — Bureau of Industry and Security: parties reported to the Office of Antiboycott Compliance as having made boycott-related requests, with country and month listed | CSV | ~210 |
| US South Carolina Medicaid Exclusions | South Carolina Department of Health and Human Services — people and businesses excluded or terminated for cause in South Carolina Medicaid, with NPI, provider type, action and date | XLSX | ~1,370 |
| US North Dakota Medicaid Exclusions | North Dakota Health and Human Services — people and businesses excluded from North Dakota Medicaid, including Qualified Service Providers, with NPI, licence number, date and reason | XLSX | ~190 |
| US Indiana Medicaid Terminations | Indiana FSSA Office of Medicaid Policy and Planning — people and businesses terminated for cause from Indiana Medicaid and CHIP, with NPI, service locations and date | XLSX | ~110 |
| US Wyoming Medicaid Exclusions | Wyoming Department of Health — people and businesses excluded from Wyoming Medicaid, with provider type, provider or licence number and date | PDF | ~120 |
| Canada Foreign Heads of Mission | Global Affairs Canada (Office of Protocol) — heads of foreign missions accredited to Canada, and their spouses (politically exposed persons and relatives; not on the public site) | HTML | ~274 |
| US Nebraska Medicaid Excluded Providers | Nebraska Department of Health and Human Services — people and organisations excluded or terminated from Nebraska Medicaid, with NPI, provider type, sanction and dates | PDF | ~1,400 |
| US Delaware Sanctioned Providers | Delaware Department of Health and Social Services — people and businesses on the Delaware Medicaid Sanctioned Provider Report, with NPI, licence and DEA numbers, sanctioning body and dates | PDF | ~1,800 |

### Europe and global registries

| Provider | Source | Format | Entities |
|----------|--------|--------|----------|
| EU Consolidated | European Commission — Financial Sanctions; entries a remark names in full become relations, typed by the words before the name | XML | ~5,900 |
| EU Journal | EU Official Journal designations | XML | ~5,900 |
| EU Sanctions Map | EU Sanctions Map API | JSON | ~1,000 |
| EU Travel Bans | EU Travel Bans list | XML | ~5,900 |
| EU ESMA Sanctions | European Securities and Markets Authority — sanctions imposed by EU and EEA financial regulators (MiFID II, UCITS, EMIR, MAR), with LEI, authority, date and decision text | JSON | ~670 |
| EU ESMA Suspensions | European Securities and Markets Authority — issuers with instruments suspended from trading (still in force) or suspended or removed because of EU sanctions or market abuse, with LEI and ISINs | JSON | ~370 |
| UK HMT | FCDO — UK Sanctions List | XML | ~6,400 |
| UK Proscribed Organisations | Home Office — organisations proscribed under Schedule 2 of the Terrorism Act 2000, from the current text on legislation.gov.uk; bracketed names become aliases | XML | ~90 |
| UK Disqualified Directors | Companies House — register of people and companies disqualified from running a UK company (Company Directors Disqualification Act 1986), with date of birth and post town | HTML | ~10,000 |
| UK Parliament Members | UK Parliament — current members of the House of Commons and House of Lords, from the Members API (politically exposed persons; not on the public site) | JSON | ~1,450 |
| European Parliament Members | European Parliament — current MEPs from the open data API, with country and political group (politically exposed persons; not on the public site) | JSON | ~720 |
| German Bundestag Members | German Bundestag — sitting members and those within five years of leaving, from the master data file of all members since 1949, with date and place of birth (politically exposed persons; not on the public site) | XML (ZIP) | ~1,000 |
| Ukraine Verkhovna Rada Members | Verkhovna Rada of Ukraine — deputies of the 9th convocation from the open data portal, with date of birth (politically exposed persons; not on the public site) | JSON | ~400 |
| Poland Sejm Members | Chancellery of the Sejm — members of the current term from the Sejm API, with date and place of birth (politically exposed persons; not on the public site) | JSON | ~500 |
| Norway Storting Members | Stortinget — today's representatives from the open data service, with date of birth (politically exposed persons; not on the public site) | JSON | ~170 |
| Lithuania Seimas Members | Office of the Seimas — members of the current term from the Seimas open data service (politically exposed persons; not on the public site) | XML | ~150 |
| Switzerland Federal Assembly and Federal Council Members | Parliamentary Services — sitting members of both chambers, the Federal Council and the Chancellor, with date and place of birth (politically exposed persons; not on the public site) | JSON | ~250 |
| Netherlands House of Representatives Members | Tweede Kamer — sitting members from the open data service, with date and place of birth (politically exposed persons; not on the public site) | JSON | ~150 |
| Denmark Folketing Members and Ministers | Folketinget — sitting members and ministers from the open data service, with date of birth (politically exposed persons; not on the public site) | JSON | ~180 |
| Sweden Riksdag Members | Sveriges riksdag — serving members from the open data person list, with year of birth (politically exposed persons; not on the public site) | JSON | ~350 |
| Ireland Oireachtas Members | Houses of the Oireachtas — members of the current Dáil and Seanad from the open data API, with offices held (politically exposed persons; not on the public site) | JSON | ~240 |
| Czech Chamber of Deputies Members | Poslanecká sněmovna — members of the current term from the open data archive, with date of birth (politically exposed persons; not on the public site) | CSV | ~210 |
| Iceland Althingi Members | Alþingi — members seated today from the open XML service, with date of birth (politically exposed persons; not on the public site) | XML | ~67 |
| Belgian Chamber of Representatives Members | Chamber of Representatives — members of the current legislature from the member list page, with parliamentary group (politically exposed persons; not on the public site) | HTML | ~150 |
| Croatian Parliament Members | Hrvatski sabor — members of the current term from the English member list, with party and constituency (politically exposed persons; not on the public site) | HTML | ~150 |
| Bulgaria National Assembly Members | Народно събрание — members of the current Assembly from the member list API, Latin and Cyrillic names (politically exposed persons; not on the public site) | JSON | ~240 |
| Estonia Riigikogu Members | Riigikogu — sitting members from the open data API, with date of birth and faction (politically exposed persons; not on the public site) | JSON | ~101 |
| Luxembourg Chamber of Deputies Members | Chambre des Députés — the 60 deputies from the deputies page, with political group and constituency (politically exposed persons; not on the public site) | HTML | ~60 |
| Romania Senate Members | Senatul României — senators from the senators page, with date of birth, group and party (politically exposed persons; not on the public site) | HTML | ~134 |
| Italy Senate Members | Senato della Repubblica — sitting senators, including senators for life, from the open data SPARQL endpoint, with date and place of birth (politically exposed persons; not on the public site) | JSON | ~205 |
| Bosnia and Herzegovina House of Representatives Members | Parliamentary Assembly of BiH — members of the House of Representatives from the paged representative list, with caucus, party and electoral unit (politically exposed persons; not on the public site) | HTML | ~42 |
| Scottish Parliament Members | Scottish Parliament — current MSPs from the open data API, with party and constituency (politically exposed persons; not on the public site) | JSON | ~129 |
| Northern Ireland Assembly Members | Northern Ireland Assembly — sitting MLAs from the open data service, with party and constituency (politically exposed persons; not on the public site) | JSON | ~90 |
| Serbia National Assembly Members | National Assembly of Serbia — sitting deputies from the current legislature page, with party, hometown and birth year (politically exposed persons; not on the public site) | HTML | ~250 |
| Austria Nationalrat Members | Parlament Österreich — sitting members of the Nationalrat from the Parliament's filter API, with academic degrees, club, constituency and federal state (politically exposed persons; not on the public site); fetched on the project's own runner | JSON | ~183 |
| Spain Congress of Deputies Members | Congreso de los Diputados — deputies in office from the open data file, with constituency, group and electoral list (politically exposed persons; not on the public site; fetched on the project's own runner) | JSON | ~137 |
| Spain Senate Members | Senado — senators in the open data file of the current chamber's seats, with party and constituency or designating community (politically exposed persons; not on the public site; fetched on the project's own runner) | XML | ~68 |
| Romania Chamber of Deputies Members | Camera Deputaților — deputies in office from the alphabetical list, with constituency and parliamentary group (politically exposed persons; not on the public site; fetched on the project's own runner) | HTML | ~330 |
| Latvia Saeima Members | Latvijas Republikas Saeima — current deputies of the 15th Saeima from the deputies page, with constituency and faction (politically exposed persons; not on the public site; fetched on the project's own runner) | HTML | ~100 |
| Hellenic Parliament Members | Hellenic Parliament — MPs from the paged English list of CVs, with party and constituency (politically exposed persons; not on the public site; fetched on the project's own runner) | HTML | ~297 |
| Finland Eduskunta Members | Eduskunta — members in the seating table of the open data API, with party code and minister flag (politically exposed persons; not on the public site; fetched on the project's own runner) | JSON | ~200 |
| Malta Parliament Members | Parliament of Malta — members of the 15th legislature from the political groups page, with group and office (politically exposed persons; not on the public site; fetched on the project's own runner) | HTML | ~79 |
| Cyprus House of Representatives Members | House of Representatives — members from the English biographical notes page, with party and electoral district (politically exposed persons; not on the public site; fetched on the project's own runner) | HTML | ~56 |
| Slovenia National Assembly Members | Državni zbor — deputies from the open data file of persons and bodies, with date of birth, district and deputy group (politically exposed persons; not on the public site; fetched on the project's own runner) | XML | ~90 |
| CH SECO | Switzerland — State Secretariat for Economic Affairs | XML | ~5,700 |
| CH FINMA Warning List | Switzerland — FINMA warning list of companies and websites that may be operating without authorisation | JSON | ~2,400 |
| FR Trésor | France — Direction Générale du Trésor | JSON | ~6,000 |
| BE FOD | Belgium — FOD/SPF Finance | JSON | ~800 |
| CZ Terrorist List | Czech Republic — Government Regulation 210/2008 Coll. on special measures to combat terrorism, annex of people and groups, read from e-Sbírka; birth details and identity cards parsed, other names and acronyms become aliases | JSON | ~49 |
| PL MSWiA | Poland — Ministry of Interior and Administration | HTML | ~560 |
| PL GIIF Restrictive Measures | Poland — Ministry of Finance (GIIF) national list under art. 118(1)(2) of the AML/CFT Act; the UN lists the same page republishes are loaded from the UN | XLSX | ~2 |
| PL Police Wanted | Poland — Police wanted persons with published wanted notices (names and nicknames) | HTML | ~54,000 |
| LV FIU | Latvia — Financial Intelligence Unit | XML | ~160 |
| UA GUR War and Sanctions | Ukraine — Defence Intelligence (GUR) War and Sanctions portal: shadow-fleet and other vessels (IMO), ship masters, weapons-component and drone makers, Rostec companies, war financiers, managers, engineers, kidnappers of children, propagandists | HTML | ~4,700 |
| UA SFMS Terrorist List | Ukraine — State Financial Monitoring Service list of persons related to terrorist activity: national designations only (court-recognised terrorist organisations and groups, people convicted of terrorist offences); the UN entries it repeats are left out | XML | ~23 |
| EU Most Wanted | Europol / ENFAST — Europe's most wanted fugitives | HTML | ~50 |
| Germany BKA Wanted | Bundeskriminalamt — named people wanted for arrest, with date and place of birth, nationality, aliases and photo (fetched on the project's own runner, as the BKA refuses GitHub's) | HTML | ~40 |
| Netherlands Police Most Wanted | Politie — the national most wanted list, with date and place of birth, nationality, aliases and photo (fetched on the project's own runner, as politie.nl refuses GitHub's) | JSON | ~20 |
| World Bank Debarred | World Bank Group — firms and individuals debarred from Bank-financed contracts | JSON | ~1,500 |
| Wikidata PEPs | Wikidata — living holders of national offices (heads of state and government, ministers, central bank governors, military chiefs, members of parliament, judges, deputy ministers, ambassadors, attorneys general, party leaders) and the heads of first-level regions (state governors, regional premiers), current or within 5 years, plus their living relatives and close associates (spouses, partners, children, parents, siblings, relatives, business partners), each linked to their PEP; each PEP's listing reasons cite the directive category of the office and the state's own entry in the EU list of prominent public functions (OJ C/2023/724), which Sieve ships as a reference table | JSON (SPARQL) | ~81,000 PEPs, ~7,500 RCAs |
| CIA World Leaders | U.S. CIA — chiefs of state and cabinet members of foreign governments, one page per country (politically exposed persons; not on the public site) | JSON | ~5,850 |
| FR Elected Officials | French Ministry of the Interior — national register of elected officials: deputies, senators, MEPs, regional and departmental councillors, territorial assemblies, mayors (politically exposed persons; not on the public site) | CSV | ~40,000 |
| GLEIF State-Owned | Global Legal Entity Identifier Foundation — companies whose direct or ultimate accounting parent in the LEI register is a government entity (states, regions, cities, sovereign and public pension funds), with their government owners and the ownership links between them; LEI, registration number and BIC as identifiers | JSON (API) + CSV (relationship file) | ~1,300 |
| GLEIF Sanction-Linked | Global Legal Entity Identifier Foundation — companies whose accounts a party on the OFAC SDN or EU consolidated list consolidates, directly or through other companies, found by following the LEI register's relationship records down from the LEIs those lists state (the OFAC and EU 50% rules); each carries a link to the listed owner's record and is left out when it is listed itself | JSON (API) + CSV (relationship file) | ~70 |
| UK PSC Sanction-Linked | Companies House — UK companies that a party on the UK, OFAC SDN, EU or UN list controls (more than 50% of shares or votes, or the right to appoint the board), directly or through other UK companies, found by streaming the daily register of people with significant control; people are matched by name and month and year of birth (plus nationality for short names), companies by UK company number or by name and country; each carries a link to the listed owner's record, and dissolved or listed companies are left out | JSON (2.7 GB zip, streamed) + CSV | ~30 |
| MC Fund Freezing | Monaco — Budget and Treasury Dept | JSON | ~6,000 |
| MD Terror | Moldova — Security and Intelligence Service | XLSX | ~710 |
| NL Terrorism List | Netherlands — Ministry of Foreign Affairs national terrorism list (Sanctieregeling terrorisme 2007-II), with aliases, date and place of birth and the decision date | ODS | ~115 |
| LT Entry Bans | Lithuania — Migration Department list of foreigners banned from entering, with citizenship, date of birth, ban end date and legal basis (Magnitsky-type bans under Art. 133(4) of the Aliens Law) | JSON | ~285 |
| EE Government Sanctions | Estonia — Ministry of Foreign Affairs lists of people designated under the national sanctions of the Government of the Republic: entry bans over the situation in Belarus and for human rights, and an asset freeze and entry ban over Russia's actions in Ukraine, with Cyrillic and other spellings and the designating directive; fetched on the project's own runner | HTML | ~440 |
| SI KPK Business Restrictions | Slovenia — Commission for the Prevention of Corruption, companies, sole traders and farm holdings that public bodies may not do business with because an official has a stake in them (Art. 35 ZIntPK), with registration numbers and restricting bodies; restrictions in force only | JSON | ~4,650 |
| CH FINMA Final Rulings | Switzerland — FINMA final rulings published under Art. 34 FINMASA, naming those involved (mostly cease and desist orders against unauthorised activity), with the ruling date; fetched on the project's own runner | JSON | ~19 |
| EU EDES | European Commission — Early Detection and Exclusion System, the published cases of economic operators excluded from EU funds or fined, with address, period and grounds; fetched on the project's own runner | JSON | ~5 |
| European Committee of the Regions Members | European Committee of the Regions — members and alternates from the paged list of members, with member state, regional or local mandate and political group (politically exposed persons; not on the public site); fetched on the project's own runner | HTML | ~620 |
| DE BfV Banned Organisations | Germany — Federal Office for the Protection of the Constitution table of organisations banned by the Federal Ministry of the Interior in the field of foreign-related extremism, with other names, ban date and grounds; fetched on the project's own runner | HTML | ~12 |
| Monaco National Council Members | Conseil National — members of the current legislature from the page of elected members, with office and political group (politically exposed persons; not on the public site); fetched on the project's own runner | HTML | ~24 |
| MD Procurement Ban List | Moldova — Public Procurement Agency list of economic operators barred from public procurement, with address, administrators, decision, ground and end date; fetched on the project's own runner | HTML | ~21 |
| Norway NBIM Excluded Companies | Norges Bank Investment Management — companies excluded from or under observation in the Government Pension Fund Global, with criterion, decision and date | HTML | ~200 |
| Albania Kuvendi Members | Kuvendi i Shqipërisë — current deputies from the Kuvendi's members API, with date and place of birth and party (politically exposed persons; not on the public site) | JSON | ~140 |
| Montenegro Parliament Members | Skupština Crne Gore — members of the current convocation (and those whose term ended) from the Parliament's API, with electoral list, party and date of birth (politically exposed persons; not on the public site) | JSON | ~122 |
| Poland Senate Members | Senate of the Republic of Poland — senators of the current term from the list of senators (politically exposed persons; not on the public site) | HTML | ~103 |
| Netherlands Senate Members | Eerste Kamer der Staten-Generaal — senators with date of birth and group (politically exposed persons; not on the public site) | HTML | ~75 |
| German Bundesrat Members | Bundesrat — members and deputy members with state, government offices and party (politically exposed persons; not on the public site) | HTML | ~181 |
| Liechtenstein Landtag Members | Landtag des Fürstentum Liechtensteins — members and deputies with district and party (politically exposed persons; not on the public site) | HTML | ~34 |
| San Marino Great and General Council Members | Consiglio Grande e Generale — councillors and the Captains Regent with group (politically exposed persons; not on the public site) | HTML | ~60 |
| Andorra General Council Members | Consell General d'Andorra — the 28 councillors with office (politically exposed persons; not on the public site) | HTML | ~28 |
| Belarus Council of the Republic Members | Council of the Republic of the National Assembly of Belarus — senators with committee posts and region (politically exposed persons; not on the public site) | HTML | ~57 |
| Russia Federation Council Members | Federation Council of the Russian Federation — senators with the region they represent (politically exposed persons; not on the public site) | HTML | ~177 |
| Azerbaijan Milli Majlis Deputies | Milli Məclis of Azerbaijan — deputies from the parliament's list, with electoral district (politically exposed persons; not on the public site) | HTML | ~124 |
| Guernsey Disqualified Directors | Guernsey Registry — company directors disqualified by the Court, with date, period and end of the disqualification | HTML | ~6 |
| NCA Most Wanted | National Crime Agency — people on its most wanted list, with what they are wanted for and photo | HTML | ~19 |
| Luxembourg CSSF Administrative Sanctions | Commission de Surveillance du Secteur Financier — administrative sanctions and measures against named companies, one record per company with each publication (publications against unnamed persons left out) | HTML | ~100 |
| UK Russia Financial and Investment Restrictions | FCDO and OFSI — organisations named in relation to the financial and investment restrictions of the Russia sanctions regime, with UK Sanctions List id | HTML | ~11 |
| Liechtenstein Entsendegesetz Violations | Amt für Volkswirtschaft — businesses and responsible persons with final violations of the Posting of Workers Act (Art. 9 Entsendegesetz), with address and provision | PDF | ~36 |
| Flemish Parliament Members | Vlaams Parlement — current members by electoral district from the open data service, with group and district (politically exposed persons; not on the public site) | XML | ~124 |
| Azerbaijan Domestic Sanctions List | State Security Service of Azerbaijan — people on the domestic targeted financial sanctions list, with Azerbaijani name and date of birth (XML in the UN layout, linked from the Domestic list page) | XML | ~36 |
| Czech National Sanctions List | Ministry of Foreign Affairs of the Czech Republic — entries in force on the national sanctions list under Act No. 1/2023 Coll., from the open-data CSV; Latin, Cyrillic, Georgian and Arabic spellings become aliases | CSV | ~14 |
| Denmark PEP List | Finanstilsynet — the PEP list under the anti-money laundering act, current and former PEPs with position and date of birth, plus the Faroese and Greenlandic lists (politically exposed persons; not on the public site) | XLSX | ~1,170 |
| Lithuania State-Owned Enterprise Managers | Valdymo koordinavimo centras — chief executives and board, supervisory council and executive board members of state-owned enterprises, with company, shareholder and term (politically exposed persons; not on the public site) | XLSX | ~200 |
| Luxembourg Mayors and Aldermen | Ministère des Affaires intérieures — mayors and aldermen of the 100 communes since the 2023 elections, with mandate dates, from data.public.lu (politically exposed persons; not on the public site) | CSV | ~380 |
| Russia State Duma Deputies | State Duma of the Federal Assembly of the Russian Federation — deputies of the current convocation with faction, region and committee posts, names in Cyrillic (politically exposed persons; not on the public site) | JSON | ~450 |
| Lithuania Illegal Gambling Operators | Lošimų priežiūros tarnyba — illegal gambling operators and their court-ordered blocked domains | HTML | ~620 |

### Asia-Pacific

| Provider | Source | Format | Entities |
|----------|--------|--------|----------|
| AU DFAT | Australia — Dept of Foreign Affairs and Trade | XLSX | ~900 |
| AU Listed Terrorist Organisations | Australia — Department of Home Affairs, organisations listed under the Criminal Code Act 1995, with listing dates; acronyms and former names become aliases | HTML | ~30 |
| AU Sanctioned Sponsors | Australia — Australian Border Force register of sponsors sanctioned for breaching skilled visa sponsorship obligations | JSON | ~1,840 |
| NZ Russia | New Zealand — Russia Sanctions Register | JSON | ~1,900 |
| NZ Designated Terrorist Entities | New Zealand — Police, entities designated under the Terrorism Suppression Act 2002 (UNSCR 1373), with designation dates and aliases; revoked and expired designations are left out | HTML | ~20 |
| JP MoF | Japan — Ministry of Finance | CSV | ~4,200 |
| JP METI End User List | Japan — Ministry of Economy, Trade and Industry End User List (catch-all export controls), read from the table in the published PDF: country, other names and type of concern (biological, chemical, missile, nuclear, conventional weapons) | PDF | ~835 |
| TW SHTC | Taiwan — International Trade Administration entity list for strategic high-tech commodities (export control), with aliases, names in Chinese and Cyrillic script, addresses and ID numbers | CSV | ~11,600 |
| Japan House of Representatives Members | House of Representatives — members from the English member list, with party and district (politically exposed persons; not on the public site) | HTML | ~465 |
| Japan House of Councillors Members | House of Councillors — members from the English member list, with parliamentary group (politically exposed persons; not on the public site) | HTML | ~246 |
| Taiwan Legislative Yuan Members | Legislative Yuan — members of the current term from the open data platform, English and Chinese names (politically exposed persons; not on the public site) | JSON | ~123 |
| India Lok Sabha Members | Lok Sabha Secretariat — sitting members and members of the previous Lok Sabha, with date of birth, gender, party and constituency (politically exposed persons; not on the public site) | JSON | ~850 |
| IN MHA | India — Ministry of Home Affairs individual terrorists under UAPA | HTML | ~60 |
| IN MHA Organisations | India — Ministry of Home Affairs banned organisations under UAPA: terrorist organisations of the First Schedule and unlawful associations under Section 3, read from the ministry's PDFs | PDF | ~75 |
| IN NSE Debarred | India — National Stock Exchange list of entities debarred from the securities market by SEBI and other authorities (in force only) | XLS | ~5,000 |
| ID DTTOT | Indonesia — PPATK list of suspected terrorists and terrorist organisations (DTTOT): domestic designations and republished UN listings | XLSX | ~530 |
| TH AMLO | Thailand — Anti-Money Laundering Office list of persons designated under section 7 of the Counter-Terrorism and Proliferation Financing Act | HTML | ~390 |
| MY BNM Financial Consumer Alert List | Malaysia — Bank Negara Malaysia alert list of companies, schemes, websites and accounts that may falsely claim to be authorised by the bank, with the websites and accounts each uses; collecting agents become linked records | JSON | ~630 |
| MY SC Investor Alert List | Malaysia — Securities Commission list of unauthorised entities, individuals, websites and products investors are warned not to deal with, including potential clones of licensed firms, with the websites, accounts and bank accounts each uses and what each did; fetched on the project's own runner | HTML (embedded JSON) | ~2,000 |
| MY SC AOB Sanctions | Malaysia — Securities Commission Audit Oversight Board sanctions on audit firms and individual auditors (reprimands, monetary penalties, prohibitions from auditing public interest entities), with the nature of the misconduct, the action taken and its date; fetched on the project's own runner | HTML | ~64 |
| Kazakhstan Kurultai Members | Kurultai of the Republic of Kazakhstan — deputies from the JSON endpoint behind the deputies page, in Latin and Cyrillic script, with position, committee, party and region (politically exposed persons; not on the public site); fetched on the project's own runner | JSON | ~145 |
| Hong Kong Legislative Council Members | Legislative Council of Hong Kong — members from the Council's member list API, with constituency, honours and Chinese names (politically exposed persons; not on the public site); fetched on the project's own runner | JSON | ~89 |
| Australia New South Wales Parliament Members | Parliament of New South Wales — sitting members of both houses from the search behind the list of current members, with electorate, party and ministries (politically exposed persons; not on the public site); fetched on the project's own runner | JSON | ~135 |
| Australia South Australian Parliament Members | Parliament of South Australia — members of the House of Assembly and the Legislative Council from the service behind the members' contact lists, with district, party and positions (politically exposed persons; not on the public site); fetched on the project's own runner | JSON | ~69 |
| Australia ACT Legislative Assembly Members | Legislative Assembly for the Australian Capital Territory — members from the table of current members, with electorate, party and office (politically exposed persons; not on the public site); fetched on the project's own runner | HTML | ~25 |
| Australia Northern Territory Legislative Assembly Members | Legislative Assembly of the Northern Territory — members linked from the members page, names only (politically exposed persons; not on the public site); fetched on the project's own runner | HTML | ~25 |
| Australia Tasmanian Parliament Members | Parliament of Tasmania — members of the House of Assembly and the Legislative Council linked from the current members page, names only (politically exposed persons; not on the public site); fetched on the project's own runner | HTML | ~50 |
| Australia Western Australian Parliament Members | Parliament of Western Australia — members of both houses from the list of current members, with electorate or region, party and offices (politically exposed persons; not on the public site); fetched on the project's own runner | HTML | ~96 |
| Singapore Parliament Members | Parliament of Singapore — MPs from the list of current MPs, with constituency or kind of seat (politically exposed persons; not on the public site); fetched on the project's own runner | HTML | ~107 |
| SG TSFA First Schedule Terrorists | Singapore — individuals named in the First Schedule to the Terrorism (Suppression of Financing) Act 2002 on Singapore Statutes Online, with citizenship, passport and date of birth; the UN lists the Schedule brings in are loaded from the UN; fetched on the project's own runner | HTML | ~33 |
| Malaysia Parliament Members | Parliament of Malaysia — members of the Dewan Rakyat and senators of the Dewan Negara, with seat and coalition (politically exposed persons; not on the public site); fetched on the project's own runner | HTML | ~273 |
| Nepal House of Representatives Members | House of Representatives of Nepal — sitting members with English and Nepali names, district, party and kind of election (politically exposed persons; not on the public site); fetched on the project's own runner | JSON | ~275 |
| Pakistan National Assembly Members | National Assembly of Pakistan — members on general seats with constituency and province, and on the seats reserved for women and non-Muslims, with party (politically exposed persons; not on the public site); fetched on the project's own runner | HTML | ~333 |
| Bangladesh Parliament Members | Parliament of Bangladesh (Jatiya Sangsad) — members with seat number, constituency or seat reserved for women, and party (politically exposed persons; not on the public site); fetched on the project's own runner | HTML | ~348 |
| Tonga Legislative Assembly Members | Legislative Assembly of Tonga — people's and nobles' representatives and cabinet ministers, names and roles (politically exposed persons; not on the public site); fetched on the project's own runner | HTML | ~29 |
| Marshall Islands Nitijela Members | Nitijela of the Republic of the Marshall Islands — members with office (President, Speaker, ministers, senators), constituency and some dates of birth (politically exposed persons; not on the public site); fetched on the project's own runner | HTML | ~33 |
| Philippines GPPB Blacklist | Government Procurement Policy Board — contractors blacklisted from public procurement, with PhilGEPS number, procuring entity, project, offences and blacklisting period | JSON | ~110 |
| Mongolia State Great Khural Members | State Great Khural — the sitting members from the parliament members API, with party and office (politically exposed persons; not on the public site) | JSON | ~126 |
| Kyrgyzstan Jogorku Kenesh Deputies | Jogorku Kenesh — the deputies from the paged deputies API, with deputy group, committee and office (politically exposed persons; not on the public site) | JSON | ~90 |
| Uzbekistan Senate Members | Senate of the Oliy Majlis — the senators from the Senate person API, with post and committee (politically exposed persons; not on the public site) | JSON | ~60 |
| Uzbekistan Legislative Chamber Members | Oliy Majlis Qonunchilik palatasi — sitting deputies from the Chamber's API, with post, faction, committee and district (politically exposed persons; not on the public site) | JSON | ~146 |
| Bhutan National Council Members | Parliament of Bhutan — National Council members of the latest two parliaments from the paged members API, with dzongkhag, designation and terms (politically exposed persons; not on the public site) | JSON | ~45 |
| Parliament of Victoria Members | Parliament of Victoria — current members of the Legislative Assembly and Legislative Council from the member search API, with electorate, party and ministries (politically exposed persons; not on the public site) | JSON | ~128 |
| Pakistan Senate Members | Senate of Pakistan — sitting senators from the current members page, with tenure, party, province and office (politically exposed persons; not on the public site) | HTML | ~95 |
| Kiribati Maneaba ni Maungatabu Members | Maneaba ni Maungatabu — current members from the parliament's site, with constituency and party (politically exposed persons; not on the public site) | HTML | ~45 |
| Turkmenistan Mejlis Deputies | Mejlis of Turkmenistan — deputies of the current convocation, with region and electoral district (politically exposed persons; not on the public site) | HTML | ~124 |
| Tajikistan Majlisi Milli Members | Majlisi milli of the Majlisi Olii — members of the upper chamber, seventh convocation, with the chair and deputy chairs (politically exposed persons; not on the public site) | HTML | ~31 |
| Sri Lanka Parliament Members | Parliament of Sri Lanka — members from the directory, with office, party and district (politically exposed persons; not on the public site) | HTML | ~225 |
| Timor-Leste National Parliament Members | Parlamento Nacional de Timor-Leste — the 65 members of the VI legislature with party (politically exposed persons; not on the public site) | HTML | ~65 |
| Solomon Islands National Parliament Members | National Parliament of Solomon Islands — members of the 2024-2028 Parliament with constituency (politically exposed persons; not on the public site) | HTML | ~49 |
| Macao Legislative Assembly Members | Assembleia Legislativa de Macau — the 33 deputies of the 8th Legislative Assembly, with how they took their seat and their Chinese names (politically exposed persons; not on the public site) | HTML | ~33 |
| Vanuatu Parliament Members | Parliament of the Republic of Vanuatu — current and former members of all 14 legislatures since 1980, with the legislatures each sat in (politically exposed persons; not on the public site) | HTML | ~322 |
| ICAC Wanted Persons | Independent Commission Against Corruption, Hong Kong — people on its main wanted list, with photo and case page | HTML | ~60 |
| Hong Kong Principal Officials | GovHK — Principal Officials of the Hong Kong SAR, with office (politically exposed persons; not on the public site) | HTML | ~24 |
| Hong Kong Targeted Financial Sanctions | Commerce and Economic Development Bureau, Hong Kong — people and entities under targeted financial sanctions under the United Nations Sanctions Ordinance (Cap. 537), 11 regime files (Afghanistan to Yemen) in the UN layout | XML | ~780 |
| Indonesia Regional Representative Council Members | Dewan Perwakilan Daerah Republik Indonesia — current and former senators since 2004 with date and place of birth and terms served by province (politically exposed persons; not on the public site) | JSON | ~500 |
| Micronesia Congress Members | Congress of the Federated States of Micronesia — senators of the current Congress with office or state and photo (politically exposed persons; not on the public site) | JSON | ~14 |
| China National People's Congress Deputies | National People's Congress — deputies to the 14th NPC from the 35 delegation pages (politically exposed persons; not on the public site) | HTML | ~2,800 |

### Middle East & Africa

| Provider | Source | Format | Entities |
|----------|--------|--------|----------|
| IL WMD/Terror | Israel — NBCTF (Counter Terror Financing) | XLSX | ~900 |
| IL NBCTF Crypto Seizures | Israel — NBCTF administrative seizure orders against cryptocurrency wallets and exchange accounts; each wallet is linked to the designated people and organisations the order names as holder, and a wallet whose order names nobody stays unlinked | JSON | ~1,740 wallets, ~860 holders |
| TR MASAK | Turkey — Financial Crimes Investigation Board | XLSX | ~1,800 |
| TR SPK Trading Bans | Turkey — Capital Markets Board trading bans after market-abuse investigations (in force only) | JSON | ~600 |
| QA NCTC | Qatar — National Counter Terrorism Committee | XML | ~800 |
| ZA FIC | South Africa — Financial Intelligence Centre | XML | ~800 |
| KE FRC | Kenya — Financial Reporting Centre domestic sanctions list (Prevention of Terrorism Act), with national ID and passport numbers | XLSX | ~13 |
| NG NIGSAC | Nigeria — Nigeria Sanctions Committee list of individuals and entities designated under the Terrorism (Prevention and Prohibition) Act 2022 | HTML | ~70 |
| TN CNLCT | Tunisia — National Counter-Terrorism Commission national list of persons linked to terrorist crimes (Arabic) | XLSX | ~165 |
| EG Terrorist Entities and Terrorists | Egypt — Money Laundering and Terrorist Financing Combating Unit domestic lists under Law 8 of 2015: terrorists (Arabic name and English spellings, one record per person across listing decisions), terrorist entities and legal persons | XLSX | ~3,750 |
| SA PCCT | Saudi Arabia — Presidency of State Security local terrorism list of individuals, entities and vessels, with documents, IMO numbers and the organisation each is linked to | XLSX | ~330 |
| IQ AML | Iraq — Anti-Money Laundering and Counter-Terrorism Financing Office list of persons whose funds are frozen, names in Arabic, with the freezing decision | JSON (API) | ~6,000 |
| Kenya Senate Members | Parliament of Kenya — senators from the paged senator list, with county, party and elected/nominated status (politically exposed persons; not on the public site) | HTML | ~67 |
| Kenya National Assembly Members | Parliament of Kenya — sitting members of the National Assembly from the paged member list, with constituency, county and party (politically exposed persons; not on the public site) | HTML | ~350 |
| Türkiye Grand National Assembly Members | Türkiye Büyük Millet Meclisi — deputies of the current term from the Assembly's list of all deputies, with party and electoral district (politically exposed persons; not on the public site); fetched on the project's own runner | HTML | ~590 |
| Tunisia Assembly of the Representatives of the People Members | مجلس نواب الشعب — seated deputies from the hemicycle on the Assembly's website, names in Arabic (politically exposed persons; not on the public site); fetched on the project's own runner | JSON-RPC (HTML fragment) | ~150 |
| Bahrain Council of Representatives Members | Council of Representatives of the Kingdom of Bahrain — the Speaker and the members on the Council's English page of members of parliament, with governorate and district (politically exposed persons; not on the public site); fetched on the project's own runner | HTML | ~37 |
| Tanzania National Assembly Members | Bunge la Tanzania — members from the Polis portal's members table, with constituency, party and kind of seat (politically exposed persons; not on the public site); fetched on the project's own runner | HTML | ~400 |
| Zimbabwe Parliament Members | Parliament of Zimbabwe — sitting members of the National Assembly and the Senate from the e-portal's member API, with kind of seat, constituency, party, date and place of birth where given (politically exposed persons; not on the public site); fetched on the project's own runner | JSON (API) | ~340 |
| Zambia National Assembly Members | National Assembly of Zambia — members from the Assembly's paged list of members of parliament, by name (politically exposed persons; not on the public site); fetched on the project's own runner | HTML | ~250 |
| PS National Terrorist Designations | Palestine — Committee for the Implementation of UN Security Council Resolutions national list under resolution 1373: individuals and entities, names in Arabic with Hebrew and English spellings, identity documents, dates of birth and linked groups; fetched on the project's own runner | XLS | ~58 |
| Saudi Arabia Shura Council Members | Shura Council — the Speaker, Vice Speaker, Assistant Speaker and members from the Council's English page of leadership and members, with titles (politically exposed persons; not on the public site); fetched on the project's own runner | HTML | ~152 |
| United Arab Emirates Cabinet Members | Ministry of Cabinet Affairs — Cabinet members from the paged English page of Cabinet members, with offices (politically exposed persons; not on the public site); fetched on the project's own runner | HTML | ~28 |
| Algeria Council of the Nation Members | مجلس الأمة — current members from the Council's paged Arabic list, with group or presidential third and current offices (politically exposed persons; not on the public site); fetched on the project's own runner | HTML | ~152 |
| Madagascar National Assembly Members | Assemblée Nationale de Madagascar — deputies from the open data API (Licence Ouverte 2.0), with gender, district, party and group (politically exposed persons; not on the public site) | JSON | ~177 |
| DR Congo National Assembly Members | Assemblée Nationale — deputies and substitutes from the website's WordPress API, with legislature, constituency and province (politically exposed persons; not on the public site) | JSON | ~560 |
| Morocco House of Representatives Members | data.gov.ma — deputies of the Chambre des Représentants from the open data workbook, with constituency, party, gender and group (politically exposed persons; not on the public site) | XLSX | ~394 |
| Benin National Assembly Deputies | Assemblée Nationale du Bénin — deputies from the list of deputies page, names only (politically exposed persons; not on the public site) | HTML | ~109 |
| Tunisia National Council of Regions and Districts Members | المجلس الوطني للجهات والأقاليم — members from the Council's list of members, with governorate and district, in Arabic (politically exposed persons; not on the public site) | HTML | ~77 |
| Rwanda Parliament Members | Parliament of Rwanda — senators and deputies from the member page, with chamber and position (politically exposed persons; not on the public site) | HTML | ~106 |
| Ghana Parliament Members | Parliament of Ghana — members from the member list, with constituency and party (politically exposed persons; not on the public site) | HTML | ~270 |
| Côte d'Ivoire Senate Members | Sénat de Côte d'Ivoire — the President and senators of the second legislature (politically exposed persons; not on the public site) | HTML | ~97 |
| Chad Senate Members | Sénat de la République du Tchad — the 69 senators with sex, date and place of birth (politically exposed persons; not on the public site) | HTML | ~69 |
| Qatar Shura Council Members | Shura Council — the Speaker, Deputy Speaker and members of the current session (politically exposed persons; not on the public site) | HTML | ~49 |
| Cameroon National Assembly Members | National Assembly of Cameroon — members of the 10th legislature with party, region and committee (politically exposed persons; not on the public site) | HTML | ~178 |
| Yemen House of Representatives Members | House of Representatives of Yemen — members from the member posts on the House's website, with bloc, constituency, governorate and committee (politically exposed persons; not on the public site) | JSON | ~290 |
| Somalia Senate Members | Upper House of the Federal Parliament of Somalia — the 54 senators from the Senate's page, with member state and leadership office (politically exposed persons; not on the public site) | HTML | ~54 |
| Burkina Faso Legislative Assembly Members | Assemblée législative du peuple du Burkina Faso — the deputies from the Assembly's list of deputies (politically exposed persons; not on the public site) | HTML | ~71 |
| Gabon Senate Members | Sénat de la République Gabonaise — senators of the sixth legislature and of the transition Senate, with office, date of birth, province, party and group (politically exposed persons; not on the public site) | JSON | ~130 |
| Gabon National Assembly Deputies | Assemblée Nationale du Gabon — deputies of the 14th legislature from the website's API, with photo (politically exposed persons; not on the public site) | JSON | ~135 |
| Cameroon Senate Members | Sénat du Cameroun — senators from the Senate's page of senators, with office and committees (politically exposed persons; not on the public site) | HTML | ~100 |
| Kenya High Court Judges | The Judiciary — judges of the High Court, the Principal Judge included (politically exposed persons; not on the public site) | HTML | ~114 |
| Senegal National Assembly Deputies | Vie publique Sénégal — active deputies of the National Assembly with electoral list, constituency, party and parliamentary group, gender, date and place of birth (politically exposed persons; not on the public site) | JSON | ~166 |
| Côte d'Ivoire National Assembly Deputies | Assemblée nationale de Côte d'Ivoire — deputies with constituency, group or party, date and place of birth, from the Assembly's PDF list (politically exposed persons; not on the public site) | PDF | ~255 |
| Kenya Court of Appeal Judges | The Judiciary — judges of the Court of Appeal (politically exposed persons; not on the public site) | HTML | ~41 |
| Kenya Environment and Land Court Judges | The Judiciary — judges of the Environment and Land Court, the Presiding Judge included (politically exposed persons; not on the public site) | HTML | ~62 |
| Kenya Employment and Labour Relations Court Judges | The Judiciary — judges of the Employment and Labour Relations Court, the Principal Judge included (politically exposed persons; not on the public site) | HTML | ~17 |

### Latin America

| Provider | Source | Format | Entities |
|----------|--------|--------|----------|
| BR Slave Labour Register | Brazil — Ministry of Labour and Employment register of employers found keeping workers in conditions analogous to slavery, with CPF or CNPJ, establishment, workers rescued and inclusion date | CSV | ~500 |
| BR CEIS | Brazil — Comptroller General of the Union (CGU) register of companies and people barred from public contracts, with CPF or CNPJ, sanctioning body, legal basis and dates; sanctions in force only | CSV | ~20,000 |
| BR CNEP | Brazil — Comptroller General of the Union (CGU) register of companies punished under the Clean Company Act, with CNPJ, sanctioning body, fine, legal basis and dates; sanctions in force only | CSV | ~1,500 |
| BR TCU Inidoneos | Brazil — Federal Court of Accounts (TCU) firms and people declared unfit to bid in federal tenders, with CPF or CNPJ, town, case, ruling and end date | CSV | ~120 |
| BR TCU Inabilitados | Brazil — Federal Court of Accounts (TCU) people barred from positions of trust in the federal administration, with CPF, town, case, ruling and end date | CSV | ~600 |
| BR Central Bank Disqualified Persons | Brazil — Central Bank (BCB) register of people barred from serving as directors or board members of financial institutions (Quadro Geral de Inabilitados), with case numbers, term and dates; bars in force only | JSON | ~310 |
| BR Central Bank Prohibited Auditors | Brazil — Central Bank (BCB) register of people and firms prohibited from auditing the institutions it authorises (Quadro Geral de Proibidos), with case numbers, term and dates; prohibitions in force only | JSON | ~2 |
| AR RePET | Argentina — Ministry of Justice terrorism registry (RePET) | JSON | ~700 |
| Brazil Chamber of Deputies Members | Câmara dos Deputados — federal deputies in office from the open data API, with CPF and date of birth (politically exposed persons; not on the public site) | JSON | ~510 |
| Chile Chamber of Deputies Members | Cámara de Diputadas y Diputados — deputies of the current period from the open data web service, with date of birth (politically exposed persons; not on the public site) | XML | ~155 |
| Brazil Federal Senate Members | Senado Federal — senators in office from the open data API, with date and place of birth (politically exposed persons; not on the public site) | JSON | ~81 |
| Argentina National Senate Members | Senado de la Nación — senators in office from the open data export, with province, bloc and term (politically exposed persons; not on the public site) | JSON | ~72 |
| Bolivia Chamber of Deputies Members | Cámara de Diputados — the 130 deputies and their alternates from the deputies page, with party and constituency (politically exposed persons; not on the public site) | HTML | ~260 |
| Colombia Senate Members | Senado de la República — sitting senators from the senator directory page, with party (politically exposed persons; not on the public site) | HTML | ~108 |
| Colombia Chamber of Representatives Members | Cámara de Representantes — representatives of the current legislature from the representatives page, with party, constituency and committees (politically exposed persons; not on the public site); fetched on the project's own runner | HTML | ~182 |
| South Africa Parliament Members | People's Assembly (Parliamentary Monitoring Group) — sitting members of the National Assembly and NCOP delegates from the Popolo export, with party, province and date of birth (politically exposed persons; not on the public site) | JSON | ~440 |
| Argentina Chamber of Deputies Members | Honorable Cámara de Diputados — sitting deputies from the current roll page, with district, bloc, term and date of birth (politically exposed persons; not on the public site) | HTML | ~257 |
| New Zealand Parliament Members | Parliamentary Service — sitting MPs from the member terms file on data.govt.nz, with electorate or list seat and party (politically exposed persons; not on the public site) | CSV | ~122 |
| Australia Parliament Members | Parliament of Australia — sitting members of the House of Representatives and senators from the Parliamentary Handbook API, with electorate or state, party and date of birth (politically exposed persons; not on the public site) | JSON | ~226 |
| Philippines Senate Members | Senate of the Philippines — sitting senators from the Senate website's senator directory, with Senate office (politically exposed persons; not on the public site) | JSON | ~24 |
| BR PEP | Comptroller General of Brazil — monthly list of politically exposed persons from the Portal da Transparência, including those within five years of leaving office (politically exposed persons; not on the public site) | CSV (ZIP) | ~106,000 |
| Bolivia Chamber of Senators Members | Cámara de Senadores — sitting titular senators from the JSON endpoint behind the Senate's website, with date and place of birth and party (politically exposed persons; not on the public site); fetched on the project's own runner | JSON | ~36 |
| Panama National Assembly Members | Asamblea Nacional — deputies from the JSON endpoint behind the list of deputies, with party, province, circuit and alternates (politically exposed persons; not on the public site); fetched on the project's own runner | JSON | ~71 |
| Uruguay General Assembly Members | Parlamento del Uruguay — senators and representatives in office, titular or alternate, from the page of legislators of the current legislature, with chamber, department and party (politically exposed persons; not on the public site); fetched on the project's own runner | HTML | ~130 |
| Paraguay Congress Members | Congreso Nacional del Paraguay — deputies and senators of every period since 1968, one record per mandate, from the open data API (politically exposed persons; not on the public site) | JSON | ~1,000 |
| Honduras National Congress Deputies | Congreso Nacional de Honduras — the 128 deputies and their alternates from the deputies API, with party, department and board office (politically exposed persons; not on the public site) | JSON | ~256 |
| Peru Congress Members | Congreso de la República del Perú — members of the 2021-2026 period from the members page, with parliamentary group (politically exposed persons; not on the public site) | HTML | ~140 |
| Nicaragua National Assembly Deputies | Asamblea Nacional — deputies in office from the legislative information system, names only (politically exposed persons; not on the public site) | HTML | ~90 |
| Suriname National Assembly Members | De Nationale Assemblée — the 51 members of the 2025-2030 term from the members page, with function, faction and party (politically exposed persons; not on the public site) | HTML | ~51 |
| Trinidad and Tobago Parliament Members | Parliament of the Republic of Trinidad and Tobago — representatives and senators of the current Parliament, including temporary senators, with party and constituency (politically exposed persons; not on the public site) | HTML | ~96 |
| Cayman Islands Grand Court Judges | Cayman Islands Law Courts — sitting and former judges of the Grand Court (politically exposed persons; not on the public site) | HTML | ~16 |
| Cayman Islands Court of Appeal Judges | Cayman Islands Law Courts — sitting and former judges of the Court of Appeal (politically exposed persons; not on the public site) | HTML | ~11 |
| Cayman Islands Magistrates | Cayman Islands Law Courts — sitting and former magistrates of the Summary Court (politically exposed persons; not on the public site) | HTML | ~4 |

### Not Yet Available

| Provider | Source | Status |
|----------|--------|--------|
| UA NSDC | Ukraine — National Security and Defence Council | ⏸ Requires API key (email sanctions@rnbo.gov.ua) |
| KZ AFM | Kazakhstan — Agency for Financial Monitoring | ⏸ afm.gov.kz does not answer requests from outside Kazakhstan, and the former afmrk.gov.kz host is gone |
| HK | Hong Kong — Commerce and Economic Development Bureau | — No list of its own: the gazette republishes the UN lists, which Sieve already carries |
| SG MAS | Singapore — Monetary Authority of Singapore | — No machine-readable list of its own: MAS republishes the UN lists, which Sieve already carries |

</details>

## How it works

How data moves through Sieve:

```mermaid
flowchart LR
    SRC["311 publishers<br/>XML · JSON · CSV · XLSX · ODS · HTML · PDF · SPARQL"] -->|"providers fetch in parallel<br/>(virtual threads)"| ING["sieve-ingest<br/>parse · stable ids · relations<br/>country and name normalisation"]
    ING -->|"replace a list on refresh<br/>stamp first/last seen"| IDX[("Entity index<br/>in memory")]
    ING -->|Spring Boot server| PG[("PostgreSQL<br/>system of record<br/>removed-entity history")]
    PG -->|load at startup| IDX
    IDX --> MATCH["sieve-match<br/>name key: transliteration · legal forms<br/>trigram candidates → exact · Jaro-Winkler<br/>Double Metaphone · token engines"]
    MATCH --> API["REST API<br/>Vert.x or Spring Boot"]
    MATCH --> CLI["sieve-cli<br/>screen · fetch · export · media"]
    IDX --> SNAP["sieve snapshot<br/>cross-list entity resolution<br/>stats · relations graph"]
    SNAP -->|nightly GitHub Actions| DASH["Public dashboard<br/>GitHub Pages"]
    GDELT["GDELT news files"] -.->|adverse media, kept apart from lists| API
```

<details>
<summary><b>Modules and their dependencies</b></summary>

Module dependencies:

```mermaid
graph LR
    CLI[sieve-cli] --> MATCH[sieve-match]
    VERTX[sieve-server] --> MATCH
    SPRING[sieve-spring-server] --> MATCH
    MATCH --> CORE[sieve-core]
    MATCH --> INGEST[sieve-ingest]
    VERTX --> INGEST
    SPRING --> INGEST
    CLI --> INGEST
    INGEST --> CORE
```

```
sieve/
├── sieve-core/              # Zero-dependency domain module
├── sieve-address/           # Address normalization (libpostal)
├── sieve-ingest/            # List fetchers and parsers
├── sieve-match/             # Matching engines, evidence scoring, onboarding rules
├── sieve-risk/              # Behavioural risk scoring of transactions
├── sieve-store/             # PostgreSQL schema and stores (audit trail) shared by both servers
├── sieve-server/            # High-performance Vert.x REST API
├── sieve-spring-server/     # Spring Boot REST API (PostgreSQL, audit trail, Swagger, scheduling)
├── sieve-cli/               # Command-line interface
├── sieve-mcp/               # MCP server for AI assistants (Claude, VS Code, Visual Studio)
├── sieve-events/            # Live regulator and news events during the day (Server-Sent Events)
├── sieve-beam/              # Apache Beam pipeline for transaction risk scoring
├── sieve-benchmark/         # Performance benchmarks
├── dashboard/               # The public site (React), its nightly data scripts and the demo recorder
├── extension/               # Browser extension: screen a selected name
├── sheets/                  # Google Sheets function =SIEVE()
└── pom.xml                  # Parent POM
```

</details>

### Matching

Every name, listed or queried, is reduced to one matching key: other scripts are romanised (Cyrillic by BGN/PCGN, Greek by UNGEGN, Chinese and Korean per syllable, others through ICU), accents are folded, punctuation is normalised and legal forms such as "LLC" or "OOO" are set aside for organisations. Names are stored and shown as the list wrote them.

- **Exact** — equal matching keys (score 1.0)
- **Fuzzy** — Jaro-Winkler similarity over aligned name parts, implemented from scratch
- **Phonetic** — Double Metaphone codes, so spellings that sound alike meet
- **Token** — each query word scored against its best-matching listed word in any order, so word order and extra middle names matter less
- **Composite** — runs all four over candidates from a trigram index and keeps each entity's best score; a hit on a single part of a name (a lone first name or surname) scores lower than a full-name hit

The published snapshot also resolves entities across lists: records of the same person or company on different lists are grouped when their names agree and their dates of birth or identifiers do not contradict it.

## Performance and accuracy

The [Benchmark workflow](.github/workflows/benchmark.yml) fetches every list live and measures Sieve on it. The latest published run, on the evening of 18 December 2026 on a 4-vCPU GitHub runner against 731,136 records and 936,472 names from 103 lists (13 more, the EU lists among them, failed to download that day):

| Measure | Result |
|---------|--------|
| Index build and memory | 10.2 s to build the name cache and trigram index; 2,974 MB of heap |
| Latency, one thread | p50 56 ms, p95 167 ms, p99 244 ms |
| Throughput, in process | about 35 screenings/s at 4 threads (3 million a day) |
| Throughput over HTTP (Vert.x server) | about 15 requests/s from 4 clients (p50 209 ms), 25 from 16; 10.6 GB resident with every list loaded |
| Same entity found on another list (2,000 pairs tied by a shared identifier) | 80.4% at threshold 0.80; 44.1% when the two lists spell the name differently (the EU lists, a large source of these pairs, were missing) |
| Spelling variants found (typos, transliteration, word order) | 98.2% at 0.80 |
| Unlisted names that raise an alert, name only | 99.4% at 0.80, 77.1% at 0.90, 27.8% at 0.95 |
| … screened as a person | 88.6% at 0.80, 61.6% at 0.90, 22.1% at 0.95 |
| … as a person, with date of birth and country | 77.0% at 0.80, 32.1% at 0.90, 5.3% at 0.95 |
| Listed people found with their own date of birth and nationality | 100.0% at 0.80 (99.9% by name only) |

Name-only screening of common names against this many records almost always finds a similar listed name at 0.80, and 11.5% of the unlisted test names are exact namesakes of a listed person. With two and a half times the records of the 30 November run, false alerts rose (name only at 0.90 from 71.4% to 77.1%; as a person with date of birth and country from 19.4% to 32.1%), most likely because the two largest new lists, US SAM.gov exclusions and Poland's wanted list, give no date of birth or nationality to clear a hit; listed people and spelling variants are still found as before. Method, every table, limits of the evaluation and earlier runs are in [docs/performance/benchmarks.rst](docs/performance/benchmarks.rst); [sieve-benchmark](sieve-benchmark/README.md) reproduces them.

## Interfaces

### CLI

```bash
# Fetch all enabled sanctions lists
java -jar sieve-cli/target/sieve-cli-0.1.0-SNAPSHOT.jar fetch

# Screen a name
java -jar sieve-cli/target/sieve-cli-0.1.0-SNAPSHOT.jar screen "John Doe"

# Screen a crypto wallet address (exact match, exit 1 when a list carries it)
java -jar sieve-cli/target/sieve-cli-0.1.0-SNAPSHOT.jar screen --wallet 0x098B716B8Aaf21512996dC57EB0615e2383E2f96

# Screen with options
java -jar sieve-cli/target/sieve-cli-0.1.0-SNAPSHOT.jar screen "John Doe" --threshold=0.85 --list=ofac-sdn
java -jar sieve-cli/target/sieve-cli-0.1.0-SNAPSHOT.jar screen "John Doe" --dob=1970-05-12 --country=GB --id=AB123456

# View index statistics
java -jar sieve-cli/target/sieve-cli-0.1.0-SNAPSHOT.jar stats
```
**Exit codes:** `0` = no match, `1` = match found, `2` = error (CI/CD friendly).

### REST API

<details>
<summary><b>Servers, flags and endpoints</b></summary>

Two server implementations are available with **identical API endpoints**:

| Server | Module | Use case |
|--------|--------|----------|
| **Vert.x** | `sieve-server` | Maximum throughput, minimal overhead, in-memory only |
| **Spring Boot** | `sieve-spring-server` | PostgreSQL persistence, Swagger, scheduled refresh, actuator |

```bash
# Option 1: Vert.x (high-performance)
java -jar sieve-server/target/sieve-server-0.1.0-SNAPSHOT.jar

# Option 2: Spring Boot (full-featured)
java -jar sieve-spring-server/target/sieve-spring-server-0.1.0-SNAPSHOT.jar
```

The Vert.x server accepts CLI flags and environment variables:

```bash
java -jar sieve-server/target/sieve-server-0.1.0-SNAPSHOT.jar \
  --port 9090 --threshold 0.85 --eu true --uk true
```

| Flag | Env var | Default |
|------|---------|---------|
| `--port` | `SIEVE_PORT` | `8080` |
| `--threshold` | `SIEVE_THRESHOLD` | `0.80` |
| `--max-results` | `SIEVE_MAX_RESULTS` | `50` |
| `--ofac` | `SIEVE_OFAC_ENABLED` | `true` |
| `--eu` | `SIEVE_EU_ENABLED` | `true` |
| `--un` | `SIEVE_UN_ENABLED` | `true` |
| `--uk` | `SIEVE_UK_ENABLED` | `true` |

Every other list is always fetched by the Vert.x server.

#### Endpoints

```bash
# Screen a name
curl -X POST http://localhost:8080/api/v1/screen \
  -H "Content-Type: application/json" \
  -d '{"name": "John Doe", "threshold": 0.80}'

# Screen a name with date of birth, country and an identifier: each is weighed into the score
curl -X POST http://localhost:8080/api/v1/screen \
  -H "Content-Type: application/json" \
  -d '{"name": "John Doe", "dateOfBirth": "1970", "country": "GB", "identifiers": ["AB123456"]}'

# Screen a crypto wallet address (both servers): the records carrying it and who the lists name as holder
curl -X POST http://localhost:8080/api/v1/screen/wallet \
  -H "Content-Type: application/json" \
  -d '{"address": "0x098B716B8Aaf21512996dC57EB0615e2383E2f96"}'

# Onboarding scan: a customer, its owners and directors, and its wallets in one call.
# Returns clear, review or match with the reasons, and appends the scan to data/onboarding-cases.jsonl
curl -X POST http://localhost:8080/api/v1/onboarding/screen \
  -H "Content-Type: application/json" \
  -d '{"customer": {"type": "company", "name": "Acme Trading LLC", "country": "CY"},
       "relatedParties": [{"role": "owner", "name": "John Doe", "dateOfBirth": "1970-05-12", "ownership": 60}],
       "wallets": ["0x098B716B8Aaf21512996dC57EB0615e2383E2f96"]}'
curl http://localhost:8080/api/v1/onboarding/cases/<caseId>

# With SIEVE_COMPANIES_HOUSE_API_KEY set, "ukCompanyNumber" adds the owners the UK register names
# for the company and that the request does not declare, and screens them too
curl -X POST http://localhost:8080/api/v1/onboarding/screen \
  -H "Content-Type: application/json" \
  -d '{"customer": {"type": "company", "name": "Acme Trading Ltd", "country": "GB"}, "ukCompanyNumber": "01234567"}'

# Screening audit trail (Spring server): every screening stored, hash-chained; export it or check the chain
curl "http://localhost:8080/api/v1/audit"
curl http://localhost:8080/api/v1/audit/verify

# List status
curl http://localhost:8080/api/v1/lists

# Refresh lists
curl -X POST http://localhost:8080/api/v1/lists/refresh

# Health check
curl http://localhost:8080/api/v1/health

# The EU list of prominent public functions: a summary, then one jurisdiction's functions of one category
curl http://localhost:8080/api/v1/pep/functions
curl "http://localhost:8080/api/v1/pep/functions/DE?category=a"
```

</details>

### AI assistants (MCP)

[`sieve-mcp`](sieve-mcp/README.md) is a [Model Context Protocol](https://modelcontextprotocol.io/) server, so Claude Code, Claude Desktop, GitHub Copilot in VS Code and Visual Studio, and other MCP clients can screen names, read records and their links, check which lists loaded and look up recent list changes and enforcement actions. It runs on your machine, reads the nightly data from sieveaml.org (or a local snapshot) and screens locally with the same engines as the REST API. All its tools are read-only, and every answer gives the date of the data.

```bash
mvn -pl sieve-mcp -am package -DskipTests
claude mcp add sieve -- java -jar "$(pwd)/sieve-mcp/target/sieve-mcp.jar"
```

Setup for each client is in [sieve-mcp/README.md](sieve-mcp/README.md).

### More ways in

- **Browser extension** ([`extension/`](extension/README.md)): select a name on any page and right-click *Screen with Sieve*, press Alt+Shift+S, or type `sieve` and a name in the address bar.
- **Google Sheets** ([`sheets/`](sheets/README.md)): `=SIEVE(A2:A500, B2:B500, C2:C500)` screens a column of names, with dates of birth and countries, one row each.
- **Feeds**: RSS of the night's listings, delistings, enforcement and notices, for all, per country and per program; the night's changes are also posted to Bluesky, Mastodon and Telegram once their accounts are set.
- **Live events** ([`sieve-events/`](sieve-events/README.md)): a small service that follows OFAC, FinCEN, OFSI, DOJ, BIS, EU Council and UN releases during the day and pushes them to the watch map; the lists themselves still update nightly.
- **Behavioural risk** ([docs](docs/behavioural-risk.rst)): `sieve risk`, `POST /api/v1/risk/assess` and an Apache Beam pipeline score a customer's transactions from 0 to 100 with every rule that fired.

### Adverse media (experimental)

<details>
<summary><b>News that names a party, kept apart from the lists</b></summary>

Sieve can look up recent news articles that name a person or organisation in a crime, corruption, sanctions or terrorism context, using the open [GDELT](https://www.gdeltproject.org/) news index. The articles are **candidates for an analyst to read, never a match**: they are kept apart from the curated lists, never stored as entities, never change a screening score or the `screen` exit code, and an empty result does not clear a name.

Two ways to ask GDELT:

- **`gkg` (default)**: reads GDELT's Global Knowledge Graph files, which GDELT publishes every 15 minutes with the people, organisations and themes it found in the online news it processed, in English and machine-translated from other languages. Sieve keeps the articles tagged with adverse themes (money laundering, corruption, bribery or fraud, sanctions, terrorism, arrests, organised crime, trafficking and the like) for a rolling window and compares the searched name with the names in them, on the same matching key as list screening. Each file is about 5 MB in English and 12 MB translated, so the server reads a few hours at startup and then each new file as it appears.
- **`doc-api`**: asks GDELT's full-text search API per name, which covers the last three months. GDELT allows one request every five seconds and often refuses requests from shared cloud addresses, so Sieve answers `UNAVAILABLE` rather than queueing callers.

```bash
# CLI: read the last 6 hours of news files and look up names (exit 0 whatever it finds, 2 if GDELT could not be read)
java -jar sieve-cli/target/sieve-cli-0.1.0-SNAPSHOT.jar media "John Doe" "Acme Holdings"
java -jar sieve-cli/target/sieve-cli-0.1.0-SNAPSHOT.jar media --index doc-api --days 30 "John Doe"

# Either server, off by default: sieve.adverse-media.enabled=true (Spring) or SIEVE_ADVERSE_MEDIA_ENABLED=true (Vert.x)
curl -X POST http://localhost:8080/api/v1/adverse-media \
  -H "Content-Type: application/json" \
  -d '{"name": "John Doe", "lookbackDays": 30, "maxArticles": 10}'
```

Each article carries its URL, headline, site, language, the date GDELT saw it, the adverse terms or themes that made it a candidate and, for `gkg`, the name in the article that was taken for the searched one. Names in GDELT are machine-extracted and an adverse article may be adverse for someone else it names, so every result needs reading.

</details>

### Configuration

- **Vert.x server**: CLI flags and environment variables (see the REST API section)
- **Spring Boot server**: [`sieve-spring-server/src/main/resources/application.yml`](sieve-spring-server/src/main/resources/application.yml)

### Docker

```bash
# Spring Boot server (requires PostgreSQL)
docker compose up sieve-spring

# Vert.x server (standalone, in-memory)
docker compose up sieve-server
```

## Project status

| Area | State |
|------|-------|
| Data coverage | 311 list sources, 310 fetched nightly (Ukraine's NSDC list waits on an API key); roadmap Phase 1 complete |
| Matching | Exact, Jaro-Winkler, Double Metaphone and token engines on one transliterating name key; date of birth, country, identifiers, address and gender weighed into the score; wallet addresses matched exactly; cross-list entity resolution in the published snapshot |
| Screening | Names, crypto wallets, customers with their owners and directors (onboarding), ISO 20022 and SWIFT MT103 payment messages, and a daily rescreen of a customer file |
| Storage | In memory (Vert.x server, CLI); PostgreSQL system of record with first-seen and last-seen per value and a hash-chained screening audit trail (Spring Boot server) |
| Interfaces | CLI, REST API (two servers), MCP server, browser extension, Google Sheets function, entity import and export in the FollowTheMoney format, nightly bulk downloads, RSS feeds and the public site |
| Measured | Throughput, latency, memory and a labelled matching evaluation on the real lists: see [Performance and accuracy](#performance-and-accuracy) |
| Next | Matching quality (roadmap Phase 2), then operations and compliance features: see [ROADMAP.md](ROADMAP.md) |

Tagged versions are published on the [Releases page](https://github.com/AbgarSim/sieve-aml/releases) with a ready-to-run MCP server jar, the CLI and checksums, and the REST server and MCP server as container images (`docker run -p 8080:8080 ghcr.io/abgarsim/sieve-server`, `docker run -i --rm ghcr.io/abgarsim/sieve-mcp`). The MCP server is listed in the official MCP Registry as `io.github.AbgarSim/sieve`. `main` is built and tested on every change and the site is rebuilt from it every night. Changes are listed in [CHANGELOG.md](CHANGELOG.md).

<details>
<summary><b>Tech stack</b></summary>

- **Java 21** — Records, sealed interfaces, pattern matching, virtual threads
- **Vert.x 4.5 + Netty** — High-performance server (event-loop, zero-copy I/O)
- **Spring Boot 3.3** — Full-featured server (PostgreSQL, Swagger, scheduling)
- **Picocli** — CLI framework (no Spring dependency)
- **StAX** — Streaming XML parsing for large sanctions lists
- **Jackson** — JSON parsing
- **Apache POI** — XLSX spreadsheet parsing
- **Playwright** — Headless browser for JS-rendered sites (TR MASAK, IL NBCTF)
- **React + D3** — The public site, its maps and graphs (built with Vite, served from GitHub Pages)
- **JUnit 5 + AssertJ** — Testing (parallel execution)

</details>

## Help and contributing

- **Questions and bugs:** [open an issue](https://github.com/AbgarSim/sieve-aml/issues/new/choose); there are forms for bugs, features, new data sources and configuration.
- **Using Sieve?** Tell us how with the [I use Sieve](https://github.com/AbgarSim/sieve-aml/issues/new?template=adopter.yml) form - it decides what gets built next. Leave out anything confidential.
- **Security reports:** follow [SECURITY.md](SECURITY.md), not a public issue.
- **Contributing:** [CONTRIBUTING.md](CONTRIBUTING.md) explains how to build and test, how to add a data source and what a pull request needs; commits are signed off under the Developer Certificate of Origin. Issues labelled [good first issue](https://github.com/AbgarSim/sieve-aml/labels/good%20first%20issue) are a place to start. Everyone taking part follows the [code of conduct](CODE_OF_CONDUCT.md).
- **Using an AI coding agent?** It should read [AGENTS.md](AGENTS.md) first (Claude Code loads it through `CLAUDE.md`, with task guides in `.claude/skills/`); CONTRIBUTING.md has [what makes an agent-assisted pull request easy to accept](CONTRIBUTING.md#working-with-an-ai-coding-agent).

## Citing Sieve

If you use Sieve in research or a report, cite it with the details in [CITATION.cff](CITATION.cff) (GitHub's *Cite this repository* button gives APA and BibTeX).

## License

[MIT](LICENSE). Each list stays under its publisher's terms; see the licence column of the [downloads index](https://sieveaml.org/#/downloads).
