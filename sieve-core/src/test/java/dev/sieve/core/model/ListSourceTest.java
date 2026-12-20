package dev.sieve.core.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class ListSourceTest {

    @ParameterizedTest
    @CsvSource({
        "OFAC_SDN, OFAC SDN",
        "OFAC_NONSDN, OFAC Non-SDN",
        "US_TRADE_CSL, US Trade CSL",
        "US_BIS_ENTITY, US BIS Entity List",
        "US_BIS_MEU, US BIS MEU",
        "EU_CONSOLIDATED, EU Consolidated",
        "EU_SANCTIONS_MAP, EU Sanctions Map",
        "EU_TRAVEL_BANS, EU Travel Bans",
        "EU_JOURNAL, EU Journal",
        "UN_CONSOLIDATED, UN Consolidated",
        "UK_HMT, UK HMT",
        "CA_CONSOLIDATED, Canada Consolidated",
        "CH_SECO, CH SECO",
        "AU_DFAT, AU DFAT",
        "FR_TRESOR, FR Trésor",
        "BE_FOD, BE FOD",
        "NZ_RUSSIA, NZ Russia",
        "JP_MOF, JP MoF",
        "TR_MASAK, TR MASAK",
        "PL_MSWIA, PL MSWiA",
        "IL_WMD_TERROR, IL WMD/Terror",
        "MD_TERROR, MD Terror",
        "MC_FUND_FREEZING, MC Fund Freezing",
        "UA_NSDC, UA NSDC",
        "QA_NCTC, QA NCTC",
        "ZA_FIC, ZA FIC",
        "LV_FIU, LV FIU",
        "AR_REPET, AR RePET",
        "IN_MHA, IN MHA",
        "IN_MHA_ORG, IN MHA Organisations",
        "US_FBI_WANTED, US FBI Wanted",
        "EU_MOST_WANTED, EU Most Wanted",
        "WB_DEBARRED, World Bank Debarred",
        "WIKIDATA_PEP, Wikidata PEPs",
        "GLEIF_STATE_OWNED, GLEIF State-Owned",
        "GLEIF_SANCTION_LINKED, GLEIF Sanction-Linked",
        "US_HHS_LEIE, US HHS-OIG LEIE",
        "TW_SHTC, TW SHTC",
        "CA_LISTED_TERRORISTS, CA Listed Terrorists",
        "NL_TERRORISM, NL Terrorism List",
        "SA_PCCT, SA PCCT",
        "IQ_AML, IQ AML",
        "LT_ENTRY_BAN, LT Entry Bans",
        "BR_SLAVE_LABOUR, BR Slave Labour Register",
        "IL_NBCTF_CRYPTO, IL NBCTF Crypto Seizures",
        "UK_PSC_LINKED, UK PSC Sanction-Linked",
        "PL_GIIF, PL GIIF Restrictive Measures",
        "UK_PROSCRIBED, UK Proscribed Organisations",
        "AU_LISTED_TERRORISTS, AU Listed Terrorist Organisations",
        "NZ_DESIGNATED_TERRORISTS, NZ Designated Terrorist Entities",
        "BR_CEIS, BR CEIS",
        "UK_DISQUALIFIED_DIRECTORS, UK Disqualified Directors",
        "CZ_TERRORISTS, CZ Terrorist List",
        "US_SAM_EXCLUSIONS, US SAM Exclusions",
        "US_STATE_FTO, US State FTO",
        "US_STATE_TEL, US State TEL",
        "JP_METI_EUL, JP METI End User List",
        "BR_CNEP, BR CNEP",
        "BR_TCU_INIDONEOS, BR TCU Inidoneos",
        "BR_TCU_INABILITADOS, BR TCU Inabilitados",
        "EU_ESMA_SANCTIONS, EU ESMA Sanctions",
        "EU_ESMA_SUSPENSIONS, EU ESMA Suspensions",
        "UA_GUR, UA GUR War and Sanctions",
        "IDB_SANCTIONS, IDB Sanctions",
        "KE_FRC, KE FRC",
        "NG_NIGSAC, NG NIGSAC",
        "ID_DTTOT, ID DTTOT",
        "TN_CNLCT, TN CNLCT",
        "TH_AMLO, TH AMLO",
        "AU_SANCTIONED_SPONSORS, AU Sanctioned Sponsors",
        "IN_NSE_DEBARRED, IN NSE Debarred",
        "CH_FINMA_WARNING, CH FINMA Warning List",
        "TR_SPK_TRADING_BANS, TR SPK Trading Bans",
        "PL_POLICE_WANTED, PL Police Wanted",
        "UK_PARLIAMENT, UK Parliament Members",
        "CIA_WORLD_LEADERS, CIA World Leaders",
        "US_STATE_LEGISLATORS, US State Legislators",
        "FR_ELECTED_OFFICIALS, FR Elected Officials",
        "BR_PEP, BR PEP",
        "US_CONGRESS, US Congress Members",
        "EU_PARLIAMENT, European Parliament Members",
        "US_UFLPA_ENTITY_LIST, US UFLPA Entity List",
        "DE_BUNDESTAG, German Bundestag Members",
        "CA_HOUSE_OF_COMMONS, Canada House of Commons Members",
        "UA_VERKHOVNA_RADA, Ukraine Verkhovna Rada Members",
        "PL_SEJM, Poland Sejm Members",
        "NO_STORTING, Norway Storting Members",
        "LT_SEIMAS, Lithuania Seimas Members",
        "CH_PARLIAMENT, Switzerland Federal Assembly and Federal Council Members",
        "NL_TWEEDE_KAMER, Netherlands House of Representatives Members",
        "BR_CAMARA, Brazil Chamber of Deputies Members",
        "DK_FOLKETING, Denmark Folketing Members and Ministers",
        "SE_RIKSDAG, Sweden Riksdag Members",
        "IE_OIREACHTAS, Ireland Oireachtas Members",
        "CL_CAMARA, Chile Chamber of Deputies Members",
        "CZ_CHAMBER_OF_DEPUTIES, Czech Chamber of Deputies Members",
        "BR_SENADO, Brazil Federal Senate Members",
        "IS_ALTHINGI, Iceland Althingi Members",
        "TW_LEGISLATIVE_YUAN, Taiwan Legislative Yuan Members",
        "BE_CHAMBER, Belgian Chamber of Representatives Members",
        "AR_SENADO, Argentina National Senate Members",
        "JP_SHUGIIN, Japan House of Representatives Members",
        "JP_SANGIIN, Japan House of Councillors Members",
        "HR_SABOR, Croatian Parliament Members",
        "BG_NATIONAL_ASSEMBLY, Bulgaria National Assembly Members",
        "EE_RIIGIKOGU, Estonia Riigikogu Members",
        "LU_CHAMBER, Luxembourg Chamber of Deputies Members",
        "RO_SENAT, Romania Senate Members",
        "NI_ASSEMBLY, Northern Ireland Assembly Members",
        "RS_NATIONAL_ASSEMBLY, Serbia National Assembly Members",
        "KE_NATIONAL_ASSEMBLY, Kenya National Assembly Members",
        "GB_SCOTTISH_PARLIAMENT, Scottish Parliament Members",
        "KE_SENATE, Kenya Senate Members",
        "BA_PARLIAMENT, Bosnia and Herzegovina House of Representatives Members",
        "IT_SENATO, Italy Senate Members",
        "CO_SENADO, Colombia Senate Members",
        "BO_DIPUTADOS, Bolivia Chamber of Deputies Members",
        "US_OCC_ENFORCEMENT, US OCC Enforcement Actions",
        "US_FED_ENFORCEMENT, US Federal Reserve Enforcement Actions",
        "INTERPOL_RED, INTERPOL Red Notices",
        "US_PA_MEDICHECK, US Pennsylvania Medicheck List",
        "US_AR_MEDICAID_EXCLUSIONS, US Arkansas Excluded Provider List",
        "IN_LOK_SABHA, India Lok Sabha Members",
        "US_NY_OMIG_EXCLUSIONS, US New York OMIG Exclusions",
        "US_KY_MEDICAID_TERMINATIONS, US Kentucky Medicaid Terminations",
        "US_MD_SANCTIONED_PROVIDERS, US Maryland Sanctioned Providers",
        "ADB_SANCTIONS, ADB Sanctions",
        "AFDB_DEBARRED, AfDB Debarred",
        "BR_BCB_DISQUALIFIED, BR Central Bank Disqualified Persons",
        "BR_BCB_PROHIBITED, BR Central Bank Prohibited Auditors",
        "UA_SFMS, UA SFMS Terrorist List",
        "EG_TERRORISTS, EG Terrorist Entities and Terrorists",
        "DE_BKA_WANTED, Germany BKA Wanted Persons",
        "NL_MOST_WANTED, Netherlands Police Most Wanted",
        "US_STATE_CUBA, US State Cuba Restricted and Prohibited Accommodations Lists",
        "US_STATE_KLEPTO, US State Anti-Kleptocracy and Human Rights Visa Restrictions",
        "US_SEC_PAUSE, US SEC Public Alert: Unregistered Soliciting Entities",
        "US_SEC_HARMED_INVESTORS, US SEC Distributions to Harmed Investors",
        "MY_BNM_ALERT, MY BNM Financial Consumer Alert List",
        "SI_BUSINESS_RESTRICTIONS, SI KPK Business Restrictions",
        "US_MT_MEDICAID_EXCLUSIONS, US Montana Medicaid Exclusions",
        "US_VT_MEDICAID_EXCLUSIONS, US Vermont Medicaid Exclusions",
        "US_WA_MEDICAID_TERMINATIONS, US Washington Medicaid Terminations",
        "US_MO_MEDICAID_SANCTIONS, US Missouri Medicaid Sanctions",
        "US_MI_MEDICAID_SANCTIONS, US Michigan Sanctioned Provider List",
        "US_PLUM_BOOK, US PLUM Policy and Supporting Positions",
        "ES_CONGRESO, Spain Congress of Deputies Members",
        "ES_SENADO, Spain Senate Members",
        "RO_CDEP, Romania Chamber of Deputies Members",
        "LV_SAEIMA, Latvia Saeima Members",
        "GR_PARLIAMENT, Hellenic Parliament Members",
        "FI_EDUSKUNTA, Finland Eduskunta Members",
        "MT_PARLAMENT, Malta Parliament Members",
        "CY_PARLIAMENT, Cyprus House of Representatives Members",
        "SI_DZ, Slovenia National Assembly Members",
        "ZA_PARLIAMENT, South Africa Parliament Members",
        "AR_DIPUTADOS, Argentina Chamber of Deputies Members",
        "NZ_PARLIAMENT, New Zealand Parliament Members",
        "AU_PARLIAMENT, Australia Parliament Members",
        "PH_SENATE, Philippines Senate Members",
        "EBRD_INELIGIBLE, EBRD Ineligible Entities",
        "MY_SC_INVESTOR_ALERT, MY SC Investor Alert List",
        "MY_SC_AOB, MY SC AOB Sanctions",
        "EE_INTERNATIONAL_SANCTIONS, EE Government Sanctions",
        "US_CBP_WRO, US CBP Withhold Release Orders and Findings",
        "PARIS_MOU_BANNED, Paris MoU Banned Ships",
        "TOKYO_MOU_DETENTION, Tokyo MoU Detention List",
        "BLACK_SEA_MOU_DETENTION, Black Sea MoU Detention List",
        "AT_NATIONALRAT, Austria Nationalrat Members",
        "TR_TBMM, Türkiye Grand National Assembly Members",
        "CO_CAMARA, Colombia Chamber of Representatives Members",
        "CA_SENATE, Canada Senate Members",
        "PH_GPPB_BLACKLIST, Philippines GPPB Blacklist",
        "US_DC_EXCLUDED_PARTIES, US DC Excluded Parties List",
        "US_FDA_DISQUALIFIED_INVESTIGATORS, US FDA Disqualified Clinical Investigators",
        "US_BIS_ANTIBOYCOTT, US BIS Antiboycott Violations",
        "NO_NBIM_EXCLUSIONS, Norway NBIM Excluded Companies",
        "US_FINCEN_SPECIAL_MEASURES, US FinCEN Special Measures",
        "PY_CONGRESO, Paraguay Congress Members",
        "HN_CONGRESO, Honduras National Congress Deputies",
        "MN_STATE_GREAT_KHURAL, Mongolia State Great Khural Members",
        "KG_JOGORKU_KENESH, Kyrgyzstan Jogorku Kenesh Deputies",
        "UZ_SENATE, Uzbekistan Senate Members",
        "AL_KUVENDI, Albania Kuvendi Members",
        "ME_SKUPSTINA, Montenegro Parliament Members",
        "UZ_LEGISLATIVE_CHAMBER, Uzbekistan Legislative Chamber Members",
        "BT_NATIONAL_COUNCIL, Bhutan National Council Members",
        "MG_NATIONAL_ASSEMBLY, Madagascar National Assembly Members",
        "CD_NATIONAL_ASSEMBLY, DR Congo National Assembly Members",
        "MA_HOUSE_OF_REPRESENTATIVES, Morocco House of Representatives Members",
        "AU_VIC_PARLIAMENT, Parliament of Victoria Members",
        "PE_CONGRESO, Peru Congress Members",
        "PK_SENATE, Pakistan Senate Members",
        "NI_ASAMBLEA_NACIONAL, Nicaragua National Assembly Deputies",
        "BJ_NATIONAL_ASSEMBLY, Benin National Assembly Deputies",
        "SR_NATIONAL_ASSEMBLY, Suriname National Assembly Members",
        "KI_MANEABA, Kiribati Maneaba ni Maungatabu Members",
        "TN_CNRD, Tunisia National Council of Regions and Districts Members"
    })
    void shouldReturnCorrectDisplayName(String enumName, String expectedDisplay) {
        ListSource source = ListSource.valueOf(enumName);
        assertThat(source.displayName()).isEqualTo(expectedDisplay);
    }

    @ParameterizedTest
    @CsvSource({
        "ofac_sdn, OFAC_SDN",
        "ofac-sdn, OFAC_SDN",
        "OFAC SDN, OFAC_SDN",
        "eu-consolidated, EU_CONSOLIDATED",
        "uk-hmt, UK_HMT"
    })
    void shouldResolveFromString(String input, String expectedName) {
        assertThat(ListSource.fromString(input)).isEqualTo(ListSource.valueOf(expectedName));
    }

    @ParameterizedTest
    @ValueSource(strings = {"unknown", "OFAC", ""})
    void shouldThrowForUnknownValue(String value) {
        assertThatThrownBy(() -> ListSource.fromString(value))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown ListSource");
    }

    @ParameterizedTest
    @NullSource
    void shouldThrowForNullValue(String value) {
        assertThatThrownBy(() -> ListSource.fromString(value))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void shouldHaveExpectedValues() {
        assertThat(ListSource.values()).hasSize(198);
    }
}
