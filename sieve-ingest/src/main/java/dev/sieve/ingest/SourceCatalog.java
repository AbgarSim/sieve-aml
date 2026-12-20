package dev.sieve.ingest;

import dev.sieve.core.model.ListSource;
import dev.sieve.ingest.SourceInfo.Format;
import dev.sieve.ingest.SourceInfo.Reuse;
import dev.sieve.ingest.SourceInfo.ReuseStatus;
import java.net.URI;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/** Catalog of {@link SourceInfo} for every {@link ListSource}. */
public final class SourceCatalog {

    private static final Map<ListSource, SourceInfo> CATALOG = build();

    private SourceCatalog() {}

    /**
     * Returns the facts for one list.
     *
     * @param source the list
     * @return its catalog entry
     */
    public static SourceInfo info(ListSource source) {
        Objects.requireNonNull(source, "source must not be null");
        return CATALOG.get(source);
    }

    /**
     * Returns every catalog entry in {@link ListSource} order.
     *
     * @return all entries
     */
    public static Collection<SourceInfo> all() {
        return CATALOG.values();
    }

    private static Map<ListSource, SourceInfo> build() {
        Map<ListSource, SourceInfo> map = new EnumMap<>(ListSource.class);
        put(
                map,
                ListSource.OFAC_SDN,
                "U.S. Treasury, Office of Foreign Assets Control",
                "US",
                Format.XML,
                "https://ofac.treasury.gov/specially-designated-nationals-and-blocked-persons-list-sdn-human-readable-lists");
        put(
                map,
                ListSource.OFAC_NONSDN,
                "U.S. Treasury, Office of Foreign Assets Control",
                "US",
                Format.XML,
                "https://ofac.treasury.gov/consolidated-sanctions-list-non-sdn-lists");
        put(
                map,
                ListSource.US_TRADE_CSL,
                "U.S. International Trade Administration",
                "US",
                Format.JSON,
                "https://www.trade.gov/consolidated-screening-list");
        put(
                map,
                ListSource.US_BIS_ENTITY,
                "U.S. Department of Commerce, Bureau of Industry and Security",
                "US",
                Format.JSON,
                "https://www.bis.gov/regulations/ear/744#supplement-4-744");
        put(
                map,
                ListSource.US_BIS_MEU,
                "U.S. Department of Commerce, Bureau of Industry and Security",
                "US",
                Format.JSON,
                "https://www.bis.gov/regulations/ear/744#supplement-7-744");
        put(
                map,
                ListSource.EU_CONSOLIDATED,
                "European Commission",
                "EU",
                Format.XML,
                "https://data.europa.eu/data/datasets/consolidated-list-of-persons-groups-and-entities-subject-to-eu-financial-sanctions");
        put(
                map,
                ListSource.EU_SANCTIONS_MAP,
                "European Union, EU Sanctions Map",
                "EU",
                Format.JSON,
                "https://www.sanctionsmap.eu/");
        put(
                map,
                ListSource.EU_TRAVEL_BANS,
                "European Commission",
                "EU",
                Format.XML,
                "https://webgate.ec.europa.eu/fsd/fsf");
        put(
                map,
                ListSource.EU_JOURNAL,
                "Official Journal of the European Union",
                "EU",
                Format.XML,
                "https://eur-lex.europa.eu/");
        put(
                map,
                ListSource.UN_CONSOLIDATED,
                "United Nations Security Council",
                "UN",
                Format.XML,
                "https://www.un.org/securitycouncil/content/un-sc-consolidated-list");
        put(
                map,
                ListSource.UK_HMT,
                "Foreign, Commonwealth and Development Office",
                "GB",
                Format.XML,
                "https://www.gov.uk/government/publications/the-uk-sanctions-list");
        put(
                map,
                ListSource.CA_CONSOLIDATED,
                "Global Affairs Canada",
                "CA",
                Format.XML,
                "https://www.international.gc.ca/world-monde/international_relations-relations_internationales/sanctions/consolidated-consolide.aspx");
        put(
                map,
                ListSource.CH_SECO,
                "State Secretariat for Economic Affairs (SECO)",
                "CH",
                Format.XML,
                "https://www.seco.admin.ch/seco/en/home/Aussenwirtschaftspolitik_Wirtschaftliche_Zusammenarbeit/Wirtschaftsbeziehungen/Exportkontrollen-und-Sanktionen/Sanktionen-Embargos.html");
        put(
                map,
                ListSource.AU_DFAT,
                "Department of Foreign Affairs and Trade",
                "AU",
                Format.XLSX,
                "https://www.dfat.gov.au/international-relations/security/sanctions/consolidated-list");
        put(
                map,
                ListSource.FR_TRESOR,
                "Direction générale du Trésor",
                "FR",
                Format.JSON,
                "https://gels-avoirs.dgtresor.gouv.fr/");
        put(
                map,
                ListSource.BE_FOD,
                "FPS Finance (FOD Financiën)",
                "BE",
                Format.CSV,
                "https://financien.belgium.be/nl/thesaurie/financiele-sancties/terrorisme-en-terrorismefinanciering");
        put(
                map,
                ListSource.NZ_RUSSIA,
                "Ministry of Foreign Affairs and Trade",
                "NZ",
                Format.XLSX,
                "https://www.mfat.govt.nz/en/countries-and-regions/europe/ukraine/russian-invasion-of-ukraine/sanctions/");
        put(
                map,
                ListSource.JP_MOF,
                "Ministry of Finance",
                "JP",
                Format.XLSX,
                "https://www.mof.go.jp/policy/international_policy/gaitame_kawase/gaitame/economic_sanctions/list.html");
        put(
                map,
                ListSource.TR_MASAK,
                "Financial Crimes Investigation Board (MASAK)",
                "TR",
                Format.XLSX,
                "https://masak.hmb.gov.tr/");
        put(
                map,
                ListSource.PL_MSWIA,
                "Ministry of the Interior and Administration (MSWiA)",
                "PL",
                Format.HTML,
                "https://www.gov.pl/web/mswia/lista-osob-i-podmiotow-objetych-sankcjami");
        put(
                map,
                ListSource.IL_WMD_TERROR,
                "National Bureau for Counter Terror Financing (NBCTF)",
                "IL",
                Format.XLSX,
                "https://nbctf.mod.gov.il/en/sanctions/");
        put(
                map,
                ListSource.MD_TERROR,
                "Intelligence and Security Service (SIS)",
                "MD",
                Format.HTML,
                "https://antiteror.sis.md/lista-terorista-xls");
        put(
                map,
                ListSource.MC_FUND_FREEZING,
                "Government of Monaco",
                "MC",
                Format.JSON,
                "https://geldefonds.gouv.mc/");
        put(
                map,
                ListSource.UA_NSDC,
                "National Security and Defense Council (NSDC)",
                "UA",
                Format.JSON,
                "https://drs.nsdc.gov.ua/");
        put(
                map,
                ListSource.QA_NCTC,
                "National Counter Terrorism Committee (NCTC)",
                "QA",
                Format.JSON,
                "https://www.moci.gov.qa/en/about-the-ministry/anti-money-laundering-and-terrorism-financing/legal-framework/unified-record-of-persons-and-entities-designated-on-sanction-list/");
        put(
                map,
                ListSource.ZA_FIC,
                "Financial Intelligence Centre (FIC)",
                "ZA",
                Format.XML,
                "https://www.fic.gov.za/");
        put(
                map,
                ListSource.LV_FIU,
                "Financial Intelligence Unit (FID)",
                "LV",
                Format.XML,
                "https://sankcijas.fid.gov.lv");
        put(
                map,
                ListSource.AR_REPET,
                "Ministry of Justice (RePET)",
                "AR",
                Format.JSON,
                "https://repet.jus.gob.ar/");
        put(
                map,
                ListSource.IN_MHA,
                "Ministry of Home Affairs",
                "IN",
                Format.HTML,
                "https://www.mha.gov.in/en/page/individual-terrorists-under-uapa");
        put(
                map,
                ListSource.IN_MHA_ORG,
                "Ministry of Home Affairs",
                "IN",
                Format.PDF,
                "https://www.mha.gov.in/en/divisionofmha/counter-terrorism-and-counter-radicalization-division/Banned-Organizations");
        put(
                map,
                ListSource.US_FBI_WANTED,
                "U.S. Federal Bureau of Investigation",
                "US",
                Format.JSON,
                "https://www.fbi.gov/wanted");
        put(
                map,
                ListSource.EU_MOST_WANTED,
                "Europol (ENFAST)",
                "EU",
                Format.HTML,
                "https://eumostwanted.eu/");
        put(
                map,
                ListSource.WB_DEBARRED,
                "World Bank Group",
                "WB",
                Format.JSON,
                "https://www.worldbank.org/en/projects-operations/procurement/debarred-firms");
        put(
                map,
                ListSource.WIKIDATA_PEP,
                "Wikidata",
                "WD",
                Format.JSON,
                "https://www.wikidata.org/");
        put(
                map,
                ListSource.GLEIF_STATE_OWNED,
                "Global Legal Entity Identifier Foundation",
                "LE",
                Format.JSON,
                "https://www.gleif.org/en/lei-data/gleif-golden-copy");
        put(
                map,
                ListSource.GLEIF_SANCTION_LINKED,
                "Global Legal Entity Identifier Foundation",
                "LE",
                Format.JSON,
                "https://www.gleif.org/en/lei-data/gleif-golden-copy");
        put(
                map,
                ListSource.US_HHS_LEIE,
                "U.S. Department of Health and Human Services, Office of Inspector General",
                "US",
                Format.CSV,
                "https://oig.hhs.gov/exclusions/");
        put(
                map,
                ListSource.TW_SHTC,
                "International Trade Administration, Ministry of Economic Affairs",
                "TW",
                Format.CSV,
                "https://www.trade.gov.tw/");
        put(
                map,
                ListSource.CA_LISTED_TERRORISTS,
                "Public Safety Canada",
                "CA",
                Format.XML,
                "https://www.publicsafety.gc.ca/cnt/ntnl-scrt/cntr-trrrsm/lstd-ntts/crrnt-lstd-ntts-en.aspx");
        put(
                map,
                ListSource.NL_TERRORISM,
                "Ministry of Foreign Affairs of the Netherlands",
                "NL",
                Format.ODS,
                "https://www.government.nl/topics/terrorism/national-terrorism-list");
        put(
                map,
                ListSource.SA_PCCT,
                "Presidency of State Security of Saudi Arabia",
                "SA",
                Format.XLSX,
                "https://pctc.pss.gov.sa/");
        put(
                map,
                ListSource.IQ_AML,
                "Anti-Money Laundering and Counter-Terrorism Financing Office of Iraq",
                "IQ",
                Format.JSON,
                "https://aml.iq/");
        put(
                map,
                ListSource.LT_ENTRY_BAN,
                "Migration Department of Lithuania",
                "LT",
                Format.JSON,
                "https://www.migracija.lt/");
        put(
                map,
                ListSource.BR_SLAVE_LABOUR,
                "Ministry of Labour and Employment of Brazil",
                "BR",
                Format.CSV,
                "https://www.gov.br/trabalho-e-emprego/");
        put(
                map,
                ListSource.IL_NBCTF_CRYPTO,
                "National Bureau for Counter Terror Financing (NBCTF)",
                "IL",
                Format.JSON,
                "https://nbctf.mod.gov.il/en/sanctions/");
        put(
                map,
                ListSource.UK_PSC_LINKED,
                "Companies House",
                "GB",
                Format.JSON,
                "https://download.companieshouse.gov.uk/en_pscdata.html");
        put(
                map,
                ListSource.PL_GIIF,
                "General Inspector of Financial Information (GIIF), Ministry of Finance",
                "PL",
                Format.XLSX,
                "https://www.gov.pl/web/finanse/lista-osob-i-podmiotow-wobec-ktorych-stosuje-sie-szczegolne-srodki-ograniczajace-na-podstawie-art-118-ustawy-z-dnia-1-marca-2018-r-o-przeciwdzialaniu-praniu-pieniedzy-i-finansowaniu-terroryzmu");
        put(
                map,
                ListSource.UK_PROSCRIBED,
                "Home Office",
                "GB",
                Format.XML,
                "https://www.gov.uk/government/publications/proscribed-terror-groups-or-organisations--2");
        put(
                map,
                ListSource.AU_LISTED_TERRORISTS,
                "Department of Home Affairs",
                "AU",
                Format.HTML,
                "https://www.nationalsecurity.gov.au/what-australia-is-doing/terrorist-organisations/listed-terrorist-organisations");
        put(
                map,
                ListSource.NZ_DESIGNATED_TERRORISTS,
                "New Zealand Police",
                "NZ",
                Format.HTML,
                "https://www.police.govt.nz/advice/personal-community/counterterrorism/designated-entities");
        put(
                map,
                ListSource.BR_CEIS,
                "Comptroller General of the Union (CGU)",
                "BR",
                Format.CSV,
                "https://portaldatransparencia.gov.br/sancoes/ceis");
        put(
                map,
                ListSource.UK_DISQUALIFIED_DIRECTORS,
                "Companies House",
                "GB",
                Format.HTML,
                "https://find-and-update.company-information.service.gov.uk/register-of-disqualifications/A");
        put(
                map,
                ListSource.CZ_TERRORISTS,
                "Government of the Czech Republic (e-Sbírka)",
                "CZ",
                Format.JSON,
                "https://www.e-sbirka.cz/sb/2008/210");
        put(
                map,
                ListSource.US_SAM_EXCLUSIONS,
                "U.S. General Services Administration (SAM.gov)",
                "US",
                Format.CSV,
                "https://sam.gov/search/?index=ex");
        put(
                map,
                ListSource.US_STATE_FTO,
                "U.S. Department of State, Bureau of Counterterrorism",
                "US",
                Format.HTML,
                "https://www.state.gov/foreign-terrorist-organizations/");
        put(
                map,
                ListSource.US_STATE_TEL,
                "U.S. Department of State, Bureau of Counterterrorism",
                "US",
                Format.HTML,
                "https://www.state.gov/terrorist-exclusion-list/");
        put(
                map,
                ListSource.JP_METI_EUL,
                "Ministry of Economy, Trade and Industry (METI)",
                "JP",
                Format.PDF,
                "https://www.meti.go.jp/policy/anpo/law09-2.html");
        put(
                map,
                ListSource.BR_CNEP,
                "Comptroller General of the Union (CGU)",
                "BR",
                Format.CSV,
                "https://portaldatransparencia.gov.br/sancoes/cnep");
        put(
                map,
                ListSource.BR_TCU_INIDONEOS,
                "Federal Court of Accounts (TCU)",
                "BR",
                Format.CSV,
                "https://certidoes.apps.tcu.gov.br/lista-inidoneos");
        put(
                map,
                ListSource.BR_TCU_INABILITADOS,
                "Federal Court of Accounts (TCU)",
                "BR",
                Format.CSV,
                "https://certidoes.apps.tcu.gov.br/lista-inabilitados");
        put(
                map,
                ListSource.EU_ESMA_SANCTIONS,
                "European Securities and Markets Authority (ESMA)",
                "EU",
                Format.JSON,
                "https://registers.esma.europa.eu/publication/searchRegister?core=esma_registers_sanctions");
        put(
                map,
                ListSource.EU_ESMA_SUSPENSIONS,
                "European Securities and Markets Authority (ESMA)",
                "EU",
                Format.JSON,
                "https://registers.esma.europa.eu/publication/searchRegister?core=esma_registers_saris_new");
        put(
                map,
                ListSource.UA_GUR,
                "Defence Intelligence of Ukraine (GUR)",
                "UA",
                Format.HTML,
                "https://war-sanctions.gur.gov.ua/en");
        put(
                map,
                ListSource.IDB_SANCTIONS,
                "Inter-American Development Bank (IDB) Sanctions Office",
                "IA",
                Format.CSV,
                "https://data.iadb.org/dataset/dataset-of-sanctioned-firms-and-individuals");
        put(
                map,
                ListSource.KE_FRC,
                "Financial Reporting Centre (FRC)",
                "KE",
                Format.XLSX,
                "https://www.frc.go.ke/");
        put(
                map,
                ListSource.NG_NIGSAC,
                "Nigeria Sanctions Committee (NSC)",
                "NG",
                Format.HTML,
                "https://nigsac.gov.ng/IndSancList");
        put(
                map,
                ListSource.ID_DTTOT,
                "Indonesian Financial Transaction Reports and Analysis Centre (PPATK)",
                "ID",
                Format.XLSX,
                "https://www.ppatk.go.id/dalam_negeri/read/1400/daftar-terduga-teroris-dan-organisasi-teroris-dttot.html");
        put(
                map,
                ListSource.TN_CNLCT,
                "National Counter-Terrorism Commission (CNLCT)",
                "TN",
                Format.XLSX,
                "https://www.cnlct.tn/?page_id=2559");
        put(
                map,
                ListSource.TH_AMLO,
                "Anti-Money Laundering Office (AMLO)",
                "TH",
                Format.HTML,
                "https://aps.amlo.go.th/aps/public/dplth/");
        put(
                map,
                ListSource.AU_SANCTIONED_SPONSORS,
                "Australian Border Force",
                "AU",
                Format.JSON,
                "https://www.abf.gov.au/about-us/what-we-do/sponsor-sanctions/register-of-sanctioned-sponsors");
        put(
                map,
                ListSource.IN_NSE_DEBARRED,
                "National Stock Exchange of India (NSE)",
                "IN",
                Format.XLSX,
                "https://www.nseindia.com/regulations/member-sebi-debarred-entities");
        put(
                map,
                ListSource.CH_FINMA_WARNING,
                "Swiss Financial Market Supervisory Authority (FINMA)",
                "CH",
                Format.JSON,
                "https://www.finma.ch/en/finma-public/warnungen/warning-list/");
        put(
                map,
                ListSource.TR_SPK_TRADING_BANS,
                "Capital Markets Board of Turkey (SPK)",
                "TR",
                Format.JSON,
                "https://idariyaptirimlar.spk.gov.tr/IslemYasaklari");
        put(
                map,
                ListSource.PL_POLICE_WANTED,
                "Polish Police (Komenda Główna Policji)",
                "PL",
                Format.HTML,
                "https://poszukiwani.policja.gov.pl/");
        put(
                map,
                ListSource.UK_PARLIAMENT,
                "UK Parliament",
                "GB",
                Format.JSON,
                "https://members-api.parliament.uk/");
        put(
                map,
                ListSource.CIA_WORLD_LEADERS,
                "U.S. Central Intelligence Agency",
                "US",
                Format.JSON,
                "https://www.cia.gov/resources/world-leaders/");
        put(
                map,
                ListSource.US_STATE_LEGISLATORS,
                "Open States (Plural Policy)",
                "US",
                Format.CSV,
                "https://open.pluralpolicy.com/data/");
        put(
                map,
                ListSource.FR_ELECTED_OFFICIALS,
                "French Ministry of the Interior",
                "FR",
                Format.CSV,
                "https://www.data.gouv.fr/fr/datasets/repertoire-national-des-elus-1/");
        put(
                map,
                ListSource.BR_PEP,
                "Comptroller General of Brazil (CGU), Portal da Transparência",
                "BR",
                Format.CSV,
                "https://portaldatransparencia.gov.br/download-de-dados/pep");
        put(
                map,
                ListSource.US_CONGRESS,
                "congress-legislators project (unitedstates)",
                "US",
                Format.JSON,
                "https://github.com/unitedstates/congress-legislators");
        put(
                map,
                ListSource.EU_PARLIAMENT,
                "European Parliament",
                "EU",
                Format.JSON,
                "https://data.europarl.europa.eu/en/developer-corner/opendata-api");
        put(
                map,
                ListSource.US_UFLPA_ENTITY_LIST,
                "US Department of Homeland Security (Forced Labor Enforcement Task Force)",
                "US",
                Format.HTML,
                "https://www.dhs.gov/uflpa-entity-list");
        put(
                map,
                ListSource.DE_BUNDESTAG,
                "German Bundestag",
                "DE",
                Format.XML,
                "https://www.bundestag.de/services/opendata");
        put(
                map,
                ListSource.CA_HOUSE_OF_COMMONS,
                "House of Commons of Canada",
                "CA",
                Format.XML,
                "https://www.ourcommons.ca/Members/en/search");
        put(
                map,
                ListSource.UA_VERKHOVNA_RADA,
                "Verkhovna Rada of Ukraine",
                "UA",
                Format.JSON,
                "https://data.rada.gov.ua/open/data/mps-skl9");
        put(
                map,
                ListSource.PL_SEJM,
                "Chancellery of the Sejm of the Republic of Poland",
                "PL",
                Format.JSON,
                "https://api.sejm.gov.pl/");
        put(
                map,
                ListSource.NO_STORTING,
                "Stortinget",
                "NO",
                Format.JSON,
                "https://data.stortinget.no/");
        put(
                map,
                ListSource.LT_SEIMAS,
                "Office of the Seimas of the Republic of Lithuania",
                "LT",
                Format.XML,
                "https://www.lrs.lt/sip/portal.show?p_r=37067");
        put(
                map,
                ListSource.CH_PARLIAMENT,
                "Parliamentary Services of the Swiss Federal Assembly",
                "CH",
                Format.JSON,
                "https://ws.parlament.ch/odata.svc/");
        put(
                map,
                ListSource.NL_TWEEDE_KAMER,
                "Tweede Kamer der Staten-Generaal",
                "NL",
                Format.JSON,
                "https://opendata.tweedekamer.nl/");
        put(
                map,
                ListSource.BR_CAMARA,
                "Câmara dos Deputados",
                "BR",
                Format.JSON,
                "https://dadosabertos.camara.leg.br/");
        put(
                map,
                ListSource.DK_FOLKETING,
                "Folketinget",
                "DK",
                Format.JSON,
                "https://www.ft.dk/da/dokumenter/aabne_data");
        put(
                map,
                ListSource.SE_RIKSDAG,
                "Sveriges riksdag",
                "SE",
                Format.JSON,
                "https://data.riksdagen.se/");
        put(
                map,
                ListSource.IE_OIREACHTAS,
                "Houses of the Oireachtas",
                "IE",
                Format.JSON,
                "https://api.oireachtas.ie/");
        put(
                map,
                ListSource.CL_CAMARA,
                "Cámara de Diputadas y Diputados de Chile",
                "CL",
                Format.XML,
                "https://opendata.camara.cl/");
        put(
                map,
                ListSource.CZ_CHAMBER_OF_DEPUTIES,
                "Poslanecká sněmovna Parlamentu České republiky",
                "CZ",
                Format.CSV,
                "https://www.psp.cz/sqw/hp.sqw?k=1300");
        put(
                map,
                ListSource.BR_SENADO,
                "Senado Federal",
                "BR",
                Format.JSON,
                "https://legis.senado.leg.br/dadosabertos/docs/");
        put(
                map,
                ListSource.IS_ALTHINGI,
                "Alþingi",
                "IS",
                Format.XML,
                "https://www.althingi.is/altext/xml/");
        put(
                map,
                ListSource.TW_LEGISLATIVE_YUAN,
                "Legislative Yuan",
                "TW",
                Format.JSON,
                "https://data.ly.gov.tw/");
        put(
                map,
                ListSource.BE_CHAMBER,
                "Kamer van volksvertegenwoordigers / Chambre des représentants",
                "BE",
                Format.HTML,
                "https://www.dekamer.be/");
        put(
                map,
                ListSource.AR_SENADO,
                "Honorable Senado de la Nación Argentina",
                "AR",
                Format.JSON,
                "https://www.senado.gob.ar/micrositios/DatosAbiertos/");
        put(
                map,
                ListSource.JP_SHUGIIN,
                "House of Representatives, Japan (衆議院)",
                "JP",
                Format.HTML,
                "https://www.shugiin.go.jp/internet/index.nsf/html/index_e.htm");
        put(
                map,
                ListSource.JP_SANGIIN,
                "House of Councillors, Japan (参議院)",
                "JP",
                Format.HTML,
                "https://www.sangiin.go.jp/eng/index.htm");
        put(
                map,
                ListSource.HR_SABOR,
                "Hrvatski sabor",
                "HR",
                Format.HTML,
                "https://www.sabor.hr/en/mps");
        put(
                map,
                ListSource.BG_NATIONAL_ASSEMBLY,
                "Народно събрание на Република България",
                "BG",
                Format.JSON,
                "https://www.parliament.bg/en");
        put(
                map,
                ListSource.EE_RIIGIKOGU,
                "Riigikogu",
                "EE",
                Format.JSON,
                "https://api.riigikogu.ee/swagger-ui.html");
        put(
                map,
                ListSource.LU_CHAMBER,
                "Chambre des Députés du Grand-Duché de Luxembourg",
                "LU",
                Format.HTML,
                "https://www.chd.lu/en/deputies");
        put(
                map,
                ListSource.RO_SENAT,
                "Senatul României",
                "RO",
                Format.HTML,
                "https://www.senat.ro/FisaSenatori.aspx");
        put(
                map,
                ListSource.NI_ASSEMBLY,
                "Northern Ireland Assembly",
                "GB",
                Format.JSON,
                "https://data.niassembly.gov.uk/");
        put(
                map,
                ListSource.RS_NATIONAL_ASSEMBLY,
                "National Assembly of the Republic of Serbia",
                "RS",
                Format.HTML,
                "http://www.parlament.gov.rs/national-assembly/composition/members-of-parliament/current-legislature.487.html");
        put(
                map,
                ListSource.KE_NATIONAL_ASSEMBLY,
                "Parliament of Kenya",
                "KE",
                Format.HTML,
                "https://www.parliament.go.ke/the-national-assembly/mps");
        put(
                map,
                ListSource.GB_SCOTTISH_PARLIAMENT,
                "Scottish Parliament",
                "GB",
                Format.JSON,
                "https://data.parliament.scot/api/");
        put(
                map,
                ListSource.KE_SENATE,
                "Parliament of Kenya",
                "KE",
                Format.HTML,
                "https://www.parliament.go.ke/the-senate/senators");
        put(
                map,
                ListSource.BA_PARLIAMENT,
                "Parliamentary Assembly of Bosnia and Herzegovina",
                "BA",
                Format.HTML,
                "https://www.parlament.ba/representative/list?lang=en");
        put(
                map,
                ListSource.IT_SENATO,
                "Senato della Repubblica",
                "IT",
                Format.JSON,
                "https://dati.senato.it/sito/home");
        put(
                map,
                ListSource.CO_SENADO,
                "Senado de la República de Colombia",
                "CO",
                Format.HTML,
                "https://www.senado.gov.co/index.php/el-senado/senadores");
        put(
                map,
                ListSource.BO_DIPUTADOS,
                "Cámara de Diputados de Bolivia",
                "BO",
                Format.HTML,
                "https://diputados.gob.bo/diputados/");
        put(
                map,
                ListSource.US_OCC_ENFORCEMENT,
                "U.S. Office of the Comptroller of the Currency (OCC)",
                "US",
                Format.JSON,
                "https://apps.occ.gov/EASearch/");
        put(
                map,
                ListSource.US_FED_ENFORCEMENT,
                "Board of Governors of the U.S. Federal Reserve System",
                "US",
                Format.CSV,
                "https://www.federalreserve.gov/supervisionreg/enforcementactions.htm");
        put(
                map,
                ListSource.INTERPOL_RED,
                "INTERPOL",
                "IP",
                Format.JSON,
                "https://www.interpol.int/How-we-work/Notices/View-Red-Notices");
        put(
                map,
                ListSource.US_PA_MEDICHECK,
                "Pennsylvania Department of Human Services",
                "US",
                Format.CSV,
                "https://www.pa.gov/agencies/dhs/report-fraud/medicheck-list");
        put(
                map,
                ListSource.US_AR_MEDICAID_EXCLUSIONS,
                "Arkansas Department of Human Services",
                "US",
                Format.CSV,
                "https://dhs.arkansas.gov/dhs/portal/Exclusions/PublicSearch/");
        put(
                map,
                ListSource.IN_LOK_SABHA,
                "Lok Sabha Secretariat, Parliament of India",
                "IN",
                Format.JSON,
                "https://sansad.in/ls/members");
        put(
                map,
                ListSource.US_NY_OMIG_EXCLUSIONS,
                "New York State Office of the Medicaid Inspector General (OMIG)",
                "US",
                Format.XLSX,
                "https://omig.ny.gov/medicaid-fraud/medicaid-exclusions");
        put(
                map,
                ListSource.US_KY_MEDICAID_TERMINATIONS,
                "Kentucky Department for Medicaid Services",
                "US",
                Format.XLSX,
                "https://chfs.ky.gov/agencies/dms/dpi/pe/Pages/terminated.aspx");
        put(
                map,
                ListSource.US_MD_SANCTIONED_PROVIDERS,
                "Maryland Department of Health",
                "US",
                Format.XLSX,
                "https://health.maryland.gov/mmcp/provider/Pages/sanctioned_list.aspx");
        put(
                map,
                ListSource.ADB_SANCTIONS,
                "Asian Development Bank (ADB) Office of Anticorruption and Integrity",
                "AB",
                Format.JSON,
                "https://www.adb.org/who-we-are/integrity/sanctions");
        put(
                map,
                ListSource.AFDB_DEBARRED,
                "African Development Bank Group (AfDB) Sanctions Office",
                "FB",
                Format.JSON,
                "https://www.afdb.org/en/projects-operations/debarment-and-sanctions-procedures");
        put(
                map,
                ListSource.BR_BCB_DISQUALIFIED,
                "Central Bank of Brazil (BCB)",
                "BR",
                Format.JSON,
                "https://dadosabertos.bcb.gov.br/dataset/processo-administrativo-sancionador---qgi-e-qgp");
        put(
                map,
                ListSource.BR_BCB_PROHIBITED,
                "Central Bank of Brazil (BCB)",
                "BR",
                Format.JSON,
                "https://dadosabertos.bcb.gov.br/dataset/processo-administrativo-sancionador---qgi-e-qgp");
        put(
                map,
                ListSource.UA_SFMS,
                "State Financial Monitoring Service of Ukraine (SFMS)",
                "UA",
                Format.XML,
                "https://fiu.gov.ua/en/pages/dijalnist/protidija-terorizmu/perelik-teroristiv");
        put(
                map,
                ListSource.EG_TERRORISTS,
                "Egyptian Money Laundering and Terrorist Financing Combating Unit (EMLCU)",
                "EG",
                Format.XLSX,
                "https://mlcu.org.eg/ar/3125/");
        put(
                map,
                ListSource.DE_BKA_WANTED,
                "Bundeskriminalamt (BKA)",
                "DE",
                Format.HTML,
                "https://www.bka.de/DE/IhreSicherheit/Fahndungen/fahndungen_node.html");
        put(
                map,
                ListSource.NL_MOST_WANTED,
                "Politie (Netherlands Police)",
                "NL",
                Format.JSON,
                "https://www.politie.nl/en/wanted/most-wanted-list");
        put(
                map,
                ListSource.US_STATE_CUBA,
                "U.S. Department of State",
                "US",
                Format.HTML,
                "https://www.state.gov/cuba-sanctions/");
        put(
                map,
                ListSource.US_STATE_KLEPTO,
                "U.S. Department of State, Bureau of International Narcotics and Law Enforcement Affairs",
                "US",
                Format.HTML,
                "https://www.state.gov/reports/report-to-congress-on-anti-kleptocracy-and-human-rights-visa-restrictions-public-listing/");
        put(
                map,
                ListSource.US_SEC_PAUSE,
                "U.S. Securities and Exchange Commission",
                "US",
                Format.HTML,
                "https://www.sec.gov/enforcement-litigation/public-alerts-unregistered-soliciting-entities");
        put(
                map,
                ListSource.US_SEC_HARMED_INVESTORS,
                "U.S. Securities and Exchange Commission",
                "US",
                Format.HTML,
                "https://www.sec.gov/enforcement-litigation/distributions-harmed-investors");
        put(
                map,
                ListSource.MY_BNM_ALERT,
                "Bank Negara Malaysia (BNM)",
                "MY",
                Format.JSON,
                "https://www.bnm.gov.my/financial-consumer-alert-list");
        put(
                map,
                ListSource.SI_BUSINESS_RESTRICTIONS,
                "Commission for the Prevention of Corruption of Slovenia (KPK)",
                "SI",
                Format.JSON,
                "https://www.kpk-rs.si/sl/instituti/omejitve-poslovanja");
        put(
                map,
                ListSource.US_MT_MEDICAID_EXCLUSIONS,
                "Montana Department of Public Health and Human Services (DPHHS)",
                "US",
                Format.XLSX,
                "https://dphhs.mt.gov/MontanaHealthcarePrograms/TerminatedExcludedProviders");
        put(
                map,
                ListSource.US_VT_MEDICAID_EXCLUSIONS,
                "Department of Vermont Health Access (Vermont Medicaid)",
                "US",
                Format.XLSX,
                "https://www.vtmedicaid.com/");
        put(
                map,
                ListSource.US_WA_MEDICAID_TERMINATIONS,
                "Washington State Health Care Authority (HCA)",
                "US",
                Format.XLSX,
                "https://www.hca.wa.gov/billers-providers-partners/become-apple-health-provider/provider-termination-and-exclusion-list");
        put(
                map,
                ListSource.US_MO_MEDICAID_SANCTIONS,
                "Missouri Medicaid Audit and Compliance (MMAC)",
                "US",
                Format.XLSX,
                "https://mmac.mo.gov/providers/provider-sanctions/");
        put(
                map,
                ListSource.US_MI_MEDICAID_SANCTIONS,
                "Michigan Department of Health and Human Services (MDHHS)",
                "US",
                Format.XLSX,
                "https://www.michigan.gov/mdhhs/doing-business/providers/providers/billingreimbursement/list-of-sanctioned-providers");
        put(
                map,
                ListSource.US_PLUM_BOOK,
                "US Office of Personnel Management (OPM)",
                "US",
                Format.CSV,
                "https://www.opm.gov/about-us/open-government/plum-reporting/plum-data/");
        put(
                map,
                ListSource.ES_CONGRESO,
                "Congreso de los Diputados",
                "ES",
                Format.JSON,
                "https://www.congreso.es/es/opendata/diputados");
        put(
                map,
                ListSource.ES_SENADO,
                "Senado de España",
                "ES",
                Format.XML,
                "https://www.senado.es/web/relacionesciudadanos/datosabiertos/catalogodatos/index.html");
        put(
                map,
                ListSource.RO_CDEP,
                "Camera Deputaților",
                "RO",
                Format.HTML,
                "https://www.cdep.ro/ords/pls/parlam/structura2015.de?idl=2");
        put(
                map,
                ListSource.LV_SAEIMA,
                "Latvijas Republikas Saeima",
                "LV",
                Format.HTML,
                "https://www.saeima.lv/lv/sasaukumi/15-saeima/deputati/");
        put(
                map,
                ListSource.GR_PARLIAMENT,
                "Hellenic Parliament",
                "GR",
                Format.HTML,
                "https://www.hellenicparliament.gr/en/Vouleftes/Viografika-Stoicheia/");
        put(
                map,
                ListSource.FI_EDUSKUNTA,
                "Eduskunta",
                "FI",
                Format.JSON,
                "https://avoindata.eduskunta.fi/");
        put(
                map,
                ListSource.MT_PARLAMENT,
                "Parliament of Malta",
                "MT",
                Format.HTML,
                "https://parlament.mt/en/15th-leg/political-groups/");
        put(
                map,
                ListSource.CY_PARLIAMENT,
                "House of Representatives of Cyprus",
                "CY",
                Format.HTML,
                "https://www.parliament.cy/en/general-information/composition/members-of-the-house/biographical-notes");
        put(
                map,
                ListSource.SI_DZ,
                "Državni zbor Republike Slovenije",
                "SI",
                Format.XML,
                "https://fotogalerija.dz-rs.si/datoteke/opendata/SIF.XML");
        put(
                map,
                ListSource.ZA_PARLIAMENT,
                "People's Assembly (Parliamentary Monitoring Group)",
                "ZA",
                Format.JSON,
                "https://www.pa.org.za/");
        put(
                map,
                ListSource.AR_DIPUTADOS,
                "Honorable Cámara de Diputados de la Nación",
                "AR",
                Format.HTML,
                "https://www.hcdn.gob.ar/diputados/");
        put(
                map,
                ListSource.NZ_PARLIAMENT,
                "Parliamentary Service (New Zealand)",
                "NZ",
                Format.CSV,
                "https://catalogue.data.govt.nz/dataset/members-of-parliament");
        put(
                map,
                ListSource.AU_PARLIAMENT,
                "Parliament of Australia (Parliamentary Handbook)",
                "AU",
                Format.JSON,
                "https://handbook.aph.gov.au/");
        put(
                map,
                ListSource.PH_SENATE,
                "Senate of the Philippines",
                "PH",
                Format.JSON,
                "https://senate.gov.ph/senators/20-congress-senators");
        put(
                map,
                ListSource.EBRD_INELIGIBLE,
                "European Bank for Reconstruction and Development (EBRD)",
                "EB",
                Format.JSON,
                "https://www.ebrd.com/home/who-we-are/strategies-governance-compliance/ebrd-sanctions-system/ineligible-entities.html");
        put(
                map,
                ListSource.MY_SC_INVESTOR_ALERT,
                "Securities Commission Malaysia (SC)",
                "MY",
                Format.HTML,
                "https://www.sc.com.my/investor-alert-list");
        put(
                map,
                ListSource.MY_SC_AOB,
                "Securities Commission Malaysia (SC), Audit Oversight Board (AOB)",
                "MY",
                Format.HTML,
                "https://www.sc.com.my/aob/aobs-sanctions");
        put(
                map,
                ListSource.EE_INTERNATIONAL_SANCTIONS,
                "Ministry of Foreign Affairs of Estonia (Välisministeerium)",
                "EE",
                Format.HTML,
                "https://www.vm.ee/en/activity/international-sanctions/sanctions-government-republic-estonia");
        put(
                map,
                ListSource.US_CBP_WRO,
                "U.S. Customs and Border Protection (CBP)",
                "US",
                Format.CSV,
                "https://www.cbp.gov/newsroom/stats/trade/withhold-release-orders-findings-dashboard");
        put(
                map,
                ListSource.PARIS_MOU_BANNED,
                "Paris MoU on Port State Control, via EMSA",
                "XP",
                Format.JSON,
                "https://parismou.org/banning/");
        put(
                map,
                ListSource.TOKYO_MOU_DETENTION,
                "Tokyo MoU on Port State Control (APCIS)",
                "XT",
                Format.HTML,
                "https://www.tokyo-mou.org/inspections-detentions/detention-list/");
        put(
                map,
                ListSource.BLACK_SEA_MOU_DETENTION,
                "Black Sea MoU on Port State Control",
                "XB",
                Format.HTML,
                "https://bsis.bsmou.org/public_det/?action=getinspections");
        put(
                map,
                ListSource.AT_NATIONALRAT,
                "Parlament Österreich",
                "AT",
                Format.JSON,
                "https://www.parlament.gv.at/recherchieren/personen/nationalrat/");
        put(
                map,
                ListSource.TR_TBMM,
                "Türkiye Büyük Millet Meclisi (TBMM)",
                "TR",
                Format.HTML,
                "https://www.tbmm.gov.tr/milletvekili/AllList");
        put(
                map,
                ListSource.CO_CAMARA,
                "Cámara de Representantes de Colombia",
                "CO",
                Format.HTML,
                "https://www.camara.gov.co/representantes/");
        put(
                map,
                ListSource.CA_SENATE,
                "Senate of Canada",
                "CA",
                Format.HTML,
                "https://sencanada.ca/en/senators/");
        put(
                map,
                ListSource.PH_GPPB_BLACKLIST,
                "Government Procurement Policy Board (GPPB)",
                "PH",
                Format.JSON,
                "https://onlineblacklistingportal.gppb.gov.ph/");
        put(
                map,
                ListSource.US_DC_EXCLUDED_PARTIES,
                "District of Columbia Office of Contracting and Procurement (OCP)",
                "US",
                Format.HTML,
                "https://ocp.dc.gov/page/excluded-parties-list");
        put(
                map,
                ListSource.US_FDA_DISQUALIFIED_INVESTIGATORS,
                "U.S. Food and Drug Administration (FDA)",
                "US",
                Format.HTML,
                "https://www.accessdata.fda.gov/scripts/SDA/sdExportData.cfm?sd=clinicalinvestigatorsdisqualificationproceedings&exportType=msexcel");
        put(
                map,
                ListSource.US_BIS_ANTIBOYCOTT,
                "U.S. Department of Commerce, Bureau of Industry and Security",
                "US",
                Format.HTML,
                "https://www.bis.gov/about-bis/bis-leadership-and-offices/OAC/alleged-antiboycott-violations");
        put(
                map,
                ListSource.NO_NBIM_EXCLUSIONS,
                "Norges Bank Investment Management (NBIM)",
                "NO",
                Format.HTML,
                "https://www.nbim.no/en/responsible-investment/exclusion-of-companies/");
        put(
                map,
                ListSource.US_FINCEN_SPECIAL_MEASURES,
                "U.S. Department of the Treasury, Financial Crimes Enforcement Network (FinCEN)",
                "US",
                Format.HTML,
                "https://www.fincen.gov/resources/statutes-and-regulations/special-measures/");
        put(
                map,
                ListSource.PY_CONGRESO,
                "Congreso Nacional del Paraguay",
                "PY",
                Format.JSON,
                "https://datos.congreso.gov.py/");
        put(
                map,
                ListSource.HN_CONGRESO,
                "Congreso Nacional de Honduras",
                "HN",
                Format.JSON,
                "https://congresonacional.hn/");
        put(
                map,
                ListSource.MN_STATE_GREAT_KHURAL,
                "State Great Khural of Mongolia (Монгол Улсын Их Хурал)",
                "MN",
                Format.JSON,
                "https://parliament.mn/");
        put(
                map,
                ListSource.KG_JOGORKU_KENESH,
                "Jogorku Kenesh of the Kyrgyz Republic",
                "KG",
                Format.JSON,
                "https://kenesh.kg/");
        put(
                map,
                ListSource.UZ_SENATE,
                "Senate of the Oliy Majlis of the Republic of Uzbekistan",
                "UZ",
                Format.JSON,
                "https://senat.uz/");
        put(
                map,
                ListSource.AL_KUVENDI,
                "Kuvendi i Shqipërisë",
                "AL",
                Format.JSON,
                "https://www.parlament.al/");
        put(
                map,
                ListSource.ME_SKUPSTINA,
                "Skupština Crne Gore",
                "ME",
                Format.JSON,
                "https://www.skupstina.me/");
        put(
                map,
                ListSource.UZ_LEGISLATIVE_CHAMBER,
                "Oliy Majlis Qonunchilik palatasi",
                "UZ",
                Format.JSON,
                "https://parliament.gov.uz/");
        put(
                map,
                ListSource.BT_NATIONAL_COUNCIL,
                "Parliament of Bhutan (National Council)",
                "BT",
                Format.JSON,
                "https://parliament.gov.bt/");
        put(
                map,
                ListSource.MG_NATIONAL_ASSEMBLY,
                "Assemblée Nationale de Madagascar",
                "MG",
                Format.JSON,
                "https://assemblee-nationale.mg/");
        put(
                map,
                ListSource.CD_NATIONAL_ASSEMBLY,
                "Assemblée Nationale (DR Congo)",
                "CD",
                Format.JSON,
                "https://assembleenationale.cd/");
        put(
                map,
                ListSource.MA_HOUSE_OF_REPRESENTATIVES,
                "data.gov.ma (Chambre des Représentants)",
                "MA",
                Format.XLSX,
                "https://data.gov.ma/data/fr/dataset/cc2ed3f0-218b-4cd7-99ce-7f0d99cd5aff");
        put(
                map,
                ListSource.AU_VIC_PARLIAMENT,
                "Parliament of Victoria",
                "AU",
                Format.JSON,
                "https://www.parliament.vic.gov.au/members/");
        put(
                map,
                ListSource.PE_CONGRESO,
                "Congreso de la República del Perú",
                "PE",
                Format.HTML,
                "https://www3.congreso.gob.pe/pagina/congresistas");
        put(
                map,
                ListSource.PK_SENATE,
                "Senate of Pakistan",
                "PK",
                Format.HTML,
                "https://senate.gov.pk/en/current_members.php");
        put(
                map,
                ListSource.NI_ASAMBLEA_NACIONAL,
                "Asamblea Nacional de Nicaragua",
                "NI",
                Format.HTML,
                "https://www.asamblea.gob.ni/");
        put(
                map,
                ListSource.BJ_NATIONAL_ASSEMBLY,
                "Assemblée Nationale du Bénin",
                "BJ",
                Format.HTML,
                "https://assemblee-nationale.bj/");
        put(
                map,
                ListSource.SR_NATIONAL_ASSEMBLY,
                "De Nationale Assemblée",
                "SR",
                Format.HTML,
                "https://www.dna.sr/politiek-college/leden-2025-2030/");
        put(
                map,
                ListSource.KI_MANEABA,
                "Maneaba ni Maungatabu of the Republic of Kiribati",
                "KI",
                Format.HTML,
                "https://www.parliament.gov.ki/index.php/members/current-members");
        put(
                map,
                ListSource.TN_CNRD,
                "المجلس الوطني للجهات والأقاليم (National Council of Regions and Districts)",
                "TN",
                Format.HTML,
                "https://www.cnrd.tn/");
        put(
                map,
                ListSource.HK_LEGCO,
                "Legislative Council of the Hong Kong Special Administrative Region",
                "HK",
                Format.JSON,
                "https://www.legco.gov.hk/");
        put(
                map,
                ListSource.AU_NSW_PARLIAMENT,
                "Parliament of New South Wales",
                "AU",
                Format.JSON,
                "https://www.parliament.nsw.gov.au/members-and-electorates/members-and-ministers/all-members");
        put(
                map,
                ListSource.AU_SA_PARLIAMENT,
                "Parliament of South Australia",
                "AU",
                Format.JSON,
                "https://www.parliament.sa.gov.au/en/Members/Member-Details");
        put(
                map,
                ListSource.AU_ACT_ASSEMBLY,
                "Legislative Assembly for the Australian Capital Territory",
                "AU",
                Format.HTML,
                "https://www.parliament.act.gov.au/members/current");
        put(
                map,
                ListSource.AU_NT_ASSEMBLY,
                "Legislative Assembly of the Northern Territory",
                "AU",
                Format.HTML,
                "https://parliament.nt.gov.au/members/by-name");
        put(
                map,
                ListSource.AU_TAS_PARLIAMENT,
                "Parliament of Tasmania",
                "AU",
                Format.HTML,
                "https://www.parliament.tas.gov.au/house-of-assembly/currentmembers");
        put(
                map,
                ListSource.AU_WA_PARLIAMENT,
                "Parliament of Western Australia",
                "AU",
                Format.HTML,
                "https://www.parliament.wa.gov.au/parliament/memblist.nsf/WAllMembers");
        put(
                map,
                ListSource.SG_PARLIAMENT,
                "Parliament of Singapore",
                "SG",
                Format.HTML,
                "https://www.parliament.gov.sg/mps/list-of-current-mps");
        put(
                map,
                ListSource.SG_TERRORISTS,
                "Attorney-General's Chambers of Singapore (Singapore Statutes Online)",
                "SG",
                Format.HTML,
                "https://sso.agc.gov.sg/Act/TSFA2002?ProvIds=Sc1-");
        put(
                map,
                ListSource.MY_PARLIAMENT,
                "Parliament of Malaysia",
                "MY",
                Format.HTML,
                "https://www.parlimen.gov.my/ahli-dewan.html?uweb=dr&lang=en");
        put(
                map,
                ListSource.NP_PARLIAMENT,
                "House of Representatives of Nepal",
                "NP",
                Format.JSON,
                "https://hr.parliament.gov.np/en/members");
        put(
                map,
                ListSource.PK_NATIONAL_ASSEMBLY,
                "National Assembly of Pakistan",
                "PK",
                Format.HTML,
                "https://www.na.gov.pk/en/all-members.php");
        put(
                map,
                ListSource.BD_PARLIAMENT,
                "Parliament of Bangladesh",
                "BD",
                Format.HTML,
                "https://www.parliament.gov.bd/members/list-of-members");
        put(
                map,
                ListSource.TO_LEGISLATIVE_ASSEMBLY,
                "Legislative Assembly of Tonga",
                "TO",
                Format.HTML,
                "https://parliament.gov.to/en/members/peoples-representatives-1");
        put(
                map,
                ListSource.MH_NITIJELA,
                "Nitijela of the Republic of the Marshall Islands",
                "MH",
                Format.HTML,
                "https://www.rmiparliament.org/cms/members.html");
        put(
                map,
                ListSource.TN_ARP,
                "مجلس نواب الشعب (Assembly of the Representatives of the People)",
                "TN",
                Format.HTML,
                "https://www.arp.tn/");
        put(
                map,
                ListSource.BH_NUWAB,
                "Council of Representatives of the Kingdom of Bahrain",
                "BH",
                Format.HTML,
                "https://www.nuwab.bh/en/members-of-parliament/");
        put(
                map,
                ListSource.TZ_BUNGE,
                "Bunge la Tanzania (National Assembly of Tanzania)",
                "TZ",
                Format.HTML,
                "https://polis.bunge.go.tz/members");
        put(
                map,
                ListSource.ZW_PARLIAMENT,
                "Parliament of Zimbabwe",
                "ZW",
                Format.JSON,
                "https://e-portal.parlzim.gov.zw/");
        put(
                map,
                ListSource.ZM_NATIONAL_ASSEMBLY,
                "National Assembly of Zambia",
                "ZM",
                Format.HTML,
                "https://www.parliament.gov.zm/members-of-parliament");
        put(
                map,
                ListSource.PS_TERRORISTS,
                "لجنة تنفيذ قرارات مجلس الامن الدولي (Committee for the Implementation of UN Security Council Resolutions)",
                "PS",
                Format.XLSX,
                "https://sanction.pgp.ps/ar/SanctionFiles_arb");
        put(
                map,
                ListSource.SA_SHURA,
                "Shura Council of the Kingdom of Saudi Arabia",
                "SA",
                Format.HTML,
                "https://www.shura.gov.sa/wps/wcm/connect/shuraen/internet/cv/");
        put(
                map,
                ListSource.AE_CABINET,
                "Ministry of Cabinet Affairs, United Arab Emirates",
                "AE",
                Format.HTML,
                "https://uaecabinet.ae/en/cabinet-members");
        put(
                map,
                ListSource.DZ_COUNCIL_NATION,
                "مجلس الأمة (Council of the Nation)",
                "DZ",
                Format.HTML,
                "https://www.majliselouma.dz/ara/members");
        put(
                map,
                ListSource.CH_FINMA_RULINGS,
                "Swiss Financial Market Supervisory Authority (FINMA)",
                "CH",
                Format.JSON,
                "https://www.finma.ch/en/enforcement/enforcement-tools/publication-of-final-rulings/");
        put(
                map,
                ListSource.EU_EDES,
                "European Commission (EDES)",
                "EU",
                Format.JSON,
                "https://ec.europa.eu/edes/index#!/cases");
        put(
                map,
                ListSource.EU_COR_MEMBERS,
                "European Committee of the Regions",
                "EU",
                Format.HTML,
                "https://www.cor.europa.eu/en/members/members-list");
        put(
                map,
                ListSource.DE_BFV_BANNED_ORGS,
                "Bundesamt für Verfassungsschutz (BfV)",
                "DE",
                Format.HTML,
                "https://www.verfassungsschutz.de/DE/themen/auslandsbezogener-extremismus-terrorismus/verbotene-organisationen/verbotene-organisationen_artikel.html");
        put(
                map,
                ListSource.MC_CONSEIL_NATIONAL,
                "Conseil National de Monaco",
                "MC",
                Format.HTML,
                "https://www.conseil-national.mc/elus-et-commissions/les-elus/");
        put(
                map,
                ListSource.MD_PROCUREMENT_BAN,
                "Agenția Achiziții Publice (Public Procurement Agency), Republic of Moldova",
                "MD",
                Format.HTML,
                "https://tender.gov.md/ro/lista-de-interdictie");
        put(
                map,
                ListSource.KZ_KURULTAI,
                "Kurultai of the Republic of Kazakhstan",
                "KZ",
                Format.JSON,
                "https://quryltai.kz/en/composition-n-structure/deputies");
        put(
                map,
                ListSource.BO_SENADO,
                "Cámara de Senadores del Estado Plurinacional de Bolivia",
                "BO",
                Format.JSON,
                "https://senado.gob.bo/");
        put(
                map,
                ListSource.PA_ASAMBLEA,
                "Asamblea Nacional de Panamá",
                "PA",
                Format.JSON,
                "https://www.asamblea.gob.pa/Page/diputados");
        put(
                map,
                ListSource.UY_PARLAMENTO,
                "Parlamento del Uruguay",
                "UY",
                Format.HTML,
                "https://parlamento.gub.uy/legisladores/ejercicio");
        put(
                map,
                ListSource.US_TN_TERMINATED_PROVIDERS,
                "Tennessee Division of TennCare",
                "US",
                Format.JSON,
                "https://www.tn.gov/tenncare/fraud-and-abuse/program-integrity.html");
        put(
                map,
                ListSource.US_ORI_ADMIN_ACTIONS,
                "U.S. Department of Health and Human Services, Office of Research Integrity",
                "US",
                Format.HTML,
                "https://ori.hhs.gov/ORI_PHS_alert.html");
        put(
                map,
                ListSource.US_FDIC_FAILED_BANKS,
                "Federal Deposit Insurance Corporation",
                "US",
                Format.CSV,
                "https://www.fdic.gov/bank-failures/failed-bank-list");
        put(
                map,
                ListSource.US_STATE_SENIOR_OFFICIALS,
                "U.S. Department of State",
                "US",
                Format.HTML,
                "https://www.state.gov/biographies-list/");
        put(
                map,
                ListSource.US_DEA_FUGITIVES,
                "U.S. Drug Enforcement Administration",
                "US",
                Format.HTML,
                "https://www.dea.gov/fugitives/all");
        put(
                map,
                ListSource.US_CO_MEDICAID_TERMINATIONS,
                "Colorado Department of Health Care Policy and Financing",
                "US",
                Format.XLSX,
                "https://hcpf.colorado.gov/provider-termination");
        put(
                map,
                ListSource.US_KS_MEDICAID_TERMINATIONS,
                "Kansas Department of Health and Environment",
                "US",
                Format.XLSX,
                "https://www.kdhe.ks.gov/172/Medicaid");
        put(
                map,
                ListSource.US_MA_MASSHEALTH_EXCLUSIONS,
                "Massachusetts Executive Office of Health and Human Services (MassHealth)",
                "US",
                Format.XLSX,
                "https://www.mass.gov/info-details/learn-about-suspended-or-excluded-masshealth-providers");
        put(
                map,
                ListSource.US_OH_MEDICAID_EXCLUSIONS,
                "Ohio Department of Medicaid",
                "US",
                Format.XLSX,
                "https://medicaid.ohio.gov/resources-for-providers/enrollment-and-support/provider-enrollment/provider-exclusion-and-suspension-list");
        put(
                map,
                ListSource.US_SEC_LITIGATION,
                "U.S. Securities and Exchange Commission",
                "US",
                Format.HTML,
                "https://www.sec.gov/enforcement-litigation/litigation-releases");
        put(
                map,
                ListSource.PL_SENATE,
                "Senate of the Republic of Poland",
                "PL",
                Format.HTML,
                "https://www.senat.gov.pl/en/senators/lista-senatorow/");
        put(
                map,
                ListSource.NL_SENATE,
                "Eerste Kamer der Staten-Generaal",
                "NL",
                Format.HTML,
                "https://www.eerstekamer.nl/alle_leden");
        put(
                map,
                ListSource.DE_BUNDESRAT,
                "Bundesrat",
                "DE",
                Format.HTML,
                "https://www.bundesrat.de/DE/bundesrat/mitglieder/mitglieder-node.html");
        put(
                map,
                ListSource.LI_LANDTAG,
                "Landtag des Fürstentum Liechtensteins",
                "LI",
                Format.HTML,
                "https://www.landtag.li/abgeordnete");
        put(
                map,
                ListSource.SM_CONSIGLIO_GRANDE_E_GENERALE,
                "Consiglio Grande e Generale",
                "SM",
                Format.HTML,
                "https://www.consigliograndeegenerale.sm/on-line/home/composizione/elenco-consiglieri.html");
        put(
                map,
                ListSource.AD_CONSELL_GENERAL,
                "Consell General d'Andorra",
                "AD",
                Format.HTML,
                "https://www.consellgeneral.ad/ca/composicio-actual/consellers-generals");
        put(
                map,
                ListSource.BY_COUNCIL_OF_THE_REPUBLIC,
                "Council of the Republic of the National Assembly of the Republic of Belarus",
                "BY",
                Format.HTML,
                "https://sovrep.gov.by/en/senators-en/");
        put(
                map,
                ListSource.RU_FEDERATION_COUNCIL,
                "Federation Council of the Federal Assembly of the Russian Federation",
                "RU",
                Format.HTML,
                "http://council.gov.ru/en/structure/members/");
        put(
                map,
                ListSource.AZ_MILLI_MAJLIS,
                "Milli Məclis of Azerbaijan",
                "AZ",
                Format.HTML,
                "https://meclis.gov.az/");
        put(
                map,
                ListSource.TM_MEJLIS,
                "Mejlis of Turkmenistan",
                "TM",
                Format.HTML,
                "https://mejlis.gov.tm/");
        put(
                map,
                ListSource.TJ_MAJLISI_MILLI,
                "Majlisi milli of the Majlisi Olii of the Republic of Tajikistan",
                "TJ",
                Format.HTML,
                "https://majmilli.tj/");
        put(
                map,
                ListSource.RW_PARLIAMENT,
                "Parliament of Rwanda",
                "RW",
                Format.HTML,
                "https://www.parliament.gov.rw/parliament/members");
        put(
                map,
                ListSource.GH_PARLIAMENT,
                "Parliament of Ghana",
                "GH",
                Format.HTML,
                "https://www.parliament.gh/members");
        put(
                map,
                ListSource.LK_PARLIAMENT,
                "Parliament of Sri Lanka",
                "LK",
                Format.HTML,
                "https://www.parliament.lk/en/members-of-parliament/mp-listing");
        put(
                map,
                ListSource.TT_PARLIAMENT,
                "Parliament of the Republic of Trinidad and Tobago",
                "TT",
                Format.HTML,
                "https://www.ttparliament.org/members/find-members/");
        put(
                map,
                ListSource.CI_SENATE,
                "Sénat de Côte d'Ivoire",
                "CI",
                Format.HTML,
                "https://www.senat.ci/les-senateurs");
        put(
                map,
                ListSource.TD_SENATE,
                "Sénat de la République du Tchad",
                "TD",
                Format.HTML,
                "https://senat.td/index.php/les-senateurs/");
        put(
                map,
                ListSource.TL_PARLAMENTO_NACIONAL,
                "Parlamento Nacional de Timor-Leste",
                "TL",
                Format.HTML,
                "https://www.parlamento.tl/bancadas");
        put(
                map,
                ListSource.SB_NATIONAL_PARLIAMENT,
                "National Parliament of Solomon Islands",
                "SB",
                Format.HTML,
                "https://parliament.gov.sb/members/themembers/");
        put(
                map,
                ListSource.QA_SHURA_COUNCIL,
                "Shura Council of the State of Qatar",
                "QA",
                Format.HTML,
                "https://www.shura.qa/en/Pages/About-Council/President-and-Members");
        put(
                map,
                ListSource.MO_LEGISLATIVE_ASSEMBLY,
                "Assembleia Legislativa da Região Administrativa Especial de Macau",
                "MO",
                Format.HTML,
                "https://www.al.gov.mo/pt/members.html");
        put(
                map,
                ListSource.VU_PARLIAMENT,
                "Parliament of the Republic of Vanuatu",
                "VU",
                Format.HTML,
                "https://parliament.gov.vu/legislatures");
        put(
                map,
                ListSource.CM_NATIONAL_ASSEMBLY,
                "National Assembly of Cameroon",
                "CM",
                Format.HTML,
                "https://www.assnat.cm/index.php/en/members/10th-legislative");
        put(
                map,
                ListSource.GG_DISQUALIFIED_DIRECTORS,
                "Guernsey Registry",
                "GG",
                Format.HTML,
                "https://www.guernseyregistry.com/article/4036/Disqualified-Directors");
        put(
                map,
                ListSource.HK_ICAC_WANTED,
                "Independent Commission Against Corruption (ICAC), Hong Kong",
                "HK",
                Format.HTML,
                "https://www.icac.org.hk/en/rc/wanted/index.html");
        put(
                map,
                ListSource.UK_NCA_MOST_WANTED,
                "National Crime Agency (NCA)",
                "GB",
                Format.HTML,
                "https://www.nationalcrimeagency.gov.uk/most-wanted");
        put(
                map,
                ListSource.US_SECRET_SERVICE_WANTED,
                "U.S. Secret Service",
                "US",
                Format.HTML,
                "https://www.secretservice.gov/investigations/mostwanted");
        put(
                map,
                ListSource.US_ICE_MOST_WANTED,
                "U.S. Immigration and Customs Enforcement (ICE)",
                "US",
                Format.HTML,
                "https://www.ice.gov/most-wanted");
        put(
                map,
                ListSource.US_FINCEN_ENFORCEMENT,
                "Financial Crimes Enforcement Network (FinCEN)",
                "US",
                Format.HTML,
                "https://www.fincen.gov/news/enforcement-actions");
        put(
                map,
                ListSource.LU_CSSF_SANCTIONS,
                "Commission de Surveillance du Secteur Financier (CSSF)",
                "LU",
                Format.HTML,
                "https://www.cssf.lu/fr/publications-donnees/?content_type=1387%2C623%2C625");
        put(
                map,
                ListSource.US_CFTC_ENFORCEMENT,
                "U.S. Commodity Futures Trading Commission (CFTC)",
                "US",
                Format.HTML,
                "https://www.cftc.gov/LawRegulation/EnforcementActions/index.htm");
        put(
                map,
                ListSource.YE_HOUSE_OF_REPRESENTATIVES,
                "House of Representatives of Yemen (مجلس النواب)",
                "YE",
                Format.JSON,
                "https://parliament-ye.com/");
        put(
                map,
                ListSource.HK_PRINCIPAL_OFFICIALS,
                "GovHK",
                "HK",
                Format.HTML,
                "https://www.gov.hk/en/about/govdirectory/po/index.htm");
        put(
                map,
                ListSource.UK_INVESTMENT_BANS,
                "Foreign, Commonwealth & Development Office and Office of Financial Sanctions Implementation",
                "GB",
                Format.HTML,
                "https://www.gov.uk/guidance/russia-list-of-persons-named-in-relation-to-financial-and-investment-restrictions");
        put(
                map,
                ListSource.LI_POSTING_VIOLATIONS,
                "Amt für Volkswirtschaft (Office of Economic Affairs), Liechtenstein",
                "LI",
                Format.PDF,
                "https://www.llv.li/serviceportal2/amtsstellen/amt-fuer-volkswirtschaft/wirtschaft/entsendegesetz/uebertretungen.pdf");
        put(
                map,
                ListSource.BE_FLEMISH_PARLIAMENT,
                "Vlaams Parlement",
                "BE",
                Format.XML,
                "http://ws.vlpar.be/e/opendata/vv/huidige/perkieskring");
        put(
                map,
                ListSource.SO_SENATE,
                "Aqalka Sare ee Baarlamaanka Federaalka Soomaaliya (Upper House of the Federal Parliament of Somalia)",
                "SO",
                Format.HTML,
                "https://senate.gov.so/the-senators/");
        put(
                map,
                ListSource.BF_LEGISLATIVE_ASSEMBLY,
                "Assemblée législative du peuple du Burkina Faso",
                "BF",
                Format.HTML,
                "https://www.assembleenationale.bf/depute/depute");
        put(
                map,
                ListSource.AZ_DOMESTIC_SANCTIONS,
                "State Security Service of the Republic of Azerbaijan (Targeted Financial Sanctions)",
                "AZ",
                Format.XML,
                "https://hms.gov.az/en/olkedaxili-siyahi");
        put(
                map,
                ListSource.CZ_NATIONAL_SANCTIONS,
                "Ministry of Foreign Affairs of the Czech Republic",
                "CZ",
                Format.CSV,
                "https://mzv.gov.cz/jnp/cz/o_ministerstvu/otevrena_data/index_5.html");
        put(
                map,
                ListSource.HK_CEDB_SANCTIONS,
                "Commerce and Economic Development Bureau (CEDB), Hong Kong",
                "HK",
                Format.XML,
                "https://data.gov.hk/en-data/dataset/hk-cedb-cedb_hq-tfslists");
        put(
                map,
                ListSource.US_BIS_REQUESTERS,
                "U.S. Department of Commerce, Bureau of Industry and Security",
                "US",
                Format.CSV,
                "https://www.bis.gov/about-bis/bis-leadership-and-offices/OAC");
        put(
                map,
                ListSource.DK_PEP_LIST,
                "Finanstilsynet (Danish Financial Supervisory Authority)",
                "DK",
                Format.XLSX,
                "https://www.finanstilsynet.dk/lovgivning/pep-listen");
        put(
                map,
                ListSource.LT_SOE_MANAGERS,
                "Valdymo koordinavimo centras (Governance Coordination Centre)",
                "LT",
                Format.XLSX,
                "https://governance.lt/apie-imones/atviri-duomenys/");
        put(
                map,
                ListSource.LU_MAYORS_ALDERMEN,
                "Ministère des Affaires intérieures (Luxembourg)",
                "LU",
                Format.CSV,
                "https://data.public.lu/en/datasets/college-des-bourgmestre-et-echevins-depuis-les-elections-communales-2023/");
        put(
                map,
                ListSource.GA_SENATE,
                "Sénat de la République Gabonaise",
                "GA",
                Format.JSON,
                "https://senat.ga/");
        put(
                map,
                ListSource.GA_NATIONAL_ASSEMBLY,
                "Assemblée Nationale du Gabon",
                "GA",
                Format.JSON,
                "https://www.assemblee-nationale.ga/");
        put(
                map,
                ListSource.CM_SENATE,
                "Sénat du Cameroun",
                "CM",
                Format.HTML,
                "https://senat.cm/?page_id=869");
        put(
                map,
                ListSource.KY_GRAND_COURT_JUDGES,
                "Cayman Islands Law Courts (Judicial Administration)",
                "KY",
                Format.HTML,
                "https://judicial.ky/grand-court-judges/");
        put(
                map,
                ListSource.KE_HIGH_COURT_JUDGES,
                "The Judiciary of Kenya",
                "KE",
                Format.HTML,
                "https://judiciary.go.ke/high-court-judges/");
        put(
                map,
                ListSource.US_SC_MEDICAID_EXCLUSIONS,
                "South Carolina Department of Health and Human Services (SCDHHS)",
                "US",
                Format.XLSX,
                "https://www.scdhhs.gov/fraud");
        put(
                map,
                ListSource.US_ND_MEDICAID_EXCLUSIONS,
                "North Dakota Health and Human Services",
                "US",
                Format.XLSX,
                "https://www.hhs.nd.gov/healthcare/medicaid/provider/compliance/fraud-and-abuse");
        put(
                map,
                ListSource.US_IN_MEDICAID_TERMINATIONS,
                "Indiana Family and Social Services Administration, Office of Medicaid Policy and Planning (OMPP)",
                "US",
                Format.XLSX,
                "https://www.in.gov/fssa/ompp/provider-information/termination-of-provider-participation-in-medicaid-and-chip/");
        put(
                map,
                ListSource.US_WY_MEDICAID_EXCLUSIONS,
                "Wyoming Department of Health",
                "US",
                Format.PDF,
                "https://health.wyo.gov/healthcarefin/medicaid/");
        put(
                map,
                ListSource.RU_STATE_DUMA,
                "State Duma of the Federal Assembly of the Russian Federation",
                "RU",
                Format.JSON,
                "http://duma.gov.ru/duma/deputies/");
        put(
                map,
                ListSource.ID_DPD,
                "Dewan Perwakilan Daerah Republik Indonesia",
                "ID",
                Format.JSON,
                "https://www.dpd.go.id/");
        put(
                map,
                ListSource.SN_NATIONAL_ASSEMBLY,
                "Vie publique Sénégal",
                "SN",
                Format.JSON,
                "https://www.vie-publique.sn/assemblee-nationale/deputes");
        put(
                map,
                ListSource.FM_CONGRESS,
                "Congress of the Federated States of Micronesia",
                "FM",
                Format.JSON,
                "https://www.cfsm.gov.fm/24th-congress-members/");
        put(
                map,
                ListSource.CI_NATIONAL_ASSEMBLY,
                "Assemblée nationale de Côte d'Ivoire",
                "CI",
                Format.PDF,
                "https://www.assnat.ci/");
        put(
                map,
                ListSource.KE_COURT_OF_APPEAL_JUDGES,
                "The Judiciary of Kenya",
                "KE",
                Format.HTML,
                "https://judiciary.go.ke/court-of-appeal-judges/");
        put(
                map,
                ListSource.KE_ENVIRONMENT_LAND_COURT_JUDGES,
                "The Judiciary of Kenya",
                "KE",
                Format.HTML,
                "https://judiciary.go.ke/environment-and-land-court-judges/");
        put(
                map,
                ListSource.KE_EMPLOYMENT_LABOUR_COURT_JUDGES,
                "The Judiciary of Kenya",
                "KE",
                Format.HTML,
                "https://judiciary.go.ke/employment-and-labour-relations-court-judges/");
        put(
                map,
                ListSource.KY_COURT_OF_APPEAL_JUDGES,
                "Cayman Islands Law Courts (Judicial Administration)",
                "KY",
                Format.HTML,
                "https://judicial.ky/court-of-appeal-judges/");
        put(
                map,
                ListSource.KY_MAGISTRATES,
                "Cayman Islands Law Courts (Judicial Administration)",
                "KY",
                Format.HTML,
                "https://judicial.ky/magistrates/");
        put(
                map,
                ListSource.CA_FOREIGN_HEADS_OF_MISSION,
                "Global Affairs Canada (Office of Protocol of Canada)",
                "CA",
                Format.HTML,
                "https://w05.international.gc.ca/protocol-protocole/Heads-Chefs.aspx");
        put(
                map,
                ListSource.CN_NPC_DEPUTIES,
                "National People's Congress of the People's Republic of China (中国人大网)",
                "CN",
                Format.HTML,
                "http://www.npc.gov.cn/npc/c191/dbmd/dbmd14/");
        put(
                map,
                ListSource.LT_ILLEGAL_GAMBLING,
                "Lošimų priežiūros tarnyba (Gambling Supervisory Authority under the Ministry of Finance)",
                "LT",
                Format.HTML,
                "https://blokuojama.lpt.lt/nelegalios-losimu-veiklos-vykdytoju-sarasas/");
        put(
                map,
                ListSource.US_NE_MEDICAID_EXCLUSIONS,
                "Nebraska Department of Health and Human Services",
                "US",
                Format.PDF,
                "https://dhhs.ne.gov/Documents/Medicaid%20Excluded%20Providers.pdf");
        put(
                map,
                ListSource.US_DE_SANCTIONED_PROVIDERS,
                "Delaware Department of Health and Social Services (Delaware Medical Assistance Program)",
                "US",
                Format.PDF,
                "https://medicaidpublications.dhss.delaware.gov/");
        return Collections.unmodifiableMap(map);
    }

    private static void put(
            Map<ListSource, SourceInfo> map,
            ListSource source,
            String authority,
            String jurisdiction,
            Format format,
            String homepage) {
        map.put(
                source,
                new SourceInfo(
                        source,
                        authority,
                        jurisdiction,
                        format,
                        URI.create(homepage),
                        description(source),
                        reuse(source)));
    }

    private static Reuse open(String licence, String terms, String attribution) {
        return new Reuse(ReuseStatus.OPEN, licence, URI.create(terms), attribution);
    }

    private static Reuse usGovernment(String agency) {
        return open(
                "Public domain (work of the U.S. federal government, 17 U.S.C. 105)",
                "https://www.usa.gov/government-copyright",
                "Source: " + agency + ".");
    }

    private static Reuse euCommission() {
        return open(
                "CC BY 4.0 (Commission Decision 2011/833/EU)",
                "https://commission.europa.eu/legal-notice_en",
                "© European Union. Source: European Commission, Financial Sanctions Files.");
    }

    private static Reuse unclear() {
        return new Reuse(ReuseStatus.UNCLEAR, "", null, "");
    }

    private static Reuse restricted(String terms) {
        return new Reuse(ReuseStatus.RESTRICTED, "", URI.create(terms), "");
    }

    /**
     * What each publisher's terms allow for republishing its list, as read on 2026-11-30. Only
     * {@link ReuseStatus#OPEN open} lists go into the bulk download files; a list whose terms are
     * missing or unclear stays out until they are confirmed. The switch has no default, so a new
     * list does not compile without its terms being looked up.
     */
    private static Reuse reuse(ListSource source) {
        return switch (source) {
            case OFAC_SDN, OFAC_NONSDN ->
                    usGovernment(
                            "U.S. Department of the Treasury, Office of Foreign Assets Control");
            case US_TRADE_CSL -> usGovernment("U.S. International Trade Administration");
            case US_BIS_ENTITY, US_BIS_MEU ->
                    usGovernment("U.S. Department of Commerce, Bureau of Industry and Security");
            case US_FBI_WANTED -> usGovernment("U.S. Federal Bureau of Investigation");
            case US_HHS_LEIE ->
                    usGovernment(
                            "U.S. Department of Health and Human Services, Office of Inspector"
                                    + " General, LEIE");
            case EU_CONSOLIDATED, EU_TRAVEL_BANS -> euCommission();
            case EU_JOURNAL ->
                    open(
                            "CC BY 4.0 (Commission Decision 2011/833/EU)",
                            "https://eur-lex.europa.eu/content/legal-notice/legal-notice.html",
                            "© European Union, https://eur-lex.europa.eu.");
            case UK_HMT ->
                    open(
                            "Open Government Licence v3.0",
                            "https://www.nationalarchives.gov.uk/doc/open-government-licence/version/3/",
                            "Contains public sector information licensed under the Open Government"
                                    + " Licence v3.0. Source: FCDO, UK Sanctions List.");
            case AU_DFAT ->
                    open(
                            "CC BY 4.0",
                            "https://www.dfat.gov.au/about-us/about-this-website/copyright",
                            "Source: Department of Foreign Affairs and Trade website"
                                    + " www.dfat.gov.au, CC BY 4.0.");
            case NZ_RUSSIA ->
                    open(
                            "CC BY 4.0",
                            "https://www.mfat.govt.nz/en/copyright",
                            "Source: Ministry of Foreign Affairs and Trade (New Zealand), Crown"
                                    + " copyright, CC BY 4.0.");
            case JP_MOF ->
                    open(
                            "Public Data License 1.0 (compatible with CC BY 4.0)",
                            "https://www.mof.go.jp/english/about_mof/notice/index.html",
                            "Source: Ministry of Finance, Japan.");
            case FR_TRESOR ->
                    open(
                            "Licence Ouverte / Open Licence 2.0",
                            "https://www.data.gouv.fr/datasets/registre-national-des-gels",
                            "Source: Direction générale du Trésor, Registre national des gels.");
            case NL_TERRORISM ->
                    open(
                            "CC0 1.0",
                            "https://www.government.nl/copyright",
                            "Source: Government of the Netherlands, national terrorism list. The"
                                    + " government does not endorse this publication.");
            case PL_MSWIA ->
                    open(
                            "CC BY-SA 4.0",
                            "https://www.gov.pl/web/gov/wykorzystaj-informacje-sektora-publicznego2",
                            "Source: Ministry of the Interior and Administration (MSWiA), gov.pl,"
                                    + " CC BY-SA 4.0.");
            case AR_REPET ->
                    open(
                            "CC BY 4.0",
                            "https://www.argentina.gob.ar/terminos-y-condiciones",
                            "Source: Ministerio de Justicia, RePET, CC BY 4.0.");
            case PL_GIIF ->
                    open(
                            "CC BY-SA 4.0",
                            "https://www.gov.pl/web/gov/wykorzystaj-informacje-sektora-publicznego2",
                            "Source: Ministry of Finance (GIIF), gov.pl, CC BY-SA 4.0.");
            case UK_PROSCRIBED ->
                    open(
                            "Open Government Licence v3.0",
                            "https://www.nationalarchives.gov.uk/doc/open-government-licence/version/3/",
                            "Contains public sector information licensed under the Open Government"
                                    + " Licence v3.0. Source: Terrorism Act 2000, Schedule 2, legislation.gov.uk.");
            case AU_LISTED_TERRORISTS -> unclear();
            case NZ_DESIGNATED_TERRORISTS -> unclear();
            case BR_CEIS -> unclear();
            case UK_DISQUALIFIED_DIRECTORS ->
                    open(
                            "Public register, no reuse conditions",
                            "https://www.gov.uk/guidance/companies-house-data-products",
                            "Contains information from the Companies House register.");
            case CZ_TERRORISTS ->
                    open(
                            "Official work, not protected by copyright (Czech Copyright Act, s. 3)",
                            "https://www.e-sbirka.cz/sb/2000/121",
                            "Source: Government Regulation 210/2008 Coll., e-Sbírka.");
            case US_SAM_EXCLUSIONS -> usGovernment("U.S. General Services Administration");
            case US_STATE_FTO -> usGovernment("U.S. Department of State");
            case US_STATE_TEL -> usGovernment("U.S. Department of State");
            case JP_METI_EUL -> unclear();
            case BR_CNEP -> unclear();
            case BR_TCU_INIDONEOS -> unclear();
            case BR_TCU_INABILITADOS -> unclear();
            case EU_ESMA_SANCTIONS -> unclear();
            case EU_ESMA_SUSPENSIONS -> unclear();
            case UA_GUR -> unclear();
            case IDB_SANCTIONS ->
                    open(
                            "CC BY 4.0",
                            "https://data.iadb.org/dataset/dataset-of-sanctioned-firms-and-individuals",
                            "Inter-American Development Bank, Dataset of Sanctioned firms and"
                                    + " individuals, IDB Open Data, CC BY 4.0,"
                                    + " https://doi.org/10.60966/7pfpgt0f");
            case KE_FRC -> unclear();
            case NG_NIGSAC -> unclear();
            case ID_DTTOT -> unclear();
            case TN_CNLCT -> unclear();
            case TH_AMLO -> unclear();
            case AU_SANCTIONED_SPONSORS -> unclear();
            case IN_NSE_DEBARRED -> unclear();
            case CH_FINMA_WARNING -> unclear();
            case TR_SPK_TRADING_BANS -> unclear();
            case PL_POLICE_WANTED -> unclear();
            case UK_PARLIAMENT ->
                    open(
                            "Open Parliament Licence",
                            "https://www.parliament.uk/site-information/copyright-parliament/open-parliament-licence/",
                            "Contains Parliamentary information licensed under the Open Parliament Licence v3.0.");
            case CIA_WORLD_LEADERS -> usGovernment("U.S. Central Intelligence Agency");
            case US_STATE_LEGISLATORS ->
                    open(
                            "CC0 1.0",
                            "https://creativecommons.org/publicdomain/zero/1.0/",
                            "Legislator data from Open States, dedicated to the public domain (CC0).");
            case FR_ELECTED_OFFICIALS ->
                    open(
                            "Licence Ouverte 2.0",
                            "https://www.etalab.gouv.fr/licence-ouverte-open-licence/",
                            "Répertoire national des élus, Ministère de l'Intérieur, Licence Ouverte 2.0.");
            case BR_PEP -> unclear();
            case US_CONGRESS ->
                    open(
                            "CC0 1.0",
                            "https://creativecommons.org/publicdomain/zero/1.0/",
                            "Congress member data from the congress-legislators project, dedicated to the public domain (CC0).");
            case EU_PARLIAMENT -> unclear();
            case US_UFLPA_ENTITY_LIST -> usGovernment("US Department of Homeland Security");
            case DE_BUNDESTAG -> unclear();
            case CA_HOUSE_OF_COMMONS -> unclear();
            case UA_VERKHOVNA_RADA -> unclear();
            case PL_SEJM -> unclear();
            case NO_STORTING -> unclear();
            case LT_SEIMAS ->
                    open(
                            "CC BY 4.0",
                            "https://creativecommons.org/licenses/by/4.0/",
                            "Seimas of the Republic of Lithuania open data (www.lrs.lt), CC BY 4.0.");
            case CH_PARLIAMENT -> unclear();
            case NL_TWEEDE_KAMER -> unclear();
            case BR_CAMARA -> unclear();
            case DK_FOLKETING -> unclear();
            case SE_RIKSDAG -> unclear();
            case IE_OIREACHTAS -> unclear();
            case CL_CAMARA -> unclear();
            case CZ_CHAMBER_OF_DEPUTIES -> unclear();
            case BR_SENADO -> unclear();
            case IS_ALTHINGI -> unclear();
            case TW_LEGISLATIVE_YUAN -> unclear();
            case BE_CHAMBER -> unclear();
            case AR_SENADO -> unclear();
            case JP_SHUGIIN -> unclear();
            case JP_SANGIIN -> unclear();
            case HR_SABOR -> unclear();
            case BG_NATIONAL_ASSEMBLY -> unclear();
            case EE_RIIGIKOGU -> unclear();
            case LU_CHAMBER -> unclear();
            case RO_SENAT -> unclear();
            case NI_ASSEMBLY -> unclear();
            case RS_NATIONAL_ASSEMBLY -> unclear();
            case KE_NATIONAL_ASSEMBLY -> unclear();
            case GB_SCOTTISH_PARLIAMENT -> unclear();
            case KE_SENATE -> unclear();
            case BA_PARLIAMENT -> unclear();
            case IT_SENATO -> unclear();
            case CO_SENADO -> unclear();
            case BO_DIPUTADOS -> unclear();
            case US_FED_ENFORCEMENT ->
                    usGovernment("Board of Governors of the Federal Reserve System");
            case US_OCC_ENFORCEMENT ->
                    usGovernment("U.S. Office of the Comptroller of the Currency");
            case INTERPOL_RED -> unclear();
            case US_PA_MEDICHECK -> unclear();
            case US_AR_MEDICAID_EXCLUSIONS -> unclear();
            case IN_LOK_SABHA -> unclear();
            case US_NY_OMIG_EXCLUSIONS -> unclear();
            case US_KY_MEDICAID_TERMINATIONS -> unclear();
            case US_MD_SANCTIONED_PROVIDERS -> unclear();
            case ADB_SANCTIONS -> unclear();
            case AFDB_DEBARRED -> unclear();
            case BR_BCB_DISQUALIFIED, BR_BCB_PROHIBITED ->
                    open(
                            "Open Data Commons Open Database License (ODbL)",
                            "https://dadosabertos.bcb.gov.br/dataset/processo-administrativo-sancionador---qgi-e-qgp",
                            "Source: Banco Central do Brasil, open data portal, ODbL.");
            case EG_TERRORISTS -> unclear();
            case UA_SFMS -> unclear();
            case NL_MOST_WANTED -> unclear();
            case DE_BKA_WANTED -> unclear();
            case US_SEC_HARMED_INVESTORS -> usGovernment("U.S. Securities and Exchange Commission");
            case US_SEC_PAUSE -> usGovernment("U.S. Securities and Exchange Commission");
            case US_STATE_KLEPTO -> usGovernment("U.S. Department of State");
            case US_STATE_CUBA -> usGovernment("U.S. Department of State");
            case MY_BNM_ALERT -> unclear();
            case SI_BUSINESS_RESTRICTIONS -> unclear();
            case US_MT_MEDICAID_EXCLUSIONS -> unclear();
            case US_VT_MEDICAID_EXCLUSIONS -> unclear();
            case US_WA_MEDICAID_TERMINATIONS -> unclear();
            case US_MO_MEDICAID_SANCTIONS -> unclear();
            case US_MI_MEDICAID_SANCTIONS -> unclear();
            case US_PLUM_BOOK -> usGovernment("U.S. Office of Personnel Management");
            case SI_DZ -> unclear();
            case CY_PARLIAMENT -> unclear();
            case MT_PARLAMENT -> unclear();
            case FI_EDUSKUNTA -> unclear();
            case GR_PARLIAMENT -> unclear();
            case LV_SAEIMA -> unclear();
            case RO_CDEP -> unclear();
            case ES_SENADO -> unclear();
            case ES_CONGRESO -> unclear();
            case PH_SENATE -> unclear();
            case AU_PARLIAMENT -> unclear();
            case NZ_PARLIAMENT ->
                    open(
                            "CC BY 4.0",
                            "https://catalogue.data.govt.nz/dataset/members-of-parliament",
                            "Source: Parliamentary Service (New Zealand), CC BY 4.0.");
            case AR_DIPUTADOS -> unclear();
            case ZA_PARLIAMENT -> unclear();
            case EBRD_INELIGIBLE -> unclear();
            case MY_SC_INVESTOR_ALERT -> unclear();
            case MY_SC_AOB -> unclear();
            case EE_INTERNATIONAL_SANCTIONS -> unclear();
            case US_CBP_WRO -> unclear();
            case PARIS_MOU_BANNED -> restricted("https://parismou.org/banning/");
            case TOKYO_MOU_DETENTION -> unclear();
            case BLACK_SEA_MOU_DETENTION -> unclear();
            case AT_NATIONALRAT -> unclear();
            case TR_TBMM -> unclear();
            case CO_CAMARA -> unclear();
            case CA_SENATE -> unclear();
            case PH_GPPB_BLACKLIST -> unclear();
            case US_DC_EXCLUDED_PARTIES -> unclear();
            case NO_NBIM_EXCLUSIONS -> unclear();
            case PY_CONGRESO -> unclear();
            case HN_CONGRESO -> unclear();
            case MN_STATE_GREAT_KHURAL -> unclear();
            case KG_JOGORKU_KENESH -> unclear();
            case UZ_SENATE -> unclear();
            case AL_KUVENDI -> unclear();
            case ME_SKUPSTINA -> unclear();
            case UZ_LEGISLATIVE_CHAMBER -> unclear();
            case BT_NATIONAL_COUNCIL -> unclear();
            case CD_NATIONAL_ASSEMBLY -> unclear();
            case MA_HOUSE_OF_REPRESENTATIVES -> unclear();
            case AU_VIC_PARLIAMENT -> unclear();
            case PE_CONGRESO -> unclear();
            case PK_SENATE -> unclear();
            case NI_ASAMBLEA_NACIONAL -> unclear();
            case BJ_NATIONAL_ASSEMBLY -> unclear();
            case SR_NATIONAL_ASSEMBLY -> unclear();
            case KI_MANEABA -> unclear();
            case TN_CNRD -> unclear();
            case MG_NATIONAL_ASSEMBLY ->
                    open(
                            "Licence Ouverte / Open Licence 2.0",
                            "https://www.etalab.gouv.fr/licence-ouverte-open-licence/",
                            "Assemblée Nationale de Madagascar, open data export, Licence Ouverte / Open Licence v2.0.");
            case US_FINCEN_SPECIAL_MEASURES ->
                    usGovernment("U.S. Financial Crimes Enforcement Network");
            case US_BIS_ANTIBOYCOTT ->
                    usGovernment("U.S. Department of Commerce, Bureau of Industry and Security");
            case US_FDA_DISQUALIFIED_INVESTIGATORS ->
                    usGovernment("U.S. Food and Drug Administration");
            case HK_LEGCO -> unclear();
            case AU_NSW_PARLIAMENT -> unclear();
            case AU_SA_PARLIAMENT -> unclear();
            case AU_ACT_ASSEMBLY -> unclear();
            case AU_NT_ASSEMBLY -> unclear();
            case AU_TAS_PARLIAMENT -> unclear();
            case AU_WA_PARLIAMENT -> unclear();
            case SG_PARLIAMENT -> unclear();
            case SG_TERRORISTS -> unclear();
            case MY_PARLIAMENT -> unclear();
            case NP_PARLIAMENT -> unclear();
            case PK_NATIONAL_ASSEMBLY -> unclear();
            case BD_PARLIAMENT -> unclear();
            case TO_LEGISLATIVE_ASSEMBLY -> unclear();
            case MH_NITIJELA -> unclear();
            case TN_ARP -> unclear();
            case BH_NUWAB -> unclear();
            case TZ_BUNGE -> unclear();
            case ZW_PARLIAMENT -> unclear();
            case ZM_NATIONAL_ASSEMBLY -> unclear();
            case PS_TERRORISTS -> unclear();
            case SA_SHURA -> unclear();
            case AE_CABINET -> unclear();
            case DZ_COUNCIL_NATION -> unclear();
            case UY_PARLAMENTO -> unclear();
            case PA_ASAMBLEA -> unclear();
            case BO_SENADO -> unclear();
            case KZ_KURULTAI -> unclear();
            case MD_PROCUREMENT_BAN -> unclear();
            case MC_CONSEIL_NATIONAL -> unclear();
            case DE_BFV_BANNED_ORGS -> unclear();
            case EU_COR_MEMBERS -> unclear();
            case EU_EDES -> unclear();
            case CH_FINMA_RULINGS -> unclear();
            case US_TN_TERMINATED_PROVIDERS -> unclear();
            case US_ORI_ADMIN_ACTIONS -> unclear();
            case US_FDIC_FAILED_BANKS -> unclear();
            case US_STATE_SENIOR_OFFICIALS -> unclear();
            case US_DEA_FUGITIVES -> unclear();
            case US_CO_MEDICAID_TERMINATIONS -> unclear();
            case US_KS_MEDICAID_TERMINATIONS -> unclear();
            case US_MA_MASSHEALTH_EXCLUSIONS -> unclear();
            case US_OH_MEDICAID_EXCLUSIONS -> unclear();
            case US_SEC_LITIGATION -> unclear();
            case PL_SENATE -> unclear();
            case NL_SENATE -> unclear();
            case DE_BUNDESRAT -> unclear();
            case LI_LANDTAG -> unclear();
            case SM_CONSIGLIO_GRANDE_E_GENERALE -> unclear();
            case AD_CONSELL_GENERAL -> unclear();
            case BY_COUNCIL_OF_THE_REPUBLIC -> unclear();
            case RU_FEDERATION_COUNCIL -> unclear();
            case AZ_MILLI_MAJLIS -> unclear();
            case TM_MEJLIS -> unclear();
            case TJ_MAJLISI_MILLI -> unclear();
            case RW_PARLIAMENT -> unclear();
            case GH_PARLIAMENT -> unclear();
            case LK_PARLIAMENT -> unclear();
            case TT_PARLIAMENT -> unclear();
            case CI_SENATE -> unclear();
            case TD_SENATE -> unclear();
            case TL_PARLAMENTO_NACIONAL -> unclear();
            case SB_NATIONAL_PARLIAMENT -> unclear();
            case QA_SHURA_COUNCIL -> unclear();
            case MO_LEGISLATIVE_ASSEMBLY -> unclear();
            case VU_PARLIAMENT -> unclear();
            case CM_NATIONAL_ASSEMBLY -> unclear();
            case GG_DISQUALIFIED_DIRECTORS -> unclear();
            case HK_ICAC_WANTED -> unclear();
            case UK_NCA_MOST_WANTED -> unclear();
            case LU_CSSF_SANCTIONS -> unclear();
            case YE_HOUSE_OF_REPRESENTATIVES -> unclear();
            case HK_PRINCIPAL_OFFICIALS -> unclear();
            case LI_POSTING_VIOLATIONS -> unclear();
            case BE_FLEMISH_PARLIAMENT -> unclear();
            case SO_SENATE -> unclear();
            case BF_LEGISLATIVE_ASSEMBLY -> unclear();
            case AZ_DOMESTIC_SANCTIONS -> unclear();
            case CZ_NATIONAL_SANCTIONS -> unclear();
            case HK_CEDB_SANCTIONS -> unclear();
            case DK_PEP_LIST -> unclear();
            case LT_SOE_MANAGERS -> unclear();
            case GA_SENATE -> unclear();
            case GA_NATIONAL_ASSEMBLY -> unclear();
            case CM_SENATE -> unclear();
            case KY_GRAND_COURT_JUDGES -> unclear();
            case KE_HIGH_COURT_JUDGES -> unclear();
            case US_SC_MEDICAID_EXCLUSIONS -> unclear();
            case US_ND_MEDICAID_EXCLUSIONS -> unclear();
            case US_IN_MEDICAID_TERMINATIONS -> unclear();
            case US_WY_MEDICAID_EXCLUSIONS -> unclear();
            case RU_STATE_DUMA -> unclear();
            case ID_DPD -> unclear();
            case SN_NATIONAL_ASSEMBLY -> unclear();
            case FM_CONGRESS -> unclear();
            case CI_NATIONAL_ASSEMBLY -> unclear();
            case KE_COURT_OF_APPEAL_JUDGES -> unclear();
            case KE_ENVIRONMENT_LAND_COURT_JUDGES -> unclear();
            case KE_EMPLOYMENT_LABOUR_COURT_JUDGES -> unclear();
            case KY_COURT_OF_APPEAL_JUDGES -> unclear();
            case KY_MAGISTRATES -> unclear();
            case CA_FOREIGN_HEADS_OF_MISSION -> unclear();
            case CN_NPC_DEPUTIES -> unclear();
            case LT_ILLEGAL_GAMBLING -> unclear();
            case US_NE_MEDICAID_EXCLUSIONS -> unclear();
            case US_DE_SANCTIONED_PROVIDERS -> unclear();
            case LU_MAYORS_ALDERMEN ->
                    open(
                            "CC0 1.0",
                            "https://creativecommons.org/publicdomain/zero/1.0/",
                            "Collège des bourgmestre et échevins, Ministère des Affaires intérieures, data.public.lu, dedicated to the public domain (CC0).");
            case US_BIS_REQUESTERS ->
                    usGovernment("U.S. Department of Commerce, Bureau of Industry and Security");
            case UK_INVESTMENT_BANS ->
                    open(
                            "Open Government Licence v3.0",
                            "https://www.nationalarchives.gov.uk/doc/open-government-licence/version/3/",
                            "Contains public sector information licensed under the Open Government Licence v3.0. Source: FCDO and OFSI, Russia: list of persons named in relation to financial and investment restrictions, GOV.UK.");
            case US_CFTC_ENFORCEMENT -> usGovernment("U.S. Commodity Futures Trading Commission");
            case US_FINCEN_ENFORCEMENT -> usGovernment("U.S. Financial Crimes Enforcement Network");
            case US_ICE_MOST_WANTED -> usGovernment("U.S. Immigration and Customs Enforcement");
            case US_SECRET_SERVICE_WANTED -> usGovernment("U.S. Secret Service");
            case UK_PSC_LINKED ->
                    open(
                            "Public register, no reuse conditions",
                            "https://www.gov.uk/guidance/companies-house-data-products",
                            "Contains information from the Companies House register.");
            case GLEIF_STATE_OWNED, GLEIF_SANCTION_LINKED ->
                    open(
                            "CC0 1.0",
                            "https://www.gleif.org/en/meta/lei-data-terms-of-use",
                            "Source: Global Legal Entity Identifier Foundation (GLEIF). GLEIF does"
                                    + " not endorse this publication.");
            case WIKIDATA_PEP ->
                    open(
                            "CC0 1.0",
                            "https://www.wikidata.org/wiki/Wikidata:Licensing",
                            "Source: Wikidata.");
            case WB_DEBARRED ->
                    restricted(
                            "https://www.worldbank.org/ext/en/legal/terms-conditions/reproduction-and-use");
            case EU_MOST_WANTED -> restricted("https://eumostwanted.eu/legal-notice");
            case MC_FUND_FREEZING ->
                    restricted("https://geldefonds.gouv.mc/en/terms-and-conditions");
            case IN_MHA, IN_MHA_ORG -> restricted("https://www.mha.gov.in/website-policies");
            case EU_SANCTIONS_MAP,
                            UN_CONSOLIDATED,
                            CA_CONSOLIDATED,
                            CH_SECO,
                            BE_FOD,
                            TR_MASAK,
                            IL_WMD_TERROR,
                            MD_TERROR,
                            UA_NSDC,
                            QA_NCTC,
                            ZA_FIC,
                            LV_FIU,
                            TW_SHTC,
                            CA_LISTED_TERRORISTS,
                            SA_PCCT,
                            IQ_AML,
                            LT_ENTRY_BAN,
                            BR_SLAVE_LABOUR,
                            IL_NBCTF_CRYPTO ->
                    unclear();
        };
    }

    /**
     * Describes what a list is and who is on it, for the dashboard's source pages and entity
     * profiles. The switch has no default, so a new list does not compile without a description.
     */
    private static String description(ListSource source) {
        return switch (source) {
            case OFAC_SDN ->
                    "The Specially Designated Nationals and Blocked Persons List of the U.S. "
                            + "Treasury. U.S. persons must block the property of those listed and may not deal "
                            + "with them; it covers country programs such as Russia, Iran and North Korea as "
                            + "well as terrorism, narcotics and cyber programs.";
            case OFAC_NONSDN ->
                    "OFAC's consolidated list of sanctions that are not full blocking: sectoral "
                            + "sanctions on Russian companies, the Chinese military-industrial companies list, "
                            + "foreign sanctions evaders and similar menu-based measures.";
            case US_TRADE_CSL ->
                    "The U.S. government's Consolidated Screening List, which merges the export "
                            + "restriction lists of the Departments of Commerce, State and the Treasury, such "
                            + "as the Entity List, the Denied Persons List and the Nonproliferation Sanctions "
                            + "list, into one file.";
            case US_BIS_ENTITY ->
                    "The Entity List of the U.S. Bureau of Industry and Security: foreign companies, "
                            + "research institutes and people that need a licence to receive items subject to "
                            + "U.S. export controls, usually over national security or weapons proliferation "
                            + "concerns.";
            case US_BIS_MEU ->
                    "The Military End-User List of the U.S. Bureau of Industry and Security: foreign "
                            + "parties judged to be military end users, for whom exports of listed items need a"
                            + " licence.";
            case EU_CONSOLIDATED ->
                    "The European Union's consolidated list of persons, groups and entities subject "
                            + "to financial sanctions, kept by the European Commission. Member states must "
                            + "freeze their funds and economic resources.";
            case EU_SANCTIONS_MAP ->
                    "Listings from the EU Sanctions Map that the consolidated financial sanctions "
                            + "list does not carry, such as people under an EU travel ban only.";
            case EU_TRAVEL_BANS ->
                    "The EU list of people banned from entering or transiting the territory of the "
                            + "member states, published with the EU financial sanctions files.";
            case EU_JOURNAL ->
                    "Sanctions designations as published in the Official Journal of the European "
                            + "Union, the legal acts that put a listing in force.";
            case UN_CONSOLIDATED ->
                    "The United Nations Security Council Consolidated List: every person and entity "
                            + "under a measure of a Security Council sanctions committee, such as the ISIL "
                            + "(Da'esh) and Al-Qaida, Taliban, DPRK and Libya regimes. All UN member states "
                            + "must apply it.";
            case UK_HMT ->
                    "The UK Sanctions List, kept by the Foreign, Commonwealth and Development Office "
                            + "and since 28 January 2026 the only source of UK sanctions designations. It "
                            + "lists everyone designated under UK sanctions regulations, whether for an asset "
                            + "freeze, a travel ban or a ship measure, with the UK's statement of reasons.";
            case CA_CONSOLIDATED ->
                    "Canada's Consolidated Canadian Autonomous Sanctions List, kept by Global Affairs"
                            + " Canada, of people and entities listed under the Special Economic Measures Act "
                            + "and the Justice for Victims of Corrupt Foreign Officials Act.";
            case CH_SECO ->
                    "The Swiss sanctions list kept by the State Secretariat for Economic Affairs "
                            + "(SECO), covering the people, companies and organisations under Swiss sanctions "
                            + "ordinances, most of them adopted from EU and UN measures.";
            case AU_DFAT ->
                    "Australia's Consolidated List kept by the Department of Foreign Affairs and "
                            + "Trade: everyone subject to targeted financial sanctions or travel bans under "
                            + "Australian sanctions laws, UN and autonomous regimes alike.";
            case FR_TRESOR ->
                    "The French national register of asset freezes, kept by the Direction générale du"
                            + " Trésor. It lists everyone whose assets are frozen in France under national, EU "
                            + "and UN measures.";
            case BE_FOD ->
                    "The Belgian Federal Public Service Finance list of financial sanctions, "
                            + "including the national list of persons and entities linked to terrorism.";
            case NZ_RUSSIA ->
                    "New Zealand's sanctions register under the Russia Sanctions Act 2022, kept by "
                            + "the Ministry of Foreign Affairs and Trade: the people, companies and assets "
                            + "sanctioned over Russia's invasion of Ukraine.";
            case JP_MOF ->
                    "Japan's list of people and entities subject to asset freezes under the Foreign "
                            + "Exchange and Foreign Trade Act, published by the Ministry of Finance.";
            case TR_MASAK ->
                    "Türkiye's asset-freezing decisions published by the Financial Crimes "
                            + "Investigation Board (MASAK) under its law on preventing the financing of "
                            + "terrorism, including designations made at the request of other states and "
                            + "Türkiye's own.";
            case PL_MSWIA ->
                    "Poland's national sanctions list kept by the Ministry of the Interior and "
                            + "Administration, of people and companies supporting Russia's aggression against "
                            + "Ukraine.";
            case IL_WMD_TERROR ->
                    "Israel's lists of designated terrorist organisations and terror operatives,"
                            + " published by the National Bureau for Counter Terror Financing.";
            case MD_TERROR ->
                    "Moldova's list of people and entities involved in terrorist activity, kept by "
                            + "the Intelligence and Security Service.";
            case MC_FUND_FREEZING ->
                    "Monaco's national list of people and entities whose funds are frozen, which "
                            + "follows the EU designations and adds national ones.";
            case UA_NSDC ->
                    "Ukraine's sanctions register of the National Security and Defence Council: "
                            + "people and companies sanctioned by presidential decree, most of them over "
                            + "Russia's war against Ukraine.";
            case QA_NCTC ->
                    "Qatar's unified record of persons and entities designated by the National "
                            + "Counter Terrorism Committee, with UN and national targeted financial sanctions.";
            case ZA_FIC ->
                    "South Africa's targeted financial sanctions list published by the Financial "
                            + "Intelligence Centre, which gives effect to UN Security Council sanctions.";
            case LV_FIU ->
                    "Latvia's national sanctions list, kept by the Financial Intelligence Unit, of "
                            + "people and entities Latvia sanctions in its own right.";
            case AR_REPET ->
                    "Argentina's Public Registry of Persons and Entities linked to Terrorism (RePET),"
                            + " kept by the Ministry of Justice. It carries the UN Al-Qaida and Taliban "
                            + "designations and Argentina's own listings, including people wanted over the 1994"
                            + " AMIA bombing.";
            case IN_MHA ->
                    "The people India designates as terrorists under the Unlawful Activities "
                            + "(Prevention) Act, 1967, published by the Ministry of Home Affairs.";
            case IN_MHA_ORG ->
                    "The organisations India bans under the Unlawful Activities (Prevention) Act, "
                            + "1967: terrorist organisations in the Act's First Schedule and associations "
                            + "declared unlawful, published by the Ministry of Home Affairs.";
            case US_FBI_WANTED ->
                    "The FBI's wanted list: fugitives, people sought for questioning and missing "
                            + "persons the Bureau publishes notices for.";
            case EU_MOST_WANTED ->
                    "Europe's most wanted fugitives, published by the European Network of Fugitive "
                            + "Active Search Teams (ENFAST) with Europol: people wanted by EU member states for"
                            + " serious crimes.";
            case WB_DEBARRED ->
                    "Firms and individuals the World Bank Group has debarred, making them ineligible "
                            + "for World Bank-financed contracts because of fraud, corruption or other "
                            + "sanctionable practices.";
            case WIKIDATA_PEP ->
                    "Politically exposed persons drawn from Wikidata: people who hold or have held a "
                            + "prominent public function, such as heads of state, ministers, members of "
                            + "parliament, senior judges and central bank governors.";
            case GLEIF_STATE_OWNED ->
                    "Companies whose direct or ultimate parent in the Global LEI register is a "
                            + "government entity, together with those government owners, from the Global Legal "
                            + "Entity Identifier Foundation's daily data.";
            case GLEIF_SANCTION_LINKED ->
                    "Companies that are not listed themselves but whose accounts a sanctioned party "
                            + "consolidates, directly or through other companies, according to the Global LEI "
                            + "register's parent relationships.";
            case US_HHS_LEIE ->
                    "People and businesses the U.S. Department of Health and Human Services' Office "
                            + "of Inspector General has excluded from Medicare, Medicaid and all other federal"
                            + " health care programs, for example after a fraud conviction, patient abuse or "
                            + "the loss of a licence.";
            case TW_SHTC ->
                    "Taiwan's entity list for strategic high-technology commodities: people and "
                            + "organisations that need an export permit before strategic goods may be shipped"
                            + " to them, gathering the UN, US and other export-control and terrorism "
                            + "designations Taiwan follows.";
            case CA_LISTED_TERRORISTS ->
                    "The groups Canada lists as terrorist entities under section 83.05 of the "
                            + "Criminal Code, published by Public Safety Canada with the other names each "
                            + "group uses and a description of it.";
            case NL_TERRORISM ->
                    "The Netherlands' national terrorism list: people whose assets the Minister of "
                            + "Foreign Affairs has frozen under the Sanctieregeling terrorisme 2007-II, most "
                            + "of them Dutch residents who joined armed groups abroad.";
            case SA_PCCT ->
                    "Saudi Arabia's national terrorism designations, published by the Presidency of "
                            + "State Security: people, entities and vessels linked to groups such as "
                            + "Hizballah, the Houthi movement and Al-Qaida.";
            case IQ_AML ->
                    "Iraq's local list of terrorists whose funds are frozen, published by the "
                            + "Anti-Money Laundering and Counter-Terrorism Financing Office, with names in Arabic"
                            + " and the decision that listed each person.";
            case LT_ENTRY_BAN ->
                    "Foreigners Lithuania bans from entering the country, published by the "
                            + "Migration Department; most are banned under Lithuania's Magnitsky provision "
                            + "for human rights abuses, money laundering or corruption.";
            case IL_NBCTF_CRYPTO ->
                    "Cryptocurrency wallets and exchange accounts Israel has ordered seized as "
                            + "terror funds, published by the National Bureau for Counter Terror "
                            + "Financing, with the designated people and organisations each order "
                            + "names as holder.";
            case PL_GIIF ->
                    "Poland's national list of people and entities whose funds are frozen under "
                            + "art. 118(1)(2) of the anti-money laundering and terrorist financing act, kept "
                            + "by the General Inspector of Financial Information at the Ministry of Finance, "
                            + "with the decision behind each listing.";
            case UK_PROSCRIBED ->
                    "Organisations the UK Home Office proscribes under the Terrorism Act 2000, read"
                            + " from the current text of Schedule 2 on legislation.gov.uk: belonging to one, "
                            + "inviting support for it or arranging its meetings is a criminal offence in the"
                            + " UK.";
            case AU_LISTED_TERRORISTS ->
                    "Terrorist organisations Australia lists under Division 102 of the Criminal "
                            + "Code Act 1995, with the date each listing took effect: membership, training "
                            + "with, funding or supporting a listed organisation is an offence in Australia.";
            case NZ_DESIGNATED_TERRORISTS ->
                    "Terrorist entities, and one person, that New Zealand's Prime Minister "
                            + "designates under the Terrorism Suppression Act 2002 to implement UN Security "
                            + "Council resolution 1373, with the date of designation; dealing with their "
                            + "property is an offence in New Zealand.";
            case BR_CEIS ->
                    "Brazil's national register of companies and people that federal, state and "
                            + "municipal bodies have barred from tendering or contracting with the public "
                            + "administration (CEIS), with the sanctioning body, the legal basis and the "
                            + "sanction dates. Only sanctions still in force are kept.";
            case UK_DISQUALIFIED_DIRECTORS ->
                    "People and companies disqualified from acting as a director of, or taking part"
                            + " in running, a UK company under the Company Directors Disqualification Act "
                            + "1986, as shown on the Companies House register of disqualifications with date "
                            + "of birth and post town.";
            case CZ_TERRORISTS ->
                    "The people and groups in the annex to Czech Government Regulation 210/2008 "
                            + "Coll., which bans providing goods and services to them as a national "
                            + "application of EU Common Position 2001/931/CFSP, read from the current text in"
                            + " the Collection of Laws.";
            case US_SAM_EXCLUSIONS ->
                    "People, companies and vessels that U.S. federal agencies have suspended, "
                            + "debarred or otherwise excluded from federal contracts, grants and other "
                            + "assistance, from the daily public SAM.gov extract, with the excluding agency, "
                            + "exclusion type, unique entity id, CAGE code and dates. Exclusions that have "
                            + "ended are left out.";
            case US_STATE_FTO ->
                    "Foreign Terrorist Organizations the U.S. Secretary of State designates under "
                            + "section 219 of the Immigration and Nationality Act, with the date each "
                            + "designation took effect: giving them material support is a federal crime and "
                            + "U.S. banks must block their funds.";
            case US_STATE_TEL ->
                    "The U.S. Terrorist Exclusion List: organisations the Secretary of State "
                            + "designated under section 411 of the USA PATRIOT Act, whose members and "
                            + "supporters cannot enter the United States.";
            case JP_METI_EUL ->
                    "Foreign companies and organisations that Japan's Ministry of Economy, Trade "
                            + "and Industry lists as of concern for the development of weapons of mass "
                            + "destruction or conventional weapons: Japanese exporters must apply for a "
                            + "licence before shipping to them under catch-all controls. With country, other "
                            + "names and the type of concern.";
            case BR_CNEP ->
                    "Brazil's national register of companies, and the people behind them, punished "
                            + "under the Clean Company Act (Lei 12.846/2013), for example with fines, with "
                            + "the sanctioning body, the legal basis and the sanction dates. Only sanctions "
                            + "still in force are kept.";
            case BR_TCU_INIDONEOS ->
                    "Firms and people that Brazil's Federal Court of Accounts (TCU) has declared "
                            + "unfit to bid in federal tenders (Lei 8.443/1992, art. 46), with CPF or CNPJ, "
                            + "town, case and ruling numbers and the date the ban ends. Only bans still in "
                            + "force are kept.";
            case BR_TCU_INABILITADOS ->
                    "People that Brazil's Federal Court of Accounts (TCU) has barred from holding a"
                            + " position of trust (cargo em comissão or função de confiança) in the federal "
                            + "administration (Lei 8.443/1992, art. 60), with CPF, town, case and ruling "
                            + "numbers and the date the bar ends. Only bars still in force are kept.";
            case EU_ESMA_SANCTIONS ->
                    "Administrative and criminal sanctions that EU and EEA financial regulators "
                            + "have imposed under MiFID II, UCITS, EMIR, MAR and related laws and reported to"
                            + " ESMA: fines, public statements and licence withdrawals, with the authority, "
                            + "the date and the decision text. Sanctions of one firm are joined into one "
                            + "record.";
            case EU_ESMA_SUSPENSIONS ->
                    "Issuers whose financial instruments EU and EEA market authorities have "
                            + "suspended or removed from trading and notified to ESMA. Only entries that "
                            + "matter for screening are kept: suspensions still in force, and suspensions or "
                            + "removals ordered because of EU sanctions or market abuse. Each issuer carries "
                            + "its LEI and the ISINs of the instruments.";
            case UA_GUR ->
                    "Vessels, ship masters, companies and people that Ukraine's Defence"
                            + " Intelligence names as supporting russia's war: the shadow fleet, makers"
                            + " of weapons parts and drones, Rostec companies, war financiers,"
                            + " propagandists and kidnappers of children.";
            case IDB_SANCTIONS ->
                    "Firms and individuals sanctioned by the IDB Group for fraud, corruption, "
                            + "collusion and other prohibited practices, together with the World Bank, Asian "
                            + "Development Bank, African Development Bank and EBRD debarments the IDB "
                            + "enforces under the cross-debarment agreement. Only sanctions still in force "
                            + "are kept.";
            case KE_FRC ->
                    "Kenya's domestic list of people and entities designated under the Prevention "
                            + "of Terrorism Act, kept by the Financial Reporting Centre, with national ID and"
                            + " passport numbers, dates of birth and a summary of each designation.";
            case NG_NIGSAC ->
                    "Nigeria's sanctions list of individuals and entities designated by the Nigeria"
                            + " Sanctions Committee under section 54 of the Terrorism (Prevention and "
                            + "Prohibition) Act 2022, mostly financiers of ISWAP and Boko Haram, with dates "
                            + "of birth, nationality and company registration numbers.";
            case ID_DTTOT ->
                    "Indonesia's DTTOT list of suspected terrorists and terrorist organisations "
                            + "whose assets must be frozen, published by PPATK under Law 9/2013: domestic "
                            + "designations and Indonesia's republication of UN listings, with aliases, dates"
                            + " and places of birth and Indonesian ID numbers.";
            case TN_CNLCT ->
                    "Tunisia's national list of persons, organisations and entities linked to "
                            + "terrorist crimes whose assets are frozen, kept by the National Counter-"
                            + "Terrorism Commission under Organic Law 2015-26, in Arabic, with dates and "
                            + "places of birth, addresses and the grounds for each listing.";
            case TH_AMLO ->
                    "Thailand List: persons designated under section 7 of Thailand's Counter-"
                            + "Terrorism and Proliferation of Weapon of Mass Destruction Financing Act B.E. "
                            + "2559, published by the Anti-Money Laundering Office, with names in Thai and "
                            + "English, dates of birth, national ID and passport numbers.";
            case AU_SANCTIONED_SPONSORS ->
                    "Australian Border Force register of businesses sanctioned since March 2015 for"
                            + " breaching their obligations as sponsors of skilled foreign worker visas, "
                            + "published under section 140K of the Migration Act 1958, with ABNs, state and "
                            + "postcode, the sanction, obligations breached and infringement notice amounts.";
            case IN_NSE_DEBARRED ->
                    "People and companies debarred from dealing in the Indian securities market by "
                            + "SEBI orders and by orders of other authorities, published by the National "
                            + "Stock Exchange of India, with PAN, DIN or CIN, the order and the debarment "
                            + "period; only debarments still in force are loaded.";
            case CH_FINMA_WARNING ->
                    "FINMA's warning list of companies and websites that may be offering financial "
                            + "services in or from Switzerland without the required licence, with publication"
                            + " dates, websites and whether each is entered in the commercial register.";
            case TR_SPK_TRADING_BANS ->
                    "People and companies that Turkey's Capital Markets Board has banned from "
                            + "trading on Borsa Istanbul and other organised markets after market-abuse "
                            + "investigations, with the share, board decision number and date and the length "
                            + "of each ban; only bans in force are loaded.";
            case PL_POLICE_WANTED ->
                    "Persons wanted by the Polish Police whose wanted notices a prosecutor or court"
                            + " allowed to be published on the police portal, read from the portal's list "
                            + "pages; names and nicknames only.";
            case UK_PARLIAMENT ->
                    "Current members of the UK House of Commons and House of Lords from the "
                            + "Parliament Members API, with party, constituency or kind of peerage and start "
                            + "date; loaded as politically exposed persons, so not published on the public "
                            + "site.";
            case CIA_WORLD_LEADERS ->
                    "The CIA's World Leaders directory of chiefs of state, heads of government, "
                            + "cabinet members, central bank governors and ambassadors of foreign "
                            + "governments, one page per country; loaded as politically exposed persons, so "
                            + "not published on the public site.";
            case US_STATE_LEGISLATORS ->
                    "Current members of the legislatures of all 50 US states, the District of "
                            + "Columbia and Puerto Rico, from the per-state files Open States publishes, with"
                            + " party, chamber, district and, where known, date of birth; loaded as "
                            + "politically exposed persons, so not published on the public site.";
            case FR_ELECTED_OFFICIALS ->
                    "France's national register of elected officials from data.gouv.fr: deputies, "
                            + "senators, MEPs elected in France, regional and departmental councillors, "
                            + "Corsica and overseas assembly members, and mayors, with date of birth and "
                            + "mandate; loaded as politically exposed persons, so not published on the public"
                            + " site.";
            case BR_PEP ->
                    "Brazil's monthly list of politically exposed persons from the federal "
                            + "transparency portal: holders of relevant public functions and those who left "
                            + "them less than five years ago, with function, body and dates; loaded as "
                            + "politically exposed persons, so not published on the public site.";
            case US_CONGRESS ->
                    "Current members of the US Senate and House of Representatives from the public-"
                            + "domain congress-legislators data set, with state, district, party, term, date "
                            + "of birth and Bioguide id; loaded as politically exposed persons, so not "
                            + "published on the public site.";
            case EU_PARLIAMENT ->
                    "Current Members of the European Parliament from the Parliament's open data "
                            + "API, with country of representation and political group; loaded as politically"
                            + " exposed persons, so not published on the public site.";
            case US_UFLPA_ENTITY_LIST ->
                    "Companies and other entities on the Uyghur Forced Labor Prevention Act Entity "
                            + "List kept by the US Department of Homeland Security; goods they make are "
                            + "presumed made with forced labor and barred from import into the United States.";
            case DE_BUNDESTAG ->
                    "Members of the German Bundestag from the Bundestag's master data file of all "
                            + "members since 1949, kept when sitting now or within five years of leaving, "
                            + "with date and place of birth, party and electoral term; loaded as politically "
                            + "exposed persons, so not published on the public site.";
            case CA_HOUSE_OF_COMMONS ->
                    "Current Members of Parliament of Canada's House of Commons from the House's "
                            + "member search export, with constituency, province or territory, caucus and "
                            + "start of mandate; loaded as politically exposed persons, so not published on "
                            + "the public site.";
            case UA_VERKHOVNA_RADA ->
                    "Members of the Verkhovna Rada of Ukraine (9th convocation) from the Rada's "
                            + "open data portal, with date of birth, gender, electoral district and party; "
                            + "sitting deputies and those who left less than five years ago; loaded as "
                            + "politically exposed persons, so not published on the public site.";
            case PL_SEJM ->
                    "Members of the current term of the Sejm of the Republic of Poland from the "
                            + "Sejm API, with date and place of birth, club and electoral district; members "
                            + "who died are left out; loaded as politically exposed persons, so not published"
                            + " on the public site.";
            case NO_STORTING ->
                    "Today's representatives in the Storting of Norway, sitting substitutes "
                            + "included, from the Storting open data service, with date of birth, gender, "
                            + "county and party; loaded as politically exposed persons, so not published on "
                            + "the public site.";
            case LT_SEIMAS ->
                    "Members of the current Seimas of the Republic of Lithuania from the Seimas "
                            + "open data service, with gender, nominating party, how they were elected and "
                            + "mandate dates; loaded as politically exposed persons, so not published on the "
                            + "public site.";
            case CH_PARLIAMENT ->
                    "Sitting members of the Swiss National Council and Council of States, the "
                            + "Federal Council and the Federal Chancellor from the Parliament's open data web"
                            + " service, with date and place of birth, canton, party and group; loaded as "
                            + "politically exposed persons, so not published on the public site.";
            case NL_TWEEDE_KAMER ->
                    "Sitting members of the Dutch House of Representatives (Tweede Kamer) from the "
                            + "House's open data service, with date and place of birth, gender and "
                            + "parliamentary group; loaded as politically exposed persons, so not published "
                            + "on the public site.";
            case BR_CAMARA ->
                    "Federal deputies in office in Brazil's Chamber of Deputies from the Chamber's "
                            + "open data API, with civil name, CPF, gender, date and place of birth, state "
                            + "and party; loaded as politically exposed persons, so not published on the "
                            + "public site.";
            case DK_FOLKETING ->
                    "Sitting members of the Folketing of Denmark and ministers from the Folketing's"
                            + " open data service (ODA), with date of birth, gender and party; loaded as "
                            + "politically exposed persons, so not published on the public site.";
            case SE_RIKSDAG ->
                    "Serving members of the Swedish Riksdag, substitutes serving today included, "
                            + "from the Riksdag's open data person list, with year of birth, gender, party "
                            + "and constituency; loaded as politically exposed persons, so not published on "
                            + "the public site.";
            case IE_OIREACHTAS ->
                    "Members of the current Dáil and Seanad of Ireland from the Oireachtas open "
                            + "data API, with party, constituency or panel, offices held (ministers among "
                            + "them) and membership dates; loaded as politically exposed persons, so not "
                            + "published on the public site.";
            case CL_CAMARA ->
                    "Deputies of the current period of Chile's Chamber of Deputies from the "
                            + "Chamber's open data web service, with date of birth, sex, party and district; "
                            + "loaded as politically exposed persons, so not published on the public site.";
            case CZ_CHAMBER_OF_DEPUTIES ->
                    "Members of the current term of the Czech Chamber of Deputies from the "
                            + "Chamber's open data archive, with date of birth, sex, titles and parliamentary"
                            + " club; members who left during the term are kept with the end date; loaded as "
                            + "politically exposed persons, so not published on the public site.";
            case BR_SENADO ->
                    "Senators in office in Brazil's Federal Senate from the Senate's open data API,"
                            + " with full name, the name used in office, date and place of birth, state and "
                            + "party; substitutes sitting in place of a senator are included and marked; "
                            + "loaded as politically exposed persons, so not published on the public site.";
            case IS_ALTHINGI ->
                    "Members of Iceland's parliament, the Althingi, seated on the day of the fetch,"
                            + " from the Althingi's open XML service, with date of birth; substitutes sitting"
                            + " in place of a member are included and marked; loaded as politically exposed "
                            + "persons, so not published on the public site.";
            case TW_LEGISLATIVE_YUAN ->
                    "Members of the current term of Taiwan's Legislative Yuan from the Legislative "
                            + "Yuan's open data platform, with English and Chinese name, sex and party; "
                            + "members who left during the term are kept with the leaving date; loaded as "
                            + "politically exposed persons, so not published on the public site.";
            case BE_CHAMBER ->
                    "Members of the current legislature of Belgium's Chamber of Representatives "
                            + "from the Chamber's member list page, with parliamentary group; loaded as "
                            + "politically exposed persons, so not published on the public site.";
            case AR_SENADO ->
                    "Senators in office in Argentina's National Senate from the Senate's open data "
                            + "export, with province, bloc, party or alliance and term dates; loaded as "
                            + "politically exposed persons, so not published on the public site.";
            case JP_SHUGIIN ->
                    "Members of Japan's House of Representatives from the House's English member "
                            + "list, with party and electoral district or bloc; loaded as politically exposed"
                            + " persons, so not published on the public site.";
            case JP_SANGIIN ->
                    "Members of Japan's House of Councillors from the House's English member list, "
                            + "with parliamentary group and, for members who sit under another name, their "
                            + "legal name; loaded as politically exposed persons, so not published on the "
                            + "public site.";
            case HR_SABOR ->
                    "Members of the current term of the Croatian Parliament from the Parliament's "
                            + "English member list, with party, constituency and mandate status; loaded as "
                            + "politically exposed persons, so not published on the public site.";
            case BG_NATIONAL_ASSEMBLY ->
                    "Members of the current Bulgarian National Assembly from the Assembly's member "
                            + "list API, with names in Latin and Cyrillic script, parliamentary group and "
                            + "position; loaded as politically exposed persons, so not published on the "
                            + "public site.";
            case EE_RIIGIKOGU ->
                    "Members of Estonia's parliament, the Riigikogu, from the Riigikogu's open data"
                            + " API, with date of birth, gender, plenary role and faction; loaded as "
                            + "politically exposed persons, so not published on the public site.";
            case LU_CHAMBER ->
                    "Members of Luxembourg's Chamber of Deputies from the Chamber's deputies page, "
                            + "with political group and constituency; loaded as politically exposed persons, "
                            + "so not published on the public site.";
            case RO_SENAT ->
                    "Members of Romania's Senate from the Senate's senators page, with date of "
                            + "birth, constituency, parliamentary group and party; loaded as politically "
                            + "exposed persons, so not published on the public site.";
            case NI_ASSEMBLY ->
                    "Members of the Northern Ireland Assembly (MLAs) from the Assembly's open data "
                            + "service, with party and constituency; loaded as politically exposed persons, "
                            + "so not published on the public site.";
            case RS_NATIONAL_ASSEMBLY ->
                    "Members of the National Assembly of the Republic of Serbia from the Assembly's"
                            + " current legislature page, with party, hometown and year of birth; loaded as "
                            + "politically exposed persons, so not published on the public site.";
            case KE_NATIONAL_ASSEMBLY ->
                    "Members of Kenya's National Assembly from the Parliament's member list, with "
                            + "constituency, county, party and whether elected or nominated; loaded as "
                            + "politically exposed persons, so not published on the public site.";
            case GB_SCOTTISH_PARLIAMENT ->
                    "Current Members of the Scottish Parliament (MSPs) from the Parliament's open "
                            + "data API, with current party, constituency for constituency members and date "
                            + "of birth where the API does not mark it protected; loaded as politically "
                            + "exposed persons, so not published on the public site.";
            case KE_SENATE ->
                    "Members of Kenya's Senate, from the Parliament's paged senator list, with "
                            + "county, party and whether elected or nominated; loaded as politically exposed "
                            + "persons, so not published on the public site.";
            case BA_PARLIAMENT ->
                    "Members of the House of Representatives of the Parliamentary Assembly of "
                            + "Bosnia and Herzegovina, from the Assembly's paged representative list, with "
                            + "caucus, party and electoral unit; loaded as politically exposed persons, so "
                            + "not published on the public site.";
            case IT_SENATO ->
                    "Sitting members of Italy's Senate, including senators for life, from the "
                            + "Senate's open data SPARQL endpoint, with date and place of birth, mandate type"
                            + " and parliamentary group; loaded as politically exposed persons, so not "
                            + "published on the public site.";
            case CO_SENADO ->
                    "Members of Colombia's Senate, from the Senate's senator directory page, with "
                            + "party; loaded as politically exposed persons, so not published on the public "
                            + "site.";
            case BO_DIPUTADOS ->
                    "Deputies of Bolivia's Chamber of Deputies and their alternates (suplentes), "
                            + "from the Chamber's deputies page, with party, department, seat type and board "
                            + "office; loaded as politically exposed persons, so not published on the public "
                            + "site.";
            case US_OCC_ENFORCEMENT ->
                    "Enforcement actions the U.S. Office of the Comptroller of the Currency has taken against "
                            + "national banks, federal savings associations and the people and companies affiliated "
                            + "with them: cease-and-desist orders, formal agreements, civil money penalties, "
                            + "prohibition and removal orders. Each record lists its actions with dates, penalties and "
                            + "whether they were terminated.";
            case US_FED_ENFORCEMENT ->
                    "Enforcement actions the U.S. Federal Reserve Board has taken against banking "
                            + "organisations and the people affiliated with them: written agreements, cease-and-desist "
                            + "orders, civil money penalties, prohibitions from banking and Section 19 letters. Each "
                            + "record lists its actions with dates, whether they were terminated and a link to the "
                            + "press release or order.";
            case INTERPOL_RED ->
                    "The public extracts of INTERPOL Red Notices: people a member country has asked"
                            + " police worldwide to locate and provisionally arrest pending extradition,"
                            + " with name, date of birth and nationalities. Only the notices INTERPOL"
                            + " makes public are listed, and a Red Notice is not an arrest warrant.";
            case US_PA_MEDICHECK ->
                    "People and businesses the Pennsylvania Department of Human Services has precluded from "
                            + "its Medical Assistance (Medicaid) program, for example after fraud, abuse or the loss of "
                            + "a licence, with licence number, NPI, the business they worked for and the dates of the "
                            + "preclusion.";
            case US_AR_MEDICAID_EXCLUSIONS ->
                    "People and facilities the Arkansas Department of Human Services has excluded from doing "
                            + "business with it, Medicaid and the child nutrition programs included, with the excluding "
                            + "division, the facility and its city.";
            case IN_LOK_SABHA ->
                    "Members of the Lok Sabha, the lower house of India's Parliament: the sitting members and "
                            + "those whose last Lok Sabha was the previous one, with date of birth, gender, party, "
                            + "state and constituency and the Lok Sabhas they sat in.";
            case US_NY_OMIG_EXCLUSIONS ->
                    "People and businesses the New York State Office of the Medicaid Inspector General has "
                            + "excluded from the state's Medicaid program, with licence number, NPI, provider type and "
                            + "the date the exclusion took effect.";
            case US_KY_MEDICAID_TERMINATIONS ->
                    "People and practices the Kentucky Department for Medicaid Services has terminated from "
                            + "or excluded in its Medicaid program, with NPI, licence number, effective date and "
                            + "reason.";
            case US_MD_SANCTIONED_PROVIDERS ->
                    "People and businesses the Maryland Department of Health has terminated or sanctioned in "
                            + "its Medicaid program, or lists after another authority's sanction, with profession, "
                            + "sanction type, NPI, licence number, date and address.";
            case ADB_SANCTIONS ->
                    "Firms and individuals the Asian Development Bank has debarred or sanctioned for"
                            + " fraud, corruption and other integrity violations, the sanctions it has"
                            + " accepted as proposed, and the World Bank, IDB, AfDB and EBRD debarments it"
                            + " enforces. Sanctions whose lapse date has passed are left out.";
            case AFDB_DEBARRED ->
                    "Firms and individuals debarred by the African Development Bank Group, and the"
                            + " World Bank, ADB, IDB and EBRD debarments it enforces under the"
                            + " cross-debarment agreement. Debarments whose end date has passed are left"
                            + " out unless the AfDB marks them ongoing or indefinite.";
            case BR_BCB_DISQUALIFIED ->
                    "People that the Central Bank of Brazil has barred, after an administrative"
                            + " sanctioning proceeding, from serving as directors or board members of"
                            + " financial institutions and consortium administrators (Quadro Geral de"
                            + " Inabilitados), with case numbers, term and the dates the bar starts and"
                            + " ends. Only bars still in force are kept.";
            case BR_BCB_PROHIBITED ->
                    "People and firms that the Central Bank of Brazil has prohibited, after an"
                            + " administrative sanctioning proceeding, from providing auditing services"
                            + " to the institutions it authorises (Quadro Geral de Proibidos), with case"
                            + " numbers, term and the dates the prohibition starts and ends. Only"
                            + " prohibitions still in force are kept.";
            case UA_SFMS ->
                    "Ukraine's own designations on the State Financial Monitoring Service list of "
                            + "persons related to terrorist activity: organisations and groups recognised as "
                            + "terrorist and people convicted of terrorist offences by Ukrainian courts, with "
                            + "names in Ukrainian, Russian and Latin script. The UN Security Council entries "
                            + "the list repeats are left out.";
            case EG_TERRORISTS ->
                    "Egypt's domestic lists of terrorist entities and terrorists under Law 8 of "
                            + "2015, published by the Money Laundering and Terrorist Financing Combating "
                            + "Unit: people with Arabic names and English spellings, terrorist organisations "
                            + "in Egypt and abroad, and companies and associations, each with the listing "
                            + "decision and Official Gazette issue.";
            case NL_MOST_WANTED ->
                    "The Dutch police's national most wanted list (Nationale Opsporingslijst): fugitives"
                            + " the Public Prosecution Service and the police are searching for urgently, with"
                            + " date and place of birth, nationality and the names they are also known as.";
            case DE_BKA_WANTED ->
                    "The people Germany's Federal Criminal Police Office (Bundeskriminalamt) names in its"
                            + " public appeals for arrest (Fahndungen zur Festnahme), with offence, date of"
                            + " birth, nationality and aliases. Appeals for suspects the police cannot name"
                            + " are left out.";
            case US_STATE_CUBA ->
                    "The State Department's Cuba Restricted List of entities tied to the Cuban"
                            + " military, intelligence or security services, with which direct financial"
                            + " transactions are generally prohibited (31 CFR 515.209), and its Cuba"
                            + " Prohibited Accommodations List of hotels and casas where persons subject"
                            + " to U.S. jurisdiction may not lodge (31 CFR 515.210).";
            case US_STATE_KLEPTO ->
                    "Officials of foreign governments, and their immediate family members, whom the"
                            + " Secretary of State has publicly designated under section 7031(c) for"
                            + " involvement in significant corruption or a gross violation of human rights,"
                            + " making them ineligible to enter the United States; from the yearly public"
                            + " listings, with country and the family relationship.";
            case US_SEC_PAUSE ->
                    "The SEC's Public Alert: Unregistered Soliciting Entities (PAUSE) list of entities"
                            + " that falsely claim to be registered, licensed or located in the United"
                            + " States when soliciting investors, fictitious regulators and impersonators of"
                            + " genuine firms, with the category and a link to each alert.";
            case US_SEC_HARMED_INVESTORS ->
                    "Companies and people named in SEC enforcement actions in which defendants or"
                            + " respondents paid funds that the SEC may distribute to harmed investors, split"
                            + " from the case captions on the SEC's Distributions to Harmed Investors page,"
                            + " with every case and a link to its page.";
            case MY_BNM_ALERT ->
                    "Bank Negara Malaysia's Financial Consumer Alert List of companies, schemes,"
                            + " websites and social-media accounts that may falsely claim to be"
                            + " licensed, authorised or regulated by the bank, with the date each was"
                            + " added, the websites and accounts it uses, and whether it is a potential"
                            + " clone of a legitimate firm. Being off the list does not mean a firm is"
                            + " authorised.";
            case SI_BUSINESS_RESTRICTIONS ->
                    "Companies, sole traders and farm holdings that a Slovenian public-sector body may"
                            + " not do business with, or only under conditions, because one of its"
                            + " officials or an official's family member has a stake in them (Article 35"
                            + " of the Integrity and Prevention of Corruption Act), with the restricting"
                            + " bodies, registration numbers and start dates; only restrictions in force"
                            + " are loaded.";
            case US_MT_MEDICAID_EXCLUSIONS ->
                    "People and businesses the Montana Department of Public Health and Human Services lists "
                            + "as excluded or terminated Medicaid providers, with healthcare profession, NPI, effective "
                            + "date and whether the record is an HHS-OIG exclusion or a state termination.";
            case US_VT_MEDICAID_EXCLUSIONS ->
                    "People and businesses excluded for cause from participation with Vermont Medicaid, from "
                            + "the monthly list on the Vermont Medicaid provider portal, with Vermont Medicaid provider "
                            + "id, NPI, provider type, city and state, reason and effective date; reinstated providers "
                            + "are left out.";
            case US_WA_MEDICAID_TERMINATIONS ->
                    "People and businesses the Washington State Health Care Authority lists as terminated "
                            + "from or excluded in Apple Health (Medicaid), with licence number, NPI or ProviderOne "
                            + "number, date and action; practices listed with a practitioner become their own records.";
            case US_MO_MEDICAID_SANCTIONS ->
                    "People and businesses Missouri Medicaid Audit and Compliance has terminated from the "
                            + "state's Medicaid program, from the monthly sanction list, with NPI, licence number, "
                            + "termination date, provider type and reason.";
            case US_MI_MEDICAID_SANCTIONS ->
                    "Providers the Michigan Department of Health and Human Services lists as"
                            + " sanctioned (suspended, excluded, terminated or with a licence"
                            + " action), so that Medicaid does not pay for services they render,"
                            + " order or prescribe, with provider category, NPI, licence number,"
                            + " city, sanction dates, sanctioning bodies and reason.";
            case US_PLUM_BOOK ->
                    "People holding policy and supporting positions in the US federal executive"
                            + " branch and other federal entities, from OPM's PLUM data, with"
                            + " agency, organisation, position title, appointment type, pay plan and"
                            + " level, duty location and begin date; only filled positions are"
                            + " loaded, as politically exposed persons, so not published on the"
                            + " public site.";
            case ES_CONGRESO ->
                    "Sitting members of Spain's Congress of Deputies from the Congress's open data"
                            + " file of deputies in office, with constituency, parliamentary group and"
                            + " electoral list; loaded as politically exposed persons, so not published on the"
                            + " public site.";
            case ES_SENADO ->
                    "Sitting members of Spain's Senate from the Senate's open data file of the"
                            + " current chamber's seats, with party, sex, and the constituency or the"
                            + " autonomous community that designated them; loaded as politically exposed"
                            + " persons, so not published on the public site.";
            case RO_CDEP ->
                    "Sitting members of Romania's Chamber of Deputies from the Chamber's list of"
                            + " deputies in alphabetical order, with constituency and parliamentary group;"
                            + " loaded as politically exposed persons, so not published on the public site.";
            case LV_SAEIMA ->
                    "Sitting members of Latvia's parliament, the Saeima, from the Saeima's list of"
                            + " deputies of the current Saeima, with constituency, faction and whether the"
                            + " mandate is temporary; loaded as politically exposed persons, so not published"
                            + " on the public site.";
            case GR_PARLIAMENT ->
                    "Sitting members of the Hellenic Parliament from the Parliament's paged English"
                            + " list of MP CVs, with party and constituency; loaded as politically exposed"
                            + " persons, so not published on the public site.";
            case FI_EDUSKUNTA ->
                    "Sitting members of Finland's parliament, the Eduskunta, from the seating table"
                            + " of the Eduskunta's open data API, with party code and whether they are"
                            + " ministers; loaded as politically exposed persons, so not published on the"
                            + " public site.";
            case MT_PARLAMENT ->
                    "Members of the Parliament of Malta from the Parliament's list of political"
                            + " groups of the current legislature, with group and any office named beside"
                            + " them; loaded as politically exposed persons, so not published on the public"
                            + " site.";
            case CY_PARLIAMENT ->
                    "Members of the House of Representatives of Cyprus from the House's English page"
                            + " of members' biographical notes, with party and electoral district; loaded as"
                            + " politically exposed persons, so not published on the public site.";
            case SI_DZ ->
                    "Deputies of Slovenia's National Assembly from the Assembly's open data file of"
                            + " persons and bodies, with date of birth, sex, electoral district and deputy"
                            + " group; loaded as politically exposed persons, so not published on the public"
                            + " site.";
            case ZA_PARLIAMENT ->
                    "Sitting members of South Africa's National Assembly and delegates to the National"
                            + " Council of Provinces from the People's Assembly Popolo export, with party,"
                            + " province, office in the house, other names and date of birth; loaded as"
                            + " politically exposed persons, so not published on the public site.";
            case AR_DIPUTADOS ->
                    "Sitting members of Argentina's Chamber of Deputies from the Chamber's current"
                            + " roll, with district, bloc, term and date of birth; loaded as"
                            + " politically exposed persons, so not published on the public site.";
            case NZ_PARLIAMENT ->
                    "Sitting members of the New Zealand House of Representatives from the"
                            + " Parliamentary Service's member terms file on data.govt.nz, with"
                            + " electorate or list seat and party; loaded as politically exposed"
                            + " persons, so not published on the public site.";
            case AU_PARLIAMENT ->
                    "Sitting members of Australia's House of Representatives and senators from"
                            + " the Parliamentary Handbook API, with electorate or state, party and"
                            + " date of birth; loaded as politically exposed persons, so not published"
                            + " on the public site.";
            case PH_SENATE ->
                    "Sitting senators of the Philippines from the Senate website's senator"
                            + " directory, with Senate office and nickname; loaded as politically"
                            + " exposed persons, so not published on the public site.";
            case EBRD_INELIGIBLE ->
                    "Firms and individuals the European Bank for Reconstruction and Development has"
                            + " declared ineligible to take part in the projects it finances: its own"
                            + " debarments, third-party findings, and the World Bank, ADB, AfDB and IDB"
                            + " debarments it enforces under the cross-debarment agreement, with"
                            + " addresses, prohibited practices and ineligibility periods. Rows whose"
                            + " end date has passed are left out.";
            case MY_SC_INVESTOR_ALERT ->
                    "Unauthorised entities, individuals, websites and products that the Securities"
                            + " Commission Malaysia warns investors not to deal with or invest through,"
                            + " including potential clones of licensed firms, with the websites and accounts"
                            + " each uses, what each did and the year it was listed.";
            case MY_SC_AOB ->
                    "Audit firms and individual auditors sanctioned by the Audit Oversight Board of"
                            + " the Securities Commission Malaysia (reprimands, monetary penalties and"
                            + " prohibitions from auditing public interest entities), with the nature of the"
                            + " misconduct, the action taken and its date.";
            case EE_INTERNATIONAL_SANCTIONS ->
                    "People designated by Estonia's Minister of Foreign Affairs under the national"
                            + " sanctions of the Government of the Republic: entry bans in connection with the"
                            + " situation in Belarus and to ensure following of human rights, and an asset"
                            + " freeze and entry ban to protect Estonia's security and against the actions of"
                            + " the Russian Federation in Ukraine, with other spellings and the designating"
                            + " directive.";
            case US_CBP_WRO ->
                    "Producers, factories, prisons and fishing vessels named in the Withhold Release"
                            + " Orders and Findings of U.S. Customs and Border Protection, whose goods are"
                            + " detained or seized at the US border as suspected or found to be made with forced"
                            + " labor (19 U.S.C. 1307), with the merchandise, date and status of each order.";
            case PARIS_MOU_BANNED ->
                    "Ships currently refused access to every port and anchorage of the Paris MoU on"
                            + " Port State Control region after multiple detentions, a jumped detention, a"
                            + " failure to call at the indicated repair yard or no valid ISM certificate, with"
                            + " IMO number, flag, ISM company, banning State, date and reason.";
            case TOKYO_MOU_DETENTION ->
                    "Ships detained by port State control in the ports of the Tokyo MoU member"
                            + " Authorities in the Asia-Pacific region over the last twelve months, with IMO"
                            + " number, flag, type, gross tonnage, company, place and dates of detention and"
                            + " release and the number of deficiencies listed.";
            case BLACK_SEA_MOU_DETENTION ->
                    "Ships detained by port State control in the ports of the Black Sea MoU member"
                            + " States (Bulgaria, Georgia, Romania, the Russian Federation, Turkiye and Ukraine)"
                            + " over the last twelve months, with IMO number, flag, type, tonnage, company,"
                            + " place and dates of detention and release and the number of deficiencies listed.";
            case AT_NATIONALRAT ->
                    "Sitting members of Austria's Nationalrat from the Austrian Parliament's filter"
                            + " API, with academic degrees, parliamentary club, constituency and federal state;"
                            + " loaded as politically exposed persons, so not published on the public site.";
            case TR_TBMM ->
                    "Deputies of the current term of the Grand National Assembly of Türkiye from the"
                            + " Assembly's list of all deputies, with party and electoral district; loaded as"
                            + " politically exposed persons, so not published on the public site.";
            case CO_CAMARA ->
                    "Representatives of the current legislature of Colombia's Chamber of"
                            + " Representatives from the Chamber's representatives page, with party,"
                            + " constituency (department or special seat) and committees; loaded as politically"
                            + " exposed persons, so not published on the public site.";
            case CA_SENATE ->
                    "Sitting senators of the Senate of Canada from the Senate's list of senators,"
                            + " with affiliation, province or territory, appointment date, advising prime"
                            + " minister and retirement date; loaded as politically exposed persons, so not"
                            + " published on the public site.";
            case PH_GPPB_BLACKLIST ->
                    "Contractors, suppliers and consultants blacklisted by a Philippine procuring entity and "
                            + "barred from public procurement while the blacklisting runs, from the GPPB Online "
                            + "Blacklisting Portal, with PhilGEPS registration number, address, managing officer, "
                            + "procuring entity, project, offences and blacklisting period.";
            case US_DC_EXCLUDED_PARTIES ->
                    "Individuals and companies the District of Columbia's Chief Procurement Officer has "
                            + "suspended or debarred under D.C. Code § 2-359.07, from the current tables of the OCP "
                            + "Excluded Parties List, with principal address, action and expiration dates, acting "
                            + "agency and reason.";
            case US_FDA_DISQUALIFIED_INVESTIGATORS ->
                    "Clinical investigators whom the FDA has disqualified, restricted or totally restricted "
                            + "from receiving investigational products, from the FDA's Clinical Investigators - "
                            + "Disqualification Proceedings export, with FDA center, city, state, status and date of "
                            + "status.";
            case US_BIS_ANTIBOYCOTT ->
                    "Companies named in orders of the Bureau of Industry and Security's Office of Antiboycott "
                            + "Compliance for alleged antiboycott violations, one record per case, with the BIS case "
                            + "id, order date and a link to the order.";
            case NO_NBIM_EXCLUSIONS ->
                    "Companies that Norges Bank has excluded from, or placed under observation in, the "
                            + "Government Pension Fund Global, from NBIM's overview, with category, criterion, "
                            + "decision, publishing date and former names.";
            case US_FINCEN_SPECIAL_MEASURES ->
                    "Jurisdictions, financial institutions and classes of transactions that FinCEN has found "
                            + "to be of primary money laundering concern and against which it has proposed or imposed "
                            + "special measures, with the finding, proposed rule and final rule dates and documents; "
                            + "rescinded measures are left out.";
            case PY_CONGRESO ->
                    "Deputies and senators of Paraguay's Congress for every legislative period from 1968 to "
                            + "2023-2028, one record per mandate, from the Congress open data API, with chamber, "
                            + "period, seat type, department, party and bloc; loaded as politically exposed persons, so "
                            + "not published on the public site.";
            case HN_CONGRESO ->
                    "Deputies of Honduras's National Congress and their alternates (suplentes), from the "
                            + "Congress deputies API, with department, party and board office; loaded as politically "
                            + "exposed persons, so not published on the public site.";
            case MN_STATE_GREAT_KHURAL ->
                    "Members of Mongolia's parliament, the State Great Khural, from the parliament members "
                            + "API, with party, chair or vice-chair office and photo, names in Cyrillic; loaded as "
                            + "politically exposed persons, so not published on the public site.";
            case KG_JOGORKU_KENESH ->
                    "Deputies of Kyrgyzstan's parliament, the Jogorku Kenesh, from the parliament deputies "
                            + "API, with gender, Presidium office, deputy group, committee and constituency, names in "
                            + "Cyrillic; loaded as politically exposed persons, so not published on the public site.";
            case UZ_SENATE ->
                    "Senators of the Senate of the Oliy Majlis of Uzbekistan, from the Senate person API, "
                            + "with their main post (Senate office or outside post such as regional governor), "
                            + "committee and photo; loaded as politically exposed persons, so not published on the "
                            + "public site.";
            case AL_KUVENDI ->
                    "Members of Albania's parliament, the Kuvendi, from the API behind the Kuvendi's website, "
                            + "with father's name, date and place of birth and party; loaded as politically exposed "
                            + "persons, so not published on the public site.";
            case ME_SKUPSTINA ->
                    "Members of the Parliament of Montenegro from the Parliament's website API, with "
                            + "electoral list, party, parliamentary club, date and place of birth, and members whose "
                            + "term ended as former members; loaded as politically exposed persons, so not published on "
                            + "the public site.";
            case UZ_LEGISLATIVE_CHAMBER ->
                    "Deputies of the Legislative Chamber of Uzbekistan's Oliy Majlis from the Chamber's "
                            + "website API, with patronymic, post, party faction, committee and electoral district; "
                            + "loaded as politically exposed persons, so not published on the public site.";
            case BT_NATIONAL_COUNCIL ->
                    "Members of Bhutan's National Council from the content API behind the Parliament's "
                            + "website, one record per member with dzongkhag, designation and terms, for the latest two "
                            + "parliaments; loaded as politically exposed persons, so not published on the public site.";
            case MG_NATIONAL_ASSEMBLY ->
                    "Deputies of Madagascar's National Assembly from the Assembly's open data API, with "
                            + "gender, district, region, party and parliamentary group; resigned deputies are kept as "
                            + "former deputies; loaded as politically exposed persons, so not published on the public "
                            + "site.";
            case CD_NATIONAL_ASSEMBLY ->
                    "Deputies and substitute deputies of the National Assembly of the Democratic Republic of "
                            + "the Congo from the WordPress API behind the Assembly's website, with legislature, "
                            + "mandate, constituency and province; loaded as politically exposed persons, so not "
                            + "published on the public site.";
            case MA_HOUSE_OF_REPRESENTATIVES ->
                    "Members of Morocco's House of Representatives from the deputies workbook on the national "
                            + "open data portal, with constituency, party, gender and parliamentary group; loaded as "
                            + "politically exposed persons, so not published on the public site.";
            case AU_VIC_PARLIAMENT ->
                    "Current members of both houses of the Parliament of Victoria (Australia) from the "
                            + "Parliament's member search API, with electorate or region, party, ministries and "
                            + "positions; loaded as politically exposed persons, so not published on the public site.";
            case PE_CONGRESO ->
                    "Members of the Congress of the Republic of Peru for the parliamentary period shown by "
                            + "default on the Congress's members page (2021-2026 when read), sitting, suspended or "
                            + "replaced, with parliamentary group and photo; loaded as politically exposed persons, so "
                            + "not published on the public site.";
            case PK_SENATE ->
                    "Sitting senators of the Senate of Pakistan, from the Senate's current members page, with "
                            + "tenure, party, province, office (such as Chairman or Federal Minister) and photo; loaded "
                            + "as politically exposed persons, so not published on the public site.";
            case NI_ASAMBLEA_NACIONAL ->
                    "Deputies in office of Nicaragua's National Assembly, from the deputies view of the "
                            + "Assembly's legislative information system, by name only; loaded as politically exposed "
                            + "persons, so not published on the public site.";
            case BJ_NATIONAL_ASSEMBLY ->
                    "Deputies of Benin's National Assembly, from the Assembly's list of deputies page, by "
                            + "name only; loaded as politically exposed persons, so not published on the public site.";
            case SR_NATIONAL_ASSEMBLY ->
                    "Members of Suriname's National Assembly for the 2025-2030 term, from the Assembly's "
                            + "members page, with function, faction, party and photo; loaded as politically exposed "
                            + "persons, so not published on the public site.";
            case KI_MANEABA ->
                    "Members of Kiribati's parliament, the Maneaba ni Maungatabu, from the parliament's "
                            + "current members page, with constituency, party and photo; loaded as politically exposed "
                            + "persons, so not published on the public site.";
            case TN_CNRD ->
                    "Members of Tunisia's National Council of Regions and Districts, the upper chamber of "
                            + "parliament, from the Council's list of members page, with governorate and district, "
                            + "names in Arabic script; loaded as politically exposed persons, so not published on the "
                            + "public site.";
            case HK_LEGCO ->
                    "Members of Hong Kong's Legislative Council from the member list the Council's"
                            + " mobile API serves, with constituency, honours and Chinese names; loaded as"
                            + " politically exposed persons, so not published on the public site.";
            case AU_NSW_PARLIAMENT ->
                    "Sitting members of the New South Wales Legislative Assembly and Legislative"
                            + " Council from the search service behind the Parliament's list of current"
                            + " members, with electorate, party and ministries or shadow ministries; loaded"
                            + " as politically exposed persons, so not published on the public site.";
            case AU_SA_PARLIAMENT ->
                    "Members of the South Australian House of Assembly and Legislative Council from"
                            + " the service behind the Parliament's lists of members' contact details, with"
                            + " district, party and positions; loaded as politically exposed persons, so not"
                            + " published on the public site.";
            case AU_ACT_ASSEMBLY ->
                    "Members of the Legislative Assembly for the Australian Capital Territory from"
                            + " the Assembly's table of current members, with electorate, party and any"
                            + " office; loaded as politically exposed persons, so not published on the public"
                            + " site.";
            case AU_NT_ASSEMBLY ->
                    "Members of the Legislative Assembly of the Northern Territory from the"
                            + " Assembly's members page, names only; loaded as politically exposed persons,"
                            + " so not published on the public site.";
            case AU_TAS_PARLIAMENT ->
                    "Members of the Tasmanian House of Assembly and Legislative Council linked from"
                            + " the House of Assembly's current members page, names only; loaded as"
                            + " politically exposed persons, so not published on the public site.";
            case AU_WA_PARLIAMENT ->
                    "Members of the Western Australian Legislative Assembly and Legislative Council"
                            + " from the Parliament's list of current members, with electorate or region,"
                            + " party and offices; loaded as politically exposed persons, so not published on"
                            + " the public site.";
            case SG_PARLIAMENT ->
                    "Members of the Parliament of Singapore from the Parliament's list of current"
                            + " MPs, with constituency or kind of seat (nominated, non-constituency); loaded"
                            + " as politically exposed persons, so not published on the public site.";
            case SG_TERRORISTS ->
                    "Individuals named as terrorists in paragraph 2 of the First Schedule to"
                            + " Singapore's Terrorism (Suppression of Financing) Act 2002, with citizenship,"
                            + " passport or work permit number and date of birth; the UN lists the Schedule"
                            + " brings in are loaded from the UN.";
            case MY_PARLIAMENT ->
                    "Members of the Dewan Rakyat and senators of the Dewan Negara from the"
                            + " Parliament of Malaysia's lists of members, with seat, coalition or party and"
                            + " how senators were chosen; loaded as politically exposed persons, so not"
                            + " published on the public site.";
            case NP_PARLIAMENT ->
                    "Sitting members of the House of Representatives of Nepal from the House's list"
                            + " of members, with English and Nepali names, district, constituency, party and"
                            + " kind of election; loaded as politically exposed persons, so not published on"
                            + " the public site.";
            case PK_NATIONAL_ASSEMBLY ->
                    "Members of the National Assembly of Pakistan from the Assembly's list of all"
                            + " members, with constituency and province or reserved seat, and party; loaded"
                            + " as politically exposed persons, so not published on the public site.";
            case BD_PARLIAMENT ->
                    "Members of the Parliament of Bangladesh (Jatiya Sangsad) from the Parliament's"
                            + " list of members, with seat number, constituency or reserved seat for women,"
                            + " and party; loaded as politically exposed persons, so not published on the"
                            + " public site.";
            case TO_LEGISLATIVE_ASSEMBLY ->
                    "People's and nobles' representatives in the Legislative Assembly of Tonga and"
                            + " the cabinet ministers who sit in it, from the Assembly's lists of members;"
                            + " loaded as politically exposed persons, so not published on the public site.";
            case MH_NITIJELA ->
                    "Members of the Nitijela of the Republic of the Marshall Islands from the"
                            + " Nitijela's page of members, with office, constituency and, where given, date"
                            + " of birth; loaded as politically exposed persons, so not published on the"
                            + " public site.";
            case TN_ARP ->
                    "Sitting members of Tunisia's Assembly of the Representatives of the People,"
                            + " read from the seating plan on the Assembly's website, with their names in"
                            + " Arabic; loaded as politically exposed persons, so not published on the public"
                            + " site.";
            case BH_NUWAB ->
                    "Sitting members of Bahrain's Council of Representatives, the elected chamber,"
                            + " from the Council's English page of members of parliament, with governorate and"
                            + " district; loaded as politically exposed persons, so not published on the"
                            + " public site.";
            case TZ_BUNGE ->
                    "Sitting members of Tanzania's National Assembly, the Bunge, from the members"
                            + " table of the Assembly's Polis portal, with constituency, party and kind of"
                            + " seat; loaded as politically exposed persons, so not published on the public"
                            + " site.";
            case ZW_PARLIAMENT ->
                    "Sitting members of both houses of the Parliament of Zimbabwe, the National"
                            + " Assembly and the Senate, from the member API of Parliament's e-portal, with"
                            + " kind of seat, constituency, party and, where given, date and place of birth;"
                            + " loaded as politically exposed persons, so not published on the public site.";
            case ZM_NATIONAL_ASSEMBLY ->
                    "Members of the National Assembly of Zambia from the Assembly's paged list of"
                            + " members of parliament, by name; loaded as politically exposed persons, so not"
                            + " published on the public site.";
            case PS_TERRORISTS ->
                    "Palestine's national list of individuals and entities designated as terrorists"
                            + " under UN Security Council resolution 1373, published in Arabic by the"
                            + " Committee for the Implementation of UN Security Council Resolutions, with"
                            + " Hebrew and English spellings, identity documents, dates of birth and the"
                            + " groups people are linked to.";
            case SA_SHURA ->
                    "Members of Saudi Arabia's Shura Council from the Council's English page of"
                            + " leadership and members, with the Speaker, Vice Speaker and Assistant Speaker"
                            + " and each member's title; loaded as politically exposed persons, so not"
                            + " published on the public site.";
            case AE_CABINET ->
                    "Members of the Cabinet of the United Arab Emirates, the Prime Minister, deputy"
                            + " prime ministers, ministers and ministers of state, from the Ministry of"
                            + " Cabinet Affairs page of Cabinet members, with their offices; loaded as"
                            + " politically exposed persons, so not published on the public site.";
            case DZ_COUNCIL_NATION ->
                    "Sitting members of Algeria's Council of the Nation, the upper house of"
                            + " Parliament, from the Council's paged Arabic list of current members, with"
                            + " parliamentary group or presidential third and offices held in the Council;"
                            + " loaded as politically exposed persons, so not published on the public site.";
            case UY_PARLAMENTO ->
                    "Legislators in office in Uruguay's General Assembly, senators and "
                            + "representatives, titular members and the alternates sitting in their place, with "
                            + "chamber, department, office and party; loaded as politically exposed persons, so "
                            + "not published on the public site.";
            case PA_ASAMBLEA ->
                    "Deputies of Panama's National Assembly, with party, province, electoral circuit "
                            + "and alternates; loaded as politically exposed persons, so not published on the "
                            + "public site.";
            case BO_SENADO ->
                    "Sitting titular senators of Bolivia's Chamber of Senators, with date and place "
                            + "of birth and party; loaded as politically exposed persons, so not published on "
                            + "the public site.";
            case KZ_KURULTAI ->
                    "Deputies of the Kurultai, the unicameral parliament that replaced Kazakhstan's "
                            + "Mazhilis and Senate under the Constitution in force since 1 July 2026, with "
                            + "names in Latin and Cyrillic script, position, committee, party and region; "
                            + "loaded as politically exposed persons, so not published on the public site.";
            case MD_PROCUREMENT_BAN ->
                    "Companies Moldova's Public Procurement Agency bars from public procurement "
                            + "(lista de interdicţie), with address, administrator and founders, the Agency's "
                            + "decision, the ground, the date of entry and the date the listing ends.";
            case MC_CONSEIL_NATIONAL ->
                    "Members of Monaco's National Council, the Principality's parliament, with their "
                            + "office in the Council and political group; loaded as politically exposed "
                            + "persons, so not published on the public site.";
            case DE_BFV_BANNED_ORGS ->
                    "Organisations banned in Germany under the Associations Act in the field of "
                            + "foreign-related extremism (the PKK and its successor bodies, DHKP-C, Samidoun "
                            + "and others), as listed by the Federal Office for the Protection of the "
                            + "Constitution, with other names, the date the ban took effect and its grounds.";
            case EU_COR_MEMBERS ->
                    "Members and alternate members of the European Committee of the Regions, the EU's "
                            + "assembly of regional and local elected representatives, with the member state "
                            + "each represents, the regional or local mandate held and the political group; "
                            + "loaded as politically exposed persons, so not published on the public site.";
            case EU_EDES ->
                    "Economic operators excluded from EU funds or given a financial penalty whose "
                            + "cases the European Commission publishes in its Early Detection and Exclusion "
                            + "System, with address, country, period and grounds.";
            case CH_FINMA_RULINGS ->
                    "People and companies named in the final rulings FINMA publishes under Article 34 "
                            + "FINMASA, most of them cease and desist orders against unauthorised financial "
                            + "activity, with the date of the ruling.";
            case US_TN_TERMINATED_PROVIDERS ->
                    "People and businesses the Tennessee Division of TennCare has terminated from "
                            + "its Medicaid program, with NPI, effective date and reason.";
            case US_ORI_ADMIN_ACTIONS ->
                    "Researchers the HHS Office of Research Integrity has found to have committed "
                            + "research misconduct and who are under PHS administrative actions, such as "
                            + "debarment from federal funding or exclusion from PHS advisory service, with "
                            + "the date each action runs until.";
            case US_FDIC_FAILED_BANKS ->
                    "FDIC-insured banks that have failed since October 2000, with city and state, "
                            + "FDIC certificate number, closing date, acquiring institution and fund; trade "
                            + "names become aliases.";
            case US_STATE_SENIOR_OFFICIALS ->
                    "Senior officials and envoys of the U.S. Department of State from the "
                            + "Department's biographies collection, with position and bureau or office; "
                            + "loaded as politically exposed persons, so not published on the public site.";
            case US_DEA_FUGITIVES ->
                    "Fugitives the U.S. Drug Enforcement Administration seeks for alleged federal "
                            + "violations, with the violations and a link to each fugitive's page.";
            case US_CO_MEDICAID_TERMINATIONS ->
                    "People and businesses the Colorado Department of Health Care Policy and "
                            + "Financing has terminated for cause from Health First Colorado (Medicaid), with "
                            + "doing-business-as name, NPI, termination authority and effective date.";
            case US_KS_MEDICAID_TERMINATIONS ->
                    "People and businesses the Kansas Department of Health and Environment has "
                            + "terminated from the Kansas Medical Assistance Program (Medicaid), with "
                            + "provider type, KMAP provider numbers, NPI, termination date and reason.";
            case US_MA_MASSHEALTH_EXCLUSIONS ->
                    "People and businesses suspended or excluded from MassHealth (Massachusetts "
                            + "Medicaid), with provider type, NPI or MassHealth unique id, reason and "
                            + "effective date.";
            case US_OH_MEDICAID_EXCLUSIONS ->
                    "Individuals and organisations the Ohio Department of Medicaid has excluded, "
                            + "suspended or terminated, with date of birth or address, NPI, Medicaid provider "
                            + "ids, status, action date and provider type.";
            case US_SEC_LITIGATION ->
                    "Companies and people named as defendants in the SEC's litigation releases on "
                            + "the civil actions it brings in federal court, from 1995 on, with the release "
                            + "numbers, dates and links; relief defendants are left out.";
            case PL_SENATE ->
                    "Senators of the Republic of Poland of the current term from the Senate's list of "
                            + "senators, with photo; loaded as politically exposed persons, so not published on the "
                            + "public site.";
            case NL_SENATE ->
                    "Members of the Dutch Senate (Eerste Kamer) from the Senate's page of all members, with "
                            + "date of birth, parliamentary group and photo; loaded as politically exposed persons, so "
                            + "not published on the public site.";
            case DE_BUNDESRAT ->
                    "Members and deputy members of the German Bundesrat from the Bundesrat's members page, "
                            + "with state, government offices, party and photo; loaded as politically exposed persons, "
                            + "so not published on the public site.";
            case LI_LANDTAG ->
                    "Members and deputy members of the Landtag of Liechtenstein from the Landtag's members "
                            + "page, with electoral district, party, office, gender and photo; loaded as politically "
                            + "exposed persons, so not published on the public site.";
            case SM_CONSIGLIO_GRANDE_E_GENERALE ->
                    "Members of San Marino's Great and General Council, the two Captains Regent among them, "
                            + "from the Council's list of members, with office, parliamentary group and photo; loaded "
                            + "as politically exposed persons, so not published on the public site.";
            case AD_CONSELL_GENERAL ->
                    "The 28 members of Andorra's General Council from the Council's page of current "
                            + "councillors, with office, gender and photo; loaded as politically exposed persons, so "
                            + "not published on the public site.";
            case BY_COUNCIL_OF_THE_REPUBLIC ->
                    "Members of the Council of the Republic of Belarus from the Council's English list of "
                            + "senators, with committee posts, how each was elected or appointed, and photo; loaded as "
                            + "politically exposed persons, so not published on the public site.";
            case RU_FEDERATION_COUNCIL ->
                    "Members of Russia's Federation Council from the Council's English members page, with the "
                            + "region each represents as the Council names it; loaded as politically exposed persons, "
                            + "so not published on the public site.";
            case AZ_MILLI_MAJLIS ->
                    "Deputies of Azerbaijan's parliament, the Milli Məclis, from the parliament's list of "
                            + "deputies, with electoral district, photo and gender read from the patronymic; loaded as "
                            + "politically exposed persons, so not published on the public site.";
            case TM_MEJLIS ->
                    "Deputies of the current convocation of Turkmenistan's parliament, the Mejlis, from the "
                            + "Mejlis's convocation page, with region and electoral district; loaded as politically "
                            + "exposed persons, so not published on the public site.";
            case TJ_MAJLISI_MILLI ->
                    "Members of the Majlisi milli, the upper chamber of Tajikistan's parliament (Majlisi "
                            + "Olii), seventh convocation 2025-2030, from the chamber's members page, with the chair "
                            + "and deputy chairs marked and photo; loaded as politically exposed persons, so not "
                            + "published on the public site.";
            case RW_PARLIAMENT ->
                    "Senators and deputies of the Parliament of Rwanda from the Parliament's member page, "
                            + "with chamber, bureau or committee position, gender and photo; loaded as politically "
                            + "exposed persons, so not published on the public site.";
            case GH_PARLIAMENT ->
                    "Members of the Parliament of Ghana from the Parliament's member list, with constituency, "
                            + "party and photo; loaded as politically exposed persons, so not published on the public "
                            + "site.";
            case LK_PARLIAMENT ->
                    "Members of the Parliament of Sri Lanka from the Parliament's directory of members, with "
                            + "ministerial office, political party, electoral district or National List and photo; "
                            + "loaded as politically exposed persons, so not published on the public site.";
            case TT_PARLIAMENT ->
                    "Members of the current (13th Republican) Parliament of Trinidad and Tobago, "
                            + "representatives and senators including temporary senators, from the Parliament's paged "
                            + "member list, with party, constituency and current or former status; loaded as "
                            + "politically exposed persons, so not published on the public site.";
            case CI_SENATE ->
                    "The President and senators of the second legislature of the Senate of Côte d'Ivoire, "
                            + "from the Senate's list of senators, with photos; loaded as politically exposed persons, "
                            + "so not published on the public site.";
            case TD_SENATE ->
                    "The senators of the Senate of Chad, from the data block behind the Senate's map of "
                            + "senators, with sex, date and place of birth; loaded as politically exposed persons, so "
                            + "not published on the public site.";
            case TL_PARLAMENTO_NACIONAL ->
                    "Members of the National Parliament of Timor-Leste in the current legislature "
                            + "(2023–2028), from the Parliament's page of parliamentary groups, with party; loaded as "
                            + "politically exposed persons, so not published on the public site.";
            case SB_NATIONAL_PARLIAMENT ->
                    "Members of the National Parliament of Solomon Islands for 2024-2028, from the "
                            + "Parliament's list of current members, with constituency; members who died in office are "
                            + "marked deceased; loaded as politically exposed persons, so not published on the public "
                            + "site.";
            case QA_SHURA_COUNCIL ->
                    "The Speaker, Deputy Speaker and members of Qatar's Shura Council for the current "
                            + "session, from the Council's page of its President and members; loaded as politically "
                            + "exposed persons, so not published on the public site.";
            case MO_LEGISLATIVE_ASSEMBLY ->
                    "Deputies of the 8th Legislative Assembly of Macao, elected by direct or indirect "
                            + "suffrage or appointed by the Chief Executive, from the Assembly's Portuguese page of "
                            + "deputies, with names in Latin script and Chinese; loaded as politically exposed persons, "
                            + "so not published on the public site.";
            case VU_PARLIAMENT ->
                    "Members of the Parliament of Vanuatu in every legislature from the 1st (1980) to the "
                            + "current 14th, from the Parliament's page of legislatures, one record per member with the "
                            + "legislatures they sat in; loaded as politically exposed persons, so not published on the "
                            + "public site.";
            case CM_NATIONAL_ASSEMBLY ->
                    "Members of the 10th legislature of the National Assembly of Cameroon, from the "
                            + "Assembly's paged list of members, with party and region and committee; loaded as "
                            + "politically exposed persons, so not published on the public site.";
            case GG_DISQUALIFIED_DIRECTORS ->
                    "Company directors disqualified by the Royal Court of Guernsey on the application of the "
                            + "Guernsey Financial Services Commission or the Registrar of Companies, from the Guernsey "
                            + "Registry's table, with the date, period and end of each disqualification.";
            case HK_ICAC_WANTED ->
                    "People on the main wanted list of Hong Kong's Independent Commission Against Corruption, "
                            + "with English names as aliases, photos and a link to each case page.";
            case UK_NCA_MOST_WANTED ->
                    "People on the UK National Crime Agency's most wanted list, with what each is wanted for, "
                            + "a photo and a link to the person's page.";
            case US_SECRET_SERVICE_WANTED ->
                    "Fugitives on the U.S. Secret Service's most wanted list, with any reward offered, a "
                            + "photo and a link to each fugitive's page.";
            case US_ICE_MOST_WANTED ->
                    "Active fugitives on U.S. Immigration and Customs Enforcement's most wanted list, with "
                            + "the charges they are wanted for, whether a reward is offered, a photo and a link to each "
                            + "fugitive's page.";
            case US_FINCEN_ENFORCEMENT ->
                    "Banks, casinos, money services businesses and other financial institutions, and the "
                            + "people who ran them, that the U.S. Financial Crimes Enforcement Network has penalised "
                            + "under the Bank Secrecy Act since 1999, one record per subject with each action's date, "
                            + "matter number and order.";
            case LU_CSSF_SANCTIONS ->
                    "Companies named in the administrative sanctions and measures published by Luxembourg's "
                            + "financial regulator, the Commission de Surveillance du Secteur Financier, one record per "
                            + "company with each publication; publications against unnamed persons are left out.";
            case US_CFTC_ENFORCEMENT ->
                    "People and companies named in the case documents of the U.S. Commodity Futures Trading "
                            + "Commission's enforcement actions (complaints, consent and administrative orders, "
                            + "judgments), one record per party with each document's date, type, press release and "
                            + "link.";
            case YE_HOUSE_OF_REPRESENTATIVES ->
                    "Members of Yemen's House of Representatives from the member posts on the House's "
                            + "website, with political bloc, constituency, governorate, committee and photo; loaded as "
                            + "politically exposed persons, so not published on the public site.";
            case HK_PRINCIPAL_OFFICIALS ->
                    "Principal Officials of the Hong Kong SAR (secretaries of departments and their deputies, "
                            + "directors of bureaux, and heads of ICAC, police, audit, immigration and customs) from "
                            + "the GovHK directory page; loaded as politically exposed persons, so not published on the "
                            + "public site.";
            case UK_INVESTMENT_BANS ->
                    "Organisations subject to the sectoral financial and investment restrictions of the "
                            + "Russia (Sanctions) (EU Exit) Regulations 2019 (Part 3 Chapter 2 and Schedule 2), such as "
                            + "restrictions on dealing in their transferable securities or granting them loans, with "
                            + "their historic group id and UK Sanctions List id.";
            case LI_POSTING_VIOLATIONS ->
                    "Businesses, and the natural persons responsible for them, with a legally binding "
                            + "decision for violating Liechtenstein's Posting of Workers Act (Entsendegesetz), "
                            + "published under its Art. 9, with the date the decision became binding, the business "
                            + "address and the provision violated.";
            case BE_FLEMISH_PARLIAMENT ->
                    "Current members of the Flemish Parliament, from the Parliament's open data service "
                            + "listing members by electoral district, with political group, district and community- "
                            + "senator flag; loaded as politically exposed persons, so not published on the public "
                            + "site.";
            case SO_SENATE ->
                    "Senators of the Upper House of the Federal Parliament of Somalia, from the Senate's page "
                            + "of senators, with federal member state, leadership office and date of birth where "
                            + "unambiguous; loaded as politically exposed persons, so not published on the public site.";
            case BF_LEGISLATIVE_ASSEMBLY ->
                    "Deputies of Burkina Faso's Legislative Assembly of the People, from the Assembly's list "
                            + "of deputies, with the President's office marked; loaded as politically exposed persons, "
                            + "so not published on the public site.";
            case AZ_DOMESTIC_SANCTIONS ->
                    "People on Azerbaijan's domestic targeted financial sanctions list, published by the "
                            + "State Security Service as an XML file in the UN list's layout, with the name in Latin "
                            + "capitals and in Azerbaijani and the date of birth.";
            case CZ_NATIONAL_SANCTIONS ->
                    "People and organisations on the Czech national sanctions list, kept by the Ministry of "
                            + "Foreign Affairs under Act No. 1/2023 Coll. on restrictive measures, from its open-data "
                            + "CSV; only entries in force are kept, with spellings in several scripts, date of birth, "
                            + "nationality, the government resolution and the measures imposed.";
            case HK_CEDB_SANCTIONS ->
                    "People and entities subject to targeted financial sanctions in Hong Kong under "
                            + "regulations made under the United Nations Sanctions Ordinance (Cap. 537), one XML file "
                            + "per UN sanctions regime published by the Commerce and Economic Development Bureau on "
                            + "DATA.GOV.HK, with aliases, addresses, dates and places of birth, documents and the UN "
                            + "reference number.";
            case US_BIS_REQUESTERS ->
                    "Companies and other parties that U.S. persons have reported to the Bureau of Industry "
                            + "and Security's Office of Antiboycott Compliance as having made a boycott-related "
                            + "request, from its Requester List CSV, with the requester's country and the month listed.";
            case DK_PEP_LIST ->
                    "The list of politically exposed persons that Finanstilsynet keeps under the Danish "
                            + "anti-money laundering act, current and former, with position and date of birth, plus "
                            + "the Faroese and Greenlandic lists when they can be read; not published on the public "
                            + "site.";
            case LT_SOE_MANAGERS ->
                    "Chief executives, board members, supervisory council members and executive board members "
                            + "of Lithuania's state-owned enterprises, from the Governance Coordination Centre's open "
                            + "data workbook, with company, company code, shareholding ministry, board position code "
                            + "and term; loaded as politically exposed persons, so not published on the public site.";
            case LU_MAYORS_ALDERMEN ->
                    "Mayors and aldermen of Luxembourg's 100 communes since the 2023 communal elections, from "
                            + "the Ministry of Home Affairs' open dataset, with commune, mandate, sex and mandate "
                            + "dates, current and ended mandates; loaded as politically exposed persons, so not "
                            + "published on the public site.";
            case GA_SENATE ->
                    "Senators of Gabon from the Senate website's API, those of the sixth legislature and of "
                            + "the transition Senate, with office, date and place of birth, province, department, "
                            + "party, parliamentary group and photo; loaded as politically exposed persons, so not "
                            + "published on the public site.";
            case GA_NATIONAL_ASSEMBLY ->
                    "Deputies of the National Assembly of Gabon (14th legislature) from the Assembly "
                            + "website's API, with photo; loaded as politically exposed persons, so not published on "
                            + "the public site.";
            case CM_SENATE ->
                    "Senators of Cameroon from the Senate's page of senators, with office, committee seats "
                            + "and photo, those who have died marked deceased; loaded as politically exposed persons, "
                            + "so not published on the public site.";
            case KY_GRAND_COURT_JUDGES ->
                    "Sitting and former judges of the Grand Court of the Cayman Islands from the courts' page "
                            + "of Grand Court judges, with photo; loaded as politically exposed persons, so not "
                            + "published on the public site.";
            case KE_HIGH_COURT_JUDGES ->
                    "Judges of the High Court of Kenya, the Principal Judge included, from the Judiciary's "
                            + "page of High Court judges, with photo; loaded as politically exposed persons, so not "
                            + "published on the public site.";
            case US_SC_MEDICAID_EXCLUSIONS ->
                    "People and businesses the South Carolina Department of Health and Human Services lists "
                            + "as excluded from or terminated for cause in the state's Medicaid program, with NPI, "
                            + "city, state, last known profession or provider type, action and action date.";
            case US_ND_MEDICAID_EXCLUSIONS ->
                    "People and businesses North Dakota Health and Human Services has excluded from its "
                            + "Medicaid program, including Qualified Service Providers, with NPI, licence number, city, "
                            + "state, provider type, exclusion date and reason.";
            case US_IN_MEDICAID_TERMINATIONS ->
                    "People and businesses whose enrolment in Indiana Medicaid and CHIP the Office of "
                            + "Medicaid Policy and Planning has terminated for cause, historical and current, with NPI, "
                            + "service locations and termination date; OMPP notes it is not an ongoing exclusion list.";
            case US_WY_MEDICAID_EXCLUSIONS ->
                    "People and businesses the Wyoming Department of Health has excluded from Wyoming "
                            + "Medicaid, from the monthly exclusion list PDF, with provider type, provider or licence "
                            + "number, city, state and exclusion date.";
            case RU_STATE_DUMA ->
                    "Deputies of Russia's State Duma in the current convocation from the Duma's data file, "
                            + "with the Duma's own description of how each was elected or the office held, faction, "
                            + "region and committee and commission posts; loaded as politically exposed persons, so not "
                            + "published on the public site.";
            case ID_DPD ->
                    "Current and former members of Indonesia's Regional Representative Council (Dewan "
                            + "Perwakilan Daerah) since 2004 from the DPD's public member profile API, with date and "
                            + "place of birth and each term served with the province represented; loaded as politically "
                            + "exposed persons, so not published on the public site.";
            case SN_NATIONAL_ASSEMBLY ->
                    "Active deputies of Senegal's National Assembly from the Vie publique Sénégal portal, "
                            + "with gender, date and place of birth, the electoral list and constituency each was "
                            + "elected on, party or coalition and parliamentary group; loaded as politically exposed "
                            + "persons, so not published on the public site.";
            case FM_CONGRESS ->
                    "Senators of the Congress of the Federated States of Micronesia from the members page of "
                            + "the latest Congress on the Congress website, with office (Speaker, Vice Speaker, Floor "
                            + "Leader) or state represented and photo; loaded as politically exposed persons, so not "
                            + "published on the public site.";
            case CI_NATIONAL_ASSEMBLY ->
                    "Deputies of the National Assembly of Côte d'Ivoire from the Assembly's list of deputies "
                            + "(PDF), with constituency and its communes, group or party, and date and place of birth; "
                            + "loaded as politically exposed persons, so not published on the public site.";
            case KE_COURT_OF_APPEAL_JUDGES ->
                    "Judges of the Court of Appeal of Kenya, the President-Elect included, from the "
                            + "Judiciary's page of Court of Appeal judges, with photo; loaded as politically exposed "
                            + "persons, so not published on the public site.";
            case KE_ENVIRONMENT_LAND_COURT_JUDGES ->
                    "Judges of Kenya's Environment and Land Court, the Presiding Judge included, from the "
                            + "Judiciary's page of Environment and Land Court judges, with photo; loaded as politically "
                            + "exposed persons, so not published on the public site.";
            case KE_EMPLOYMENT_LABOUR_COURT_JUDGES ->
                    "Judges of Kenya's Employment and Labour Relations Court, the Principal Judge included, "
                            + "from the Judiciary's page of the court's judges, with photo; loaded as politically "
                            + "exposed persons, so not published on the public site.";
            case KY_COURT_OF_APPEAL_JUDGES ->
                    "Sitting and former judges of the Court of Appeal of the Cayman Islands from the courts' "
                            + "page of Court of Appeal judges, with position and photo; loaded as politically exposed "
                            + "persons, so not published on the public site.";
            case KY_MAGISTRATES ->
                    "Sitting and former magistrates of the Summary Court of the Cayman Islands from the "
                            + "courts' page of magistrates, with position and photo; loaded as politically exposed "
                            + "persons, so not published on the public site.";
            case CA_FOREIGN_HEADS_OF_MISSION ->
                    "Heads of the foreign diplomatic missions accredited to Canada (ambassadors, high "
                            + "commissioners, chargés d'affaires) with title, mission and sending country, and their "
                            + "spouses, from the Office of Protocol's page of heads of mission; loaded as politically "
                            + "exposed persons and relatives, so not published on the public site.";
            case CN_NPC_DEPUTIES ->
                    "Deputies to the 14th National People's Congress of China, with delegation and, where the "
                            + "page marks it, gender, from the NPC's index of delegations and each delegation's page; "
                            + "names in Chinese script; loaded as politically exposed persons, so not published on the "
                            + "public site.";
            case LT_ILLEGAL_GAMBLING ->
                    "Companies the Lithuanian Gambling Supervisory Authority lists as illegal gambling "
                            + "operators, with the internet domains blocked by court ruling, the rulings and the other "
                            + "companies named with them; domains with no named operator are listed under the domain.";
            case US_NE_MEDICAID_EXCLUSIONS ->
                    "People and organisations the Nebraska Department of Health and Human Services has "
                            + "excluded or terminated from Nebraska Medicaid, from the excluded providers PDF, with "
                            + "NPI, provider type, reason, sanction and sanction type, effective date and date added.";
            case US_DE_SANCTIONED_PROVIDERS ->
                    "People and businesses on the Delaware Medicaid Sanctioned Provider Report, sanctioned by "
                            + "Delaware Medicaid, the HHS Office of Inspector General, Delaware licensing boards or "
                            + "other states' Medicaid agencies, with NPI, licence and DEA numbers, effective and "
                            + "reinstated dates and comments.";
            case UK_PSC_LINKED ->
                    "UK companies that are not listed themselves but that a sanctioned party "
                            + "controls, directly or through other UK companies, according to the "
                            + "Companies House register of people with significant control: more "
                            + "than half of the shares or votes, or the right to appoint the board.";
            case BR_SLAVE_LABOUR ->
                    "Brazil's register of employers found keeping workers in conditions analogous to"
                            + " slavery, published by the Ministry of Labour and Employment after a labour "
                            + "inspection and a final administrative decision.";
        };
    }
}
