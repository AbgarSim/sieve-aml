package dev.sieve.core.model;

import java.util.Objects;

/**
 * Identifies the origin sanctions list for a {@link SanctionedEntity}.
 *
 * <p>Each value corresponds to a publicly available sanctions list maintained by a government or
 * international body.
 */
public enum ListSource {

    /** U.S. Office of Foreign Assets Control — Specially Designated Nationals list. */
    OFAC_SDN("OFAC SDN"),

    /** U.S. Office of Foreign Assets Control — Non-SDN lists (consolidated). */
    OFAC_NONSDN("OFAC Non-SDN"),

    /** U.S. Trade Consolidated Screening List. */
    US_TRADE_CSL("US Trade CSL"),

    /** U.S. Bureau of Industry and Security Entity List. */
    US_BIS_ENTITY("US BIS Entity List"),

    /** U.S. Bureau of Industry and Security Military End-User List. */
    US_BIS_MEU("US BIS MEU"),

    /** European Union Consolidated List of sanctions targets. */
    EU_CONSOLIDATED("EU Consolidated"),

    /** EU Sanctions Map — additional designations not in the consolidated list. */
    EU_SANCTIONS_MAP("EU Sanctions Map"),

    /** EU Travel Bans list. */
    EU_TRAVEL_BANS("EU Travel Bans"),

    /** EU Official Journal designations. */
    EU_JOURNAL("EU Journal"),

    /** United Nations Security Council Consolidated List. */
    UN_CONSOLIDATED("UN Consolidated"),

    /** UK HM Treasury sanctions list. */
    UK_HMT("UK HMT"),

    /** Canada consolidated sanctions list (SEMA, FACFOA, Terrorists). */
    CA_CONSOLIDATED("Canada Consolidated"),

    /** Switzerland SECO sanctions list. */
    CH_SECO("CH SECO"),

    /** Australia DFAT consolidated sanctions list. */
    AU_DFAT("AU DFAT"),

    /** France Trésor — Direction Générale du Trésor sanctions list. */
    FR_TRESOR("FR Trésor"),

    /** Belgium FOD/SPF sanctions list. */
    BE_FOD("BE FOD"),

    /** New Zealand Russia sanctions list. */
    NZ_RUSSIA("NZ Russia"),

    /** Japan Ministry of Finance sanctions list. */
    JP_MOF("JP MoF"),

    /** Turkey MASAK (Financial Crimes Investigation Board) sanctions list. */
    TR_MASAK("TR MASAK"),

    /** Poland MSWiA (Ministry of Interior) sanctions list. */
    PL_MSWIA("PL MSWiA"),

    /** Israel WMD and Terror sanctions list. */
    IL_WMD_TERROR("IL WMD/Terror"),

    /** Moldova national terrorism sanctions list. */
    MD_TERROR("MD Terror"),

    /** Monaco fund freezing sanctions list. */
    MC_FUND_FREEZING("MC Fund Freezing"),

    /** Ukraine NSDC (National Security and Defence Council) sanctions list. */
    UA_NSDC("UA NSDC"),

    /** Qatar NCTC (National Counter Terrorism Committee) sanctions list. */
    QA_NCTC("QA NCTC"),

    /** South Africa FIC (Financial Intelligence Centre) targeted financial sanctions. */
    ZA_FIC("ZA FIC"),

    /** Latvia FIU (Finanšu izlūkošanas dienests) national sanctions. */
    LV_FIU("LV FIU"),

    /**
     * Argentina RePET (Registro Público de Personas y Entidades vinculadas a actos de Terrorismo).
     */
    AR_REPET("AR RePET"),

    /** India Ministry of Home Affairs individual terrorists under UAPA. */
    IN_MHA("IN MHA"),

    /**
     * India Ministry of Home Affairs banned organisations under UAPA: the terrorist organisations
     * of the First Schedule and the unlawful associations declared under Section 3.
     */
    IN_MHA_ORG("IN MHA Organisations"),

    /** U.S. Federal Bureau of Investigation wanted persons. */
    US_FBI_WANTED("US FBI Wanted"),

    /** Europe's most wanted fugitives, published through Europol. */
    EU_MOST_WANTED("EU Most Wanted"),

    /** World Bank Group debarred firms and individuals. */
    WB_DEBARRED("World Bank Debarred"),

    /** Politically exposed persons from Wikidata. */
    WIKIDATA_PEP("Wikidata PEPs"),

    /** Companies consolidated by government entities, from the GLEIF LEI register. */
    GLEIF_STATE_OWNED("GLEIF State-Owned"),

    /** Companies consolidated by sanctioned parties, derived from the GLEIF LEI register. */
    GLEIF_SANCTION_LINKED("GLEIF Sanction-Linked"),

    /** U.S. HHS Office of Inspector General List of Excluded Individuals/Entities (LEIE). */
    US_HHS_LEIE("US HHS-OIG LEIE"),

    /** Taiwan entity list for strategic high-technology commodities (SHTC). */
    TW_SHTC("TW SHTC"),

    /** Canada listed terrorist entities under section 83.05 of the Criminal Code. */
    CA_LISTED_TERRORISTS("CA Listed Terrorists"),

    /** Netherlands national terrorism list (Sanctieregeling terrorisme 2007-II). */
    NL_TERRORISM("NL Terrorism List"),

    /** Saudi Arabia Presidency of State Security national terrorism designations. */
    SA_PCCT("SA PCCT"),

    /** Iraq local list of terrorists whose funds are frozen (AML/CFT Office). */
    IQ_AML("IQ AML"),

    /** Lithuania Migration Department list of foreigners banned from entry. */
    LT_ENTRY_BAN("LT Entry Bans"),

    /** Brazil register of employers that kept workers in conditions analogous to slavery. */
    BR_SLAVE_LABOUR("BR Slave Labour Register"),

    /** Israel NBCTF administrative seizure orders against cryptocurrency wallets. */
    IL_NBCTF_CRYPTO("IL NBCTF Crypto Seizures"),

    /**
     * UK companies controlled by sanctioned parties, derived from the Companies House register of
     * people with significant control.
     */
    UK_PSC_LINKED("UK PSC Sanction-Linked"),

    /**
     * Poland Ministry of Finance (GIIF) national list of special restrictive measures under art.
     * 118(1)(2) of the AML/CFT Act.
     */
    PL_GIIF("PL GIIF Restrictive Measures"),

    /** UK organisations proscribed under Schedule 2 of the Terrorism Act 2000 (Home Office). */
    UK_PROSCRIBED("UK Proscribed Organisations"),

    /**
     * Australia terrorist organisations listed under Division 102 of the Criminal Code Act 1995
     * (Department of Home Affairs).
     */
    AU_LISTED_TERRORISTS("AU Listed Terrorist Organisations"),

    /**
     * New Zealand terrorist entities designated under the Terrorism Suppression Act 2002 (UNSCR
     * 1373), published by New Zealand Police.
     */
    NZ_DESIGNATED_TERRORISTS("NZ Designated Terrorist Entities"),

    /**
     * Brazil CEIS, the national register of companies and people barred from public contracts
     * (Comptroller General of the Union).
     */
    BR_CEIS("BR CEIS"),

    /** UK register of disqualified company directors (Companies House). */
    UK_DISQUALIFIED_DIRECTORS("UK Disqualified Directors"),

    /**
     * Czech national list of terrorists, the annex to Government Regulation 210/2008 Coll. on
     * special measures to combat terrorism.
     */
    CZ_TERRORISTS("CZ Terrorist List"),

    /**
     * U.S. System for Award Management (SAM.gov) exclusions: people, companies and vessels excluded
     * from federal contracts and assistance (General Services Administration).
     */
    US_SAM_EXCLUSIONS("US SAM Exclusions"),

    /** U.S. Department of State Foreign Terrorist Organizations (INA section 219). */
    US_STATE_FTO("US State FTO"),

    /** U.S. Department of State Terrorist Exclusion List (USA PATRIOT Act section 411). */
    US_STATE_TEL("US State TEL"),

    /**
     * Japan's End User List of foreign companies and organisations of WMD or conventional weapons
     * concern (Ministry of Economy, Trade and Industry).
     */
    JP_METI_EUL("JP METI End User List"),

    /**
     * Brazil CNEP, the national register of companies punished under the Clean Company Act
     * (Comptroller General of the Union).
     */
    BR_CNEP("BR CNEP"),

    /**
     * Brazil Federal Court of Accounts (TCU) list of firms and people declared unfit to bid in
     * federal tenders.
     */
    BR_TCU_INIDONEOS("BR TCU Inidoneos"),

    /**
     * Brazil Federal Court of Accounts (TCU) list of people barred from positions of trust in the
     * federal administration.
     */
    BR_TCU_INABILITADOS("BR TCU Inabilitados"),

    /**
     * European Securities and Markets Authority (ESMA) register of sanctions imposed by national
     * financial regulators.
     */
    EU_ESMA_SANCTIONS("EU ESMA Sanctions"),

    /**
     * European Securities and Markets Authority (ESMA) register of suspensions and removals of
     * financial instruments from trading.
     */
    EU_ESMA_SUSPENSIONS("EU ESMA Suspensions"),

    /**
     * Ukraine Defence Intelligence (GUR) War and Sanctions portal: vessels, ship masters, companies
     * and people supporting russia's war.
     */
    UA_GUR("UA GUR War and Sanctions"),

    /**
     * Inter-American Development Bank Group sanctioned firms and individuals, with the debarments
     * it enforces for other development banks.
     */
    IDB_SANCTIONS("IDB Sanctions"),

    /** Kenya's domestic sanctions list (Financial Reporting Centre). */
    KE_FRC("KE FRC"),

    /** Nigeria Sanctions List (Nigeria Sanctions Committee). */
    NG_NIGSAC("NG NIGSAC"),

    /** Indonesia's DTTOT list of suspected terrorists and terrorist organisations (PPATK). */
    ID_DTTOT("ID DTTOT"),

    /**
     * Tunisia's national list of persons linked to terrorist crimes (National Counter-Terrorism
     * Commission).
     */
    TN_CNLCT("TN CNLCT"),

    /**
     * Thailand List of persons designated under the Counter-Terrorism and Proliferation Financing
     * Act (Anti-Money Laundering Office).
     */
    TH_AMLO("TH AMLO"),

    /**
     * Australian Border Force register of sponsors sanctioned for breaching skilled visa
     * sponsorship obligations.
     */
    AU_SANCTIONED_SPONSORS("AU Sanctioned Sponsors"),

    /**
     * Entities debarred from the Indian securities market by SEBI and other authorities, published
     * by the National Stock Exchange of India.
     */
    IN_NSE_DEBARRED("IN NSE Debarred"),

    /**
     * FINMA warning list of companies that may be offering financial services without
     * authorisation.
     */
    CH_FINMA_WARNING("CH FINMA Warning List"),

    /**
     * Trading bans of Turkey's Capital Markets Board (SPK) on people and companies after
     * market-abuse investigations.
     */
    TR_SPK_TRADING_BANS("TR SPK Trading Bans"),

    /**
     * Persons wanted by the Polish Police whose wanted notices are published on the police portal.
     */
    PL_POLICE_WANTED("PL Police Wanted"),

    /**
     * Current members of the UK House of Commons and House of Lords (politically exposed persons).
     */
    UK_PARLIAMENT("UK Parliament Members"),

    /**
     * CIA directory of chiefs of state and cabinet members of foreign governments (politically
     * exposed persons).
     */
    CIA_WORLD_LEADERS("CIA World Leaders"),

    /**
     * Current members of the US state legislatures, from Open States (politically exposed persons).
     */
    US_STATE_LEGISLATORS("US State Legislators"),

    /**
     * France's national register of elected officials: deputies, senators, MEPs, regional and
     * departmental councillors, territorial assembly members and mayors (politically exposed
     * persons).
     */
    FR_ELECTED_OFFICIALS("FR Elected Officials"),

    /** Brazil's list of politically exposed persons from the federal transparency portal (CGU). */
    BR_PEP("BR PEP"),

    /**
     * Current members of the US Senate and House of Representatives (politically exposed persons).
     */
    US_CONGRESS("US Congress Members"),

    /** Current Members of the European Parliament (politically exposed persons). */
    EU_PARLIAMENT("European Parliament Members"),

    /** US Department of Homeland Security Uyghur Forced Labor Prevention Act Entity List. */
    US_UFLPA_ENTITY_LIST("US UFLPA Entity List"),

    /** Current and recent members of the German Bundestag (politically exposed persons). */
    DE_BUNDESTAG("German Bundestag Members"),

    /** Current Members of Parliament of Canada's House of Commons (politically exposed persons). */
    CA_HOUSE_OF_COMMONS("Canada House of Commons Members"),

    /** Members of the Verkhovna Rada of Ukraine, 9th convocation (politically exposed persons). */
    UA_VERKHOVNA_RADA("Ukraine Verkhovna Rada Members"),

    /** Members of the current term of the Polish Sejm (politically exposed persons). */
    PL_SEJM("Poland Sejm Members"),

    /** Today's representatives in the Norwegian Storting (politically exposed persons). */
    NO_STORTING("Norway Storting Members"),

    /** Members of the current Seimas of the Republic of Lithuania (politically exposed persons). */
    LT_SEIMAS("Lithuania Seimas Members"),

    /**
     * Sitting members of the Swiss Federal Assembly, the Federal Council and the Federal Chancellor
     * (politically exposed persons).
     */
    CH_PARLIAMENT("Switzerland Federal Assembly and Federal Council Members"),

    /**
     * Sitting members of the Dutch House of Representatives, the Tweede Kamer (politically exposed
     * persons).
     */
    NL_TWEEDE_KAMER("Netherlands House of Representatives Members"),

    /** Federal deputies in office in Brazil's Chamber of Deputies (politically exposed persons). */
    BR_CAMARA("Brazil Chamber of Deputies Members"),

    /** Sitting members of the Danish Folketing and ministers (politically exposed persons). */
    DK_FOLKETING("Denmark Folketing Members and Ministers"),

    /** Serving members of the Swedish Riksdag (politically exposed persons). */
    SE_RIKSDAG("Sweden Riksdag Members"),

    /** Members of the current Dáil and Seanad of Ireland (politically exposed persons). */
    IE_OIREACHTAS("Ireland Oireachtas Members"),

    /**
     * Deputies of the current period of Chile's Chamber of Deputies (politically exposed persons).
     */
    CL_CAMARA("Chile Chamber of Deputies Members"),

    /**
     * Members of the current Chamber of Deputies of the Czech Republic (politically exposed
     * persons).
     */
    CZ_CHAMBER_OF_DEPUTIES("Czech Chamber of Deputies Members"),

    /** Senators in office in Brazil's Federal Senate (politically exposed persons). */
    BR_SENADO("Brazil Federal Senate Members"),

    /**
     * Members of Iceland's parliament, the Althingi, seated today (politically exposed persons).
     */
    IS_ALTHINGI("Iceland Althingi Members"),

    /** Members of the current term of Taiwan's Legislative Yuan (politically exposed persons). */
    TW_LEGISLATIVE_YUAN("Taiwan Legislative Yuan Members"),

    /** Members of Belgium's Chamber of Representatives (politically exposed persons). */
    BE_CHAMBER("Belgian Chamber of Representatives Members"),

    /** Senators in office in Argentina's National Senate (politically exposed persons). */
    AR_SENADO("Argentina National Senate Members"),

    /** Members of Japan's House of Representatives (politically exposed persons). */
    JP_SHUGIIN("Japan House of Representatives Members"),

    /** Members of Japan's House of Councillors (politically exposed persons). */
    JP_SANGIIN("Japan House of Councillors Members"),

    /** Members of the current term of the Croatian Parliament (politically exposed persons). */
    HR_SABOR("Croatian Parliament Members"),

    /** Members of Bulgaria's National Assembly (politically exposed persons). */
    BG_NATIONAL_ASSEMBLY("Bulgaria National Assembly Members"),

    /** Members of Estonia's parliament, the Riigikogu (politically exposed persons). */
    EE_RIIGIKOGU("Estonia Riigikogu Members"),

    /** Members of Luxembourg's Chamber of Deputies (politically exposed persons). */
    LU_CHAMBER("Luxembourg Chamber of Deputies Members"),

    /** Members of Romania's Senate (politically exposed persons). */
    RO_SENAT("Romania Senate Members"),

    /** Members of the Northern Ireland Assembly (politically exposed persons). */
    NI_ASSEMBLY("Northern Ireland Assembly Members"),

    /** Members of the National Assembly of the Republic of Serbia (politically exposed persons). */
    RS_NATIONAL_ASSEMBLY("Serbia National Assembly Members"),

    /** Members of Kenya's National Assembly (politically exposed persons). */
    KE_NATIONAL_ASSEMBLY("Kenya National Assembly Members"),

    /** Current Members of the Scottish Parliament (politically exposed persons). */
    GB_SCOTTISH_PARLIAMENT("Scottish Parliament Members"),

    /** Members of Kenya's Senate (politically exposed persons). */
    KE_SENATE("Kenya Senate Members"),

    /**
     * Members of the House of Representatives of the Parliamentary Assembly of Bosnia and
     * Herzegovina (politically exposed persons).
     */
    BA_PARLIAMENT("Bosnia and Herzegovina House of Representatives Members"),

    /** Members of Italy's Senate, the Senato della Repubblica (politically exposed persons). */
    IT_SENATO("Italy Senate Members"),

    /** Members of Colombia's Senate (politically exposed persons). */
    CO_SENADO("Colombia Senate Members"),

    /**
     * Members of Bolivia's Chamber of Deputies, with their alternates (politically exposed
     * persons).
     */
    BO_DIPUTADOS("Bolivia Chamber of Deputies Members"),

    /**
     * Enforcement actions of the U.S. Office of the Comptroller of the Currency against banks and
     * their affiliated people and companies.
     */
    US_OCC_ENFORCEMENT("US OCC Enforcement Actions"),

    /**
     * Enforcement actions of the U.S. Federal Reserve Board against banking organisations and the
     * people affiliated with them.
     */
    US_FED_ENFORCEMENT("US Federal Reserve Enforcement Actions"),

    /** INTERPOL Red Notices: the public extracts of people wanted for extradition. */
    INTERPOL_RED("INTERPOL Red Notices"),

    /**
     * Pennsylvania Department of Human Services Medicheck list of providers precluded from the
     * Medical Assistance program.
     */
    US_PA_MEDICHECK("US Pennsylvania Medicheck List"),

    /**
     * Arkansas Department of Human Services list of people and facilities excluded from doing
     * business with the department, Medicaid included.
     */
    US_AR_MEDICAID_EXCLUSIONS("US Arkansas Excluded Provider List"),

    /** Members of the Lok Sabha, the lower house of the Parliament of India. */
    IN_LOK_SABHA("India Lok Sabha Members"),

    /**
     * New York State Office of the Medicaid Inspector General list of people and businesses
     * excluded from New York Medicaid.
     */
    US_NY_OMIG_EXCLUSIONS("US New York OMIG Exclusions"),

    /**
     * Kentucky Department for Medicaid Services list of providers terminated from or excluded in
     * Kentucky Medicaid.
     */
    US_KY_MEDICAID_TERMINATIONS("US Kentucky Medicaid Terminations"),

    /**
     * Maryland Department of Health list of providers sanctioned in the Maryland Medicaid program.
     */
    US_MD_SANCTIONED_PROVIDERS("US Maryland Sanctioned Providers"),

    /**
     * Asian Development Bank sanctions: firms and individuals the ADB has debarred or sanctioned,
     * with the cross-debarments of other development banks it enforces.
     */
    ADB_SANCTIONS("ADB Sanctions"),

    /**
     * African Development Bank Group debarred firms and individuals, with the debarments of other
     * development banks it enforces.
     */
    AFDB_DEBARRED("AfDB Debarred"),
    /**
     * Central Bank of Brazil register of people barred from senior posts in financial institutions
     * (Quadro Geral de Inabilitados).
     */
    BR_BCB_DISQUALIFIED("BR Central Bank Disqualified Persons"),

    /**
     * Central Bank of Brazil register of people and firms prohibited from auditing the institutions
     * it authorises (Quadro Geral de Proibidos).
     */
    BR_BCB_PROHIBITED("BR Central Bank Prohibited Auditors"),
    /**
     * Ukraine State Financial Monitoring Service list of persons related to terrorist activity
     * (national designations; the UN entries it repeats are left out).
     */
    UA_SFMS("UA SFMS Terrorist List"),

    /** Egypt's domestic lists of terrorist entities and terrorists (Law 8 of 2015), from EMLCU. */
    EG_TERRORISTS("EG Terrorist Entities and Terrorists"),
    /** Germany's Federal Criminal Police Office (BKA): named people wanted for arrest. */
    DE_BKA_WANTED("Germany BKA Wanted Persons"),

    /** The Dutch police's national most wanted list (Nationale Opsporingslijst). */
    NL_MOST_WANTED("Netherlands Police Most Wanted"),
    /**
     * U.S. Department of State Cuba Restricted List (31 CFR 515.209) and Cuba Prohibited
     * Accommodations List (31 CFR 515.210).
     */
    US_STATE_CUBA("US State Cuba Restricted and Prohibited Accommodations Lists"),

    /**
     * U.S. Department of State public listing of visa restrictions under section 7031(c) for
     * significant corruption or gross violations of human rights.
     */
    US_STATE_KLEPTO("US State Anti-Kleptocracy and Human Rights Visa Restrictions"),

    /**
     * U.S. Securities and Exchange Commission Public Alert: Unregistered Soliciting Entities
     * (PAUSE).
     */
    US_SEC_PAUSE("US SEC Public Alert: Unregistered Soliciting Entities"),

    /**
     * Parties to the U.S. Securities and Exchange Commission enforcement actions listed on its
     * Distributions to Harmed Investors page.
     */
    US_SEC_HARMED_INVESTORS("US SEC Distributions to Harmed Investors"),
    /**
     * Bank Negara Malaysia Financial Consumer Alert List: entities and schemes that may falsely
     * claim to be authorised by the bank.
     */
    MY_BNM_ALERT("MY BNM Financial Consumer Alert List"),

    /**
     * Slovenia KPK business restrictions: firms and farm holdings that public bodies may not do
     * business with, or only under conditions, because an official has a stake in them.
     */
    SI_BUSINESS_RESTRICTIONS("SI KPK Business Restrictions"),

    /**
     * Montana Department of Public Health and Human Services list of providers excluded or
     * terminated from Montana Medicaid.
     */
    US_MT_MEDICAID_EXCLUSIONS("US Montana Medicaid Exclusions"),

    /** Vermont Medicaid monthly list of providers excluded for cause. */
    US_VT_MEDICAID_EXCLUSIONS("US Vermont Medicaid Exclusions"),

    /**
     * Washington State Health Care Authority list of providers terminated from or excluded in Apple
     * Health (Medicaid).
     */
    US_WA_MEDICAID_TERMINATIONS("US Washington Medicaid Terminations"),

    /**
     * Missouri Medicaid Audit and Compliance list of providers terminated from Missouri Medicaid.
     */
    US_MO_MEDICAID_SANCTIONS("US Missouri Medicaid Sanctions"),

    /**
     * Michigan Department of Health and Human Services Sanctioned Provider List: providers whose
     * sanction bars Medicaid from paying for services they render, order or prescribe.
     */
    US_MI_MEDICAID_SANCTIONS("US Michigan Sanctioned Provider List"),

    /**
     * US Office of Personnel Management PLUM data: the people holding policy and supporting
     * positions in the federal executive branch (5 U.S.C. 3330f), as politically exposed persons.
     */
    US_PLUM_BOOK("US PLUM Policy and Supporting Positions"),

    /** Sitting members of Spain's Congress of Deputies (politically exposed persons). */
    ES_CONGRESO("Spain Congress of Deputies Members"),

    /** Sitting members of Spain's Senate (politically exposed persons). */
    ES_SENADO("Spain Senate Members"),

    /** Sitting members of Romania's Chamber of Deputies (politically exposed persons). */
    RO_CDEP("Romania Chamber of Deputies Members"),

    /** Sitting members of Latvia's Saeima (politically exposed persons). */
    LV_SAEIMA("Latvia Saeima Members"),

    /** Sitting members of the Hellenic Parliament (politically exposed persons). */
    GR_PARLIAMENT("Hellenic Parliament Members"),

    /** Sitting members of Finland's Eduskunta (politically exposed persons). */
    FI_EDUSKUNTA("Finland Eduskunta Members"),

    /** Members of the Parliament of Malta (politically exposed persons). */
    MT_PARLAMENT("Malta Parliament Members"),

    /** Members of the House of Representatives of Cyprus (politically exposed persons). */
    CY_PARLIAMENT("Cyprus House of Representatives Members"),

    /** Deputies of Slovenia's National Assembly (politically exposed persons). */
    SI_DZ("Slovenia National Assembly Members"),

    /**
     * Members of South Africa's National Assembly and National Council of Provinces (politically
     * exposed persons).
     */
    ZA_PARLIAMENT("South Africa Parliament Members"),

    /** Members of Argentina's Chamber of Deputies (politically exposed persons). */
    AR_DIPUTADOS("Argentina Chamber of Deputies Members"),

    /** Members of the New Zealand House of Representatives (politically exposed persons). */
    NZ_PARLIAMENT("New Zealand Parliament Members"),

    /** Members of Australia's House of Representatives and Senate (politically exposed persons). */
    AU_PARLIAMENT("Australia Parliament Members"),

    /** Members of the Senate of the Philippines (politically exposed persons). */
    PH_SENATE("Philippines Senate Members"),

    /**
     * European Bank for Reconstruction and Development ineligible entities: firms and individuals
     * debarred by the EBRD, with the debarments of other development banks it enforces.
     */
    EBRD_INELIGIBLE("EBRD Ineligible Entities"),

    /**
     * Securities Commission Malaysia Investor Alert List: unauthorised entities, individuals,
     * websites and products that investors are warned not to deal with.
     */
    MY_SC_INVESTOR_ALERT("MY SC Investor Alert List"),

    /**
     * Audit Oversight Board of the Securities Commission Malaysia: sanctions on audit firms and
     * individual auditors.
     */
    MY_SC_AOB("MY SC AOB Sanctions"),

    /**
     * Estonia's national sanctions: people designated by the Minister of Foreign Affairs under the
     * sanctions of the Government of the Republic (International Sanctions Act, section 27).
     */
    EE_INTERNATIONAL_SANCTIONS("EE Government Sanctions"),

    /**
     * U.S. Customs and Border Protection Withhold Release Orders and Findings: producers, prisons
     * and fishing vessels whose goods are held at the border as made with forced labor.
     */
    US_CBP_WRO("US CBP Withhold Release Orders and Findings"),

    /**
     * Paris Memorandum of Understanding on Port State Control: ships currently refused access to
     * the ports and anchorages of the Paris MoU region.
     */
    PARIS_MOU_BANNED("Paris MoU Banned Ships"),

    /**
     * Tokyo MoU on Port State Control in the Asia-Pacific Region: ships detained in the ports of
     * its member Authorities over the last twelve months.
     */
    TOKYO_MOU_DETENTION("Tokyo MoU Detention List"),

    /**
     * Black Sea MoU on Port State Control: ships detained in the ports of its member States over
     * the last twelve months.
     */
    BLACK_SEA_MOU_DETENTION("Black Sea MoU Detention List"),

    /**
     * Members of Austria's Nationalrat, from the Austrian Parliament's filter API (politically
     * exposed persons).
     */
    AT_NATIONALRAT("Austria Nationalrat Members"),

    /**
     * Members of the Grand National Assembly of Türkiye (TBMM), from the Assembly's list of
     * deputies (politically exposed persons).
     */
    TR_TBMM("Türkiye Grand National Assembly Members"),

    /**
     * Members of Colombia's Chamber of Representatives, from the Chamber's representatives page
     * (politically exposed persons).
     */
    CO_CAMARA("Colombia Chamber of Representatives Members"),

    /**
     * Members of the Senate of Canada, from the Senate's list of senators (politically exposed
     * persons).
     */
    CA_SENATE("Canada Senate Members"),

    /**
     * Contractors blacklisted from Philippine public procurement, from the Government Procurement
     * Policy Board's consolidated blacklist
     */
    PH_GPPB_BLACKLIST("Philippines GPPB Blacklist"),

    /**
     * Individuals and companies suspended or debarred from District of Columbia contracts by the
     * Chief Procurement Officer
     */
    US_DC_EXCLUDED_PARTIES("US DC Excluded Parties List"),

    /**
     * Clinical investigators the U.S. FDA has disqualified or restricted from receiving
     * investigational products
     */
    US_FDA_DISQUALIFIED_INVESTIGATORS("US FDA Disqualified Clinical Investigators"),

    /**
     * Companies named in BIS Office of Antiboycott Compliance orders for alleged antiboycott
     * violations
     */
    US_BIS_ANTIBOYCOTT("US BIS Antiboycott Violations"),

    /**
     * Companies Norges Bank has excluded from, or placed under observation in, the Government
     * Pension Fund Global
     */
    NO_NBIM_EXCLUSIONS("Norway NBIM Excluded Companies"),

    /**
     * Jurisdictions, institutions and transaction classes of primary money laundering concern under
     * FinCEN special measures
     */
    US_FINCEN_SPECIAL_MEASURES("US FinCEN Special Measures"),

    /**
     * Members of Paraguay's Congress, deputies and senators of every legislative period since 1968
     * (politically exposed persons)
     */
    PY_CONGRESO("Paraguay Congress Members"),

    /**
     * Deputies of Honduras's National Congress and their alternates (politically exposed persons)
     */
    HN_CONGRESO("Honduras National Congress Deputies"),

    /** Members of Mongolia's parliament, the State Great Khural (politically exposed persons) */
    MN_STATE_GREAT_KHURAL("Mongolia State Great Khural Members"),

    /** Deputies of Kyrgyzstan's parliament, the Jogorku Kenesh (politically exposed persons) */
    KG_JOGORKU_KENESH("Kyrgyzstan Jogorku Kenesh Deputies"),

    /** Members of the Senate of the Oliy Majlis of Uzbekistan (politically exposed persons) */
    UZ_SENATE("Uzbekistan Senate Members"),

    /** Members of Albania's parliament, the Kuvendi */
    AL_KUVENDI("Albania Kuvendi Members"),

    /** Members of the Parliament of Montenegro (Skupština Crne Gore) */
    ME_SKUPSTINA("Montenegro Parliament Members"),

    /** Deputies of the Legislative Chamber of Uzbekistan's Oliy Majlis */
    UZ_LEGISLATIVE_CHAMBER("Uzbekistan Legislative Chamber Members"),

    /** Members of Bhutan's National Council, the upper house of Parliament */
    BT_NATIONAL_COUNCIL("Bhutan National Council Members"),

    /** Deputies of Madagascar's National Assembly */
    MG_NATIONAL_ASSEMBLY("Madagascar National Assembly Members"),

    /** Deputies of the National Assembly of the Democratic Republic of the Congo */
    CD_NATIONAL_ASSEMBLY("DR Congo National Assembly Members"),

    /** Members of Morocco's House of Representatives */
    MA_HOUSE_OF_REPRESENTATIVES("Morocco House of Representatives Members"),

    /** Members of the Parliament of Victoria (Australia) */
    AU_VIC_PARLIAMENT("Parliament of Victoria Members"),

    /**
     * Members of the Congress of the Republic of Peru for the parliamentary period the Congress's
     * members page shows by default (politically exposed persons)
     */
    PE_CONGRESO("Peru Congress Members"),

    /** Members of the Senate of Pakistan (politically exposed persons) */
    PK_SENATE("Pakistan Senate Members"),

    /** Deputies in office of the National Assembly of Nicaragua (politically exposed persons) */
    NI_ASAMBLEA_NACIONAL("Nicaragua National Assembly Deputies"),

    /** Deputies of the National Assembly of Benin (politically exposed persons) */
    BJ_NATIONAL_ASSEMBLY("Benin National Assembly Deputies"),

    /**
     * Members of the National Assembly of Suriname for the 2025-2030 term (politically exposed
     * persons)
     */
    SR_NATIONAL_ASSEMBLY("Suriname National Assembly Members"),

    /** Members of Kiribati's parliament, the Maneaba ni Maungatabu (politically exposed persons) */
    KI_MANEABA("Kiribati Maneaba ni Maungatabu Members"),

    /**
     * Members of Tunisia's National Council of Regions and Districts, the upper chamber of
     * parliament (politically exposed persons)
     */
    TN_CNRD("Tunisia National Council of Regions and Districts Members"),

    /**
     * Members of Hong Kong's Legislative Council, from the member list of the Council's mobile API
     * (politically exposed persons).
     */
    HK_LEGCO("Hong Kong Legislative Council Members"),

    /**
     * Members of both houses of the Parliament of New South Wales, from the search service behind
     * the Parliament's list of current members (politically exposed persons).
     */
    AU_NSW_PARLIAMENT("Australia New South Wales Parliament Members"),

    /**
     * Members of both houses of the Parliament of South Australia, from the service behind the
     * Parliament's lists of members' contact details (politically exposed persons).
     */
    AU_SA_PARLIAMENT("Australia South Australian Parliament Members"),

    /**
     * Members of the Legislative Assembly for the Australian Capital Territory, from the Assembly's
     * table of current members (politically exposed persons).
     */
    AU_ACT_ASSEMBLY("Australia ACT Legislative Assembly Members"),

    /**
     * Members of the Legislative Assembly of the Northern Territory, from the Assembly's members
     * page (politically exposed persons).
     */
    AU_NT_ASSEMBLY("Australia Northern Territory Legislative Assembly Members"),

    /**
     * Members of both houses of the Parliament of Tasmania, from the House of Assembly's current
     * members page (politically exposed persons).
     */
    AU_TAS_PARLIAMENT("Australia Tasmanian Parliament Members"),

    /**
     * Members of both houses of the Parliament of Western Australia, from the Parliament's list of
     * current members (politically exposed persons).
     */
    AU_WA_PARLIAMENT("Australia Western Australian Parliament Members"),

    /**
     * Members of the Parliament of Singapore, from the Parliament's list of current MPs
     * (politically exposed persons).
     */
    SG_PARLIAMENT("Singapore Parliament Members"),

    /**
     * Individuals Singapore names as terrorists in the First Schedule to the Terrorism (Suppression
     * of Financing) Act 2002, from Singapore Statutes Online.
     */
    SG_TERRORISTS("SG TSFA First Schedule Terrorists"),

    /**
     * Members of the Dewan Rakyat and Dewan Negara of the Parliament of Malaysia, from the
     * Parliament's lists of members (politically exposed persons).
     */
    MY_PARLIAMENT("Malaysia Parliament Members"),

    /**
     * Sitting members of the House of Representatives of Nepal, from the service behind the House's
     * list of members (politically exposed persons).
     */
    NP_PARLIAMENT("Nepal House of Representatives Members"),

    /**
     * Members of the National Assembly of Pakistan, from the Assembly's list of all members
     * (politically exposed persons).
     */
    PK_NATIONAL_ASSEMBLY("Pakistan National Assembly Members"),

    /**
     * Members of the Parliament of Bangladesh (Jatiya Sangsad), from the Parliament's list of
     * members (politically exposed persons).
     */
    BD_PARLIAMENT("Bangladesh Parliament Members"),

    /**
     * Members of the Legislative Assembly of Tonga and cabinet ministers, from the Assembly's lists
     * of members (politically exposed persons).
     */
    TO_LEGISLATIVE_ASSEMBLY("Tonga Legislative Assembly Members"),

    /**
     * Members of the Nitijela, the parliament of the Republic of the Marshall Islands, from the
     * Nitijela's page of members (politically exposed persons).
     */
    MH_NITIJELA("Marshall Islands Nitijela Members"),

    /**
     * Members of Tunisia's Assembly of the Representatives of the People, from the hemicycle on the
     * Assembly's website (politically exposed persons).
     */
    TN_ARP("Tunisia Assembly of the Representatives of the People Members"),

    /**
     * Members of Bahrain's Council of Representatives, from the Council's page of members of
     * parliament (politically exposed persons).
     */
    BH_NUWAB("Bahrain Council of Representatives Members"),

    /**
     * Members of Tanzania's National Assembly (Bunge), from the members table of the Assembly's
     * Polis portal (politically exposed persons).
     */
    TZ_BUNGE("Tanzania National Assembly Members"),

    /**
     * Members of the Parliament of Zimbabwe, both the National Assembly and the Senate, from the
     * member API of Parliament's e-portal (politically exposed persons).
     */
    ZW_PARLIAMENT("Zimbabwe Parliament Members"),

    /**
     * Members of the National Assembly of Zambia, from the Assembly's paged list of members of
     * parliament (politically exposed persons).
     */
    ZM_NATIONAL_ASSEMBLY("Zambia National Assembly Members"),

    /**
     * Palestine's national list of terrorist designations under UN Security Council resolution
     * 1373, published by the Committee for the Implementation of UN Security Council Resolutions.
     */
    PS_TERRORISTS("Palestine National Terrorist Designations"),

    /**
     * Members of Saudi Arabia's Shura Council, from the Council's English page of leadership and
     * members (politically exposed persons).
     */
    SA_SHURA("Saudi Arabia Shura Council Members"),

    /**
     * Members of the Cabinet of the United Arab Emirates, from the Ministry of Cabinet Affairs page
     * of Cabinet members (politically exposed persons).
     */
    AE_CABINET("United Arab Emirates Cabinet Members"),

    /**
     * Members of Algeria's Council of the Nation, the upper house of Parliament, from the Council's
     * list of current members (politically exposed persons).
     */
    DZ_COUNCIL_NATION("Algeria Council of the Nation Members"),

    /**
     * Final rulings of the Swiss Financial Market Supervisory Authority (FINMA) published under
     * Art. 34 FINMASA, naming the people and companies involved.
     */
    CH_FINMA_RULINGS("CH FINMA Final Rulings"),

    /**
     * Economic operators the European Commission excludes from EU funds or fines, as published in
     * its Early Detection and Exclusion System (EDES).
     */
    EU_EDES("EU Early Detection and Exclusion System"),

    /**
     * Members and alternate members of the European Committee of the Regions, the EU's assembly of
     * regional and local representatives.
     */
    EU_COR_MEMBERS("European Committee of the Regions Members"),

    /**
     * Organisations Germany's Federal Ministry of the Interior has banned in the field of foreign-
     * related extremism, as listed by the Federal Office for the Protection of the Constitution
     * (BfV).
     */
    DE_BFV_BANNED_ORGS("Germany Banned Foreign Extremist Organisations"),

    /** Members of the National Council (Conseil National), Monaco's parliament. */
    MC_CONSEIL_NATIONAL("Monaco National Council Members"),

    /**
     * Moldova's ban list of economic operators barred from public procurement, kept by the Public
     * Procurement Agency.
     */
    MD_PROCUREMENT_BAN("Moldova Public Procurement Ban List"),

    /**
     * Deputies of the Kurultai, Kazakhstan's unicameral parliament since the Constitution of 1 July
     * 2026.
     */
    KZ_KURULTAI("Kazakhstan Kurultai Members"),

    /**
     * Senators of Bolivia's Chamber of Senators, the upper house of the Plurinational Legislative
     * Assembly.
     */
    BO_SENADO("Bolivia Chamber of Senators Members"),

    /** Deputies of Panama's National Assembly (Asamblea Nacional). */
    PA_ASAMBLEA("Panama National Assembly Members"),

    /**
     * Legislators in office in Uruguay's General Assembly: the Chamber of Senators and the Chamber
     * of Representatives.
     */
    UY_PARLAMENTO("Uruguay General Assembly Members"),

    /** Division of TennCare list of providers terminated from Tennessee's Medicaid program. */
    US_TN_TERMINATED_PROVIDERS("US Tennessee TennCare Terminated Providers"),

    /**
     * HHS Office of Research Integrity report of PHS administrative actions against researchers
     * found to have committed research misconduct.
     */
    US_ORI_ADMIN_ACTIONS("US ORI PHS Administrative Actions"),

    /** FDIC list of insured banks that have failed since October 2000. */
    US_FDIC_FAILED_BANKS("US FDIC Failed Banks"),

    /**
     * Senior officials and envoys of the U.S. Department of State, from the Department's
     * biographies collection (politically exposed persons).
     */
    US_STATE_SENIOR_OFFICIALS("US State Department Senior Officials"),

    /**
     * U.S. Drug Enforcement Administration list of fugitives wanted for alleged federal drug and
     * money-laundering violations.
     */
    US_DEA_FUGITIVES("US DEA Fugitives"),

    /**
     * Colorado Department of Health Care Policy and Financing list of providers terminated for
     * cause from Health First Colorado (Medicaid).
     */
    US_CO_MEDICAID_TERMINATIONS("US Colorado Medicaid Terminated Providers"),

    /**
     * Kansas Department of Health and Environment list of providers terminated from the Kansas
     * Medical Assistance Program (Medicaid).
     */
    US_KS_MEDICAID_TERMINATIONS("US Kansas Medicaid Terminated Providers"),

    /**
     * Massachusetts Executive Office of Health and Human Services list of providers suspended or
     * excluded from MassHealth (Medicaid).
     */
    US_MA_MASSHEALTH_EXCLUSIONS("US Massachusetts MassHealth Suspensions and Exclusions"),

    /**
     * Ohio Department of Medicaid list of individuals and organisations excluded, suspended or
     * terminated from Ohio Medicaid.
     */
    US_OH_MEDICAID_EXCLUSIONS("US Ohio Medicaid Excluded and Suspended Providers"),

    /**
     * Parties named in the litigation releases of the U.S. Securities and Exchange Commission:
     * defendants of the civil actions it brings in federal court.
     */
    US_SEC_LITIGATION("US SEC Litigation Releases"),

    /** Members of the Senate of the Republic of Poland, from the Senate's list of senators */
    PL_SENATE("Poland Senate Members"),

    /**
     * Members of the Dutch Senate (Eerste Kamer der Staten-Generaal), from the Senate's page of all
     * members
     */
    NL_SENATE("Netherlands Senate Members"),

    /** Members and deputy members of the German Bundesrat, from the Bundesrat's members page */
    DE_BUNDESRAT("German Bundesrat Members"),

    /**
     * Members and deputy members of the Landtag of the Principality of Liechtenstein, from the
     * Landtag's members page
     */
    LI_LANDTAG("Liechtenstein Landtag Members"),

    /**
     * Members of San Marino's Great and General Council (Consiglio Grande e Generale), from the
     * Council's list of members
     */
    SM_CONSIGLIO_GRANDE_E_GENERALE("San Marino Great and General Council Members"),

    /**
     * Members of Andorra's parliament, the General Council (Consell General), from the Council's
     * page of current councillors
     */
    AD_CONSELL_GENERAL("Andorra General Council Members"),

    /**
     * Members of the Council of the Republic of the National Assembly of Belarus, from the
     * Council's English list of senators
     */
    BY_COUNCIL_OF_THE_REPUBLIC("Belarus Council of the Republic Members"),

    /**
     * Members of the Federation Council of the Russian Federation, from the Council's English
     * members page
     */
    RU_FEDERATION_COUNCIL("Russia Federation Council Members"),

    /** Deputies of Azerbaijan's parliament, the Milli Məclis (politically exposed persons) */
    AZ_MILLI_MAJLIS("Azerbaijan Milli Majlis Deputies"),

    /** Deputies of Turkmenistan's parliament, the Mejlis (politically exposed persons) */
    TM_MEJLIS("Turkmenistan Mejlis Deputies"),

    /**
     * Members of the Majlisi milli, the upper chamber of Tajikistan's parliament (politically
     * exposed persons)
     */
    TJ_MAJLISI_MILLI("Tajikistan Majlisi Milli Members"),

    /**
     * Members of Rwanda's parliament, the Senate and the Chamber of Deputies (politically exposed
     * persons)
     */
    RW_PARLIAMENT("Rwanda Parliament Members"),

    /** Members of the Parliament of Ghana (politically exposed persons) */
    GH_PARLIAMENT("Ghana Parliament Members"),

    /** Members of the Parliament of Sri Lanka (politically exposed persons) */
    LK_PARLIAMENT("Sri Lanka Parliament Members"),

    /**
     * Members of the Parliament of Trinidad and Tobago, House of Representatives and Senate
     * (politically exposed persons)
     */
    TT_PARLIAMENT("Trinidad and Tobago Parliament Members"),

    /** Members of the Senate of Côte d'Ivoire (politically exposed persons) */
    CI_SENATE("Côte d'Ivoire Senate Members"),

    /** Members of the Senate of Chad (politically exposed persons) */
    TD_SENATE("Chad Senate Members"),

    /** Members of the National Parliament of Timor-Leste (politically exposed persons) */
    TL_PARLAMENTO_NACIONAL("Timor-Leste National Parliament Members"),

    /** Members of the National Parliament of Solomon Islands (politically exposed persons) */
    SB_NATIONAL_PARLIAMENT("Solomon Islands National Parliament Members"),

    /** Members of Qatar's Shura Council (politically exposed persons) */
    QA_SHURA_COUNCIL("Qatar Shura Council Members"),

    /**
     * Members of the Legislative Assembly of the Macao Special Administrative Region (politically
     * exposed persons)
     */
    MO_LEGISLATIVE_ASSEMBLY("Macao Legislative Assembly Members"),

    /**
     * Members of the Parliament of Vanuatu, current and former since 1980 (politically exposed
     * persons)
     */
    VU_PARLIAMENT("Vanuatu Parliament Members"),

    /** Members of the National Assembly of Cameroon (politically exposed persons) */
    CM_NATIONAL_ASSEMBLY("Cameroon National Assembly Members"),

    /**
     * Company directors disqualified by the Court in Guernsey, published by the Guernsey Registry
     */
    GG_DISQUALIFIED_DIRECTORS("Guernsey Disqualified Directors"),

    /** Persons wanted by Hong Kong's Independent Commission Against Corruption */
    HK_ICAC_WANTED("ICAC Wanted Persons"),

    /** People on the UK National Crime Agency's most wanted list */
    UK_NCA_MOST_WANTED("NCA Most Wanted"),

    /** Fugitives on the U.S. Secret Service's most wanted list */
    US_SECRET_SERVICE_WANTED("US Secret Service Most Wanted"),

    /** Fugitives on U.S. Immigration and Customs Enforcement's most wanted list */
    US_ICE_MOST_WANTED("US ICE Most Wanted"),

    /**
     * Enforcement actions of the U.S. Financial Crimes Enforcement Network under the Bank Secrecy
     * Act
     */
    US_FINCEN_ENFORCEMENT("US FinCEN Enforcement Actions"),

    /**
     * Administrative sanctions and measures of Luxembourg's financial regulator, the CSSF, against
     * named companies
     */
    LU_CSSF_SANCTIONS("Luxembourg CSSF Administrative Sanctions"),

    /** Parties named in the enforcement actions of the U.S. Commodity Futures Trading Commission */
    US_CFTC_ENFORCEMENT("US CFTC Enforcement Actions"),

    /**
     * Members of Yemen's House of Representatives from the House's member posts (politically
     * exposed persons)
     */
    YE_HOUSE_OF_REPRESENTATIVES("Yemen House of Representatives Members"),

    /**
     * Principal Officials of the Hong Kong Special Administrative Region from GovHK (politically
     * exposed persons)
     */
    HK_PRINCIPAL_OFFICIALS("Hong Kong Principal Officials"),

    /**
     * Organisations named in relation to financial and investment restrictions under the UK Russia
     * sanctions regime
     */
    UK_INVESTMENT_BANS("UK Russia Financial and Investment Restrictions"),

    /**
     * Businesses and responsible persons with final violations of Liechtenstein's Posting of
     * Workers Act (Art. 9 Entsendegesetz)
     */
    LI_POSTING_VIOLATIONS("Liechtenstein Entsendegesetz Violations"),

    /** Members of the Flemish Parliament (politically exposed persons) */
    BE_FLEMISH_PARLIAMENT("Flemish Parliament Members"),

    /**
     * Senators of the Upper House of the Federal Parliament of Somalia (politically exposed
     * persons)
     */
    SO_SENATE("Somalia Senate Members"),

    /**
     * Deputies of Burkina Faso's Legislative Assembly of the People (politically exposed persons)
     */
    BF_LEGISLATIVE_ASSEMBLY("Burkina Faso Legislative Assembly Members"),

    /**
     * Azerbaijan's domestic list of persons subject to targeted financial sanctions, published by
     * the State Security Service
     */
    AZ_DOMESTIC_SANCTIONS("Azerbaijan Domestic Sanctions List"),

    /**
     * The Czech national sanctions list kept by the Ministry of Foreign Affairs under Act No.
     * 1/2023 Coll.
     */
    CZ_NATIONAL_SANCTIONS("Czech National Sanctions List"),

    /**
     * Hong Kong's lists of persons and entities subject to targeted financial sanctions under the
     * United Nations Sanctions Ordinance (Cap. 537), published by the Commerce and Economic
     * Development Bureau
     */
    HK_CEDB_SANCTIONS("Hong Kong Targeted Financial Sanctions"),

    /**
     * Parties reported to the BIS Office of Antiboycott Compliance as having made boycott-related
     * requests (Requester List)
     */
    US_BIS_REQUESTERS("US BIS Antiboycott Requester List"),

    /**
     * Politically exposed persons on the Danish Financial Supervisory Authority's PEP list, with
     * the Faroese and Greenlandic lists
     */
    DK_PEP_LIST("Denmark PEP List"),

    /**
     * Chief executives and board members of Lithuania's state-owned enterprises (politically
     * exposed persons)
     */
    LT_SOE_MANAGERS("Lithuania State-Owned Enterprise Managers"),

    /**
     * Mayors (bourgmestres) and aldermen (échevins) of Luxembourg's communes since the 2023
     * communal elections (politically exposed persons)
     */
    LU_MAYORS_ALDERMEN("Luxembourg Mayors and Aldermen"),

    /**
     * Senators of Gabon, of the Senate elected in 2025 and of the transition Senate before it
     * (politically exposed persons)
     */
    GA_SENATE("Gabon Senate Members"),

    /** Deputies of the National Assembly of Gabon (politically exposed persons) */
    GA_NATIONAL_ASSEMBLY("Gabon National Assembly Deputies"),

    /** Senators of Cameroon (politically exposed persons) */
    CM_SENATE("Cameroon Senate Members"),

    /**
     * Sitting and former judges of the Grand Court of the Cayman Islands (politically exposed
     * persons)
     */
    KY_GRAND_COURT_JUDGES("Cayman Islands Grand Court Judges"),

    /** Judges of the High Court of Kenya (politically exposed persons) */
    KE_HIGH_COURT_JUDGES("Kenya High Court Judges"),

    /**
     * People and businesses excluded from or terminated for cause in South Carolina Medicaid by
     * SCDHHS
     */
    US_SC_MEDICAID_EXCLUSIONS("US South Carolina Medicaid Exclusions"),

    /**
     * People and businesses excluded from North Dakota Medicaid, including Qualified Service
     * Providers
     */
    US_ND_MEDICAID_EXCLUSIONS("US North Dakota Medicaid Exclusions"),

    /**
     * Providers whose Indiana Medicaid and CHIP enrolment the FSSA Office of Medicaid Policy and
     * Planning terminated for cause
     */
    US_IN_MEDICAID_TERMINATIONS("US Indiana Medicaid Terminations"),

    /** People and businesses excluded from Wyoming Medicaid by the Wyoming Department of Health */
    US_WY_MEDICAID_EXCLUSIONS("US Wyoming Medicaid Exclusions"),

    /** Deputies of the State Duma of the Russian Federation (politically exposed persons) */
    RU_STATE_DUMA("Russia State Duma Deputies"),

    /**
     * Members of Indonesia's Regional Representative Council (DPD) since 2004 (politically exposed
     * persons)
     */
    ID_DPD("Indonesia Regional Representative Council Members"),

    /** Deputies of Senegal's National Assembly (politically exposed persons) */
    SN_NATIONAL_ASSEMBLY("Senegal National Assembly Deputies"),

    /**
     * Members of the Congress of the Federated States of Micronesia (politically exposed persons)
     */
    FM_CONGRESS("Micronesia Congress Members"),

    /** Deputies of the National Assembly of Côte d'Ivoire (politically exposed persons) */
    CI_NATIONAL_ASSEMBLY("Côte d'Ivoire National Assembly Deputies"),

    /**
     * Judges of the Court of Appeal of Kenya from the Judiciary's page of Court of Appeal judges
     */
    KE_COURT_OF_APPEAL_JUDGES("Kenya Court of Appeal Judges"),

    /**
     * Judges of Kenya's Environment and Land Court from the Judiciary's page of Environment and
     * Land Court judges
     */
    KE_ENVIRONMENT_LAND_COURT_JUDGES("Kenya Environment and Land Court Judges"),

    /**
     * Judges of Kenya's Employment and Labour Relations Court from the Judiciary's page of its
     * judges
     */
    KE_EMPLOYMENT_LABOUR_COURT_JUDGES("Kenya Employment and Labour Relations Court Judges"),

    /**
     * Sitting and former judges of the Court of Appeal of the Cayman Islands from the courts' page
     * of Court of Appeal judges
     */
    KY_COURT_OF_APPEAL_JUDGES("Cayman Islands Court of Appeal Judges"),

    /**
     * Sitting and former magistrates of the Summary Court of the Cayman Islands from the courts'
     * page of magistrates
     */
    KY_MAGISTRATES("Cayman Islands Magistrates"),

    /**
     * Heads of foreign diplomatic missions accredited to Canada and their spouses, from the Office
     * of Protocol's list
     */
    CA_FOREIGN_HEADS_OF_MISSION("Canada Foreign Heads of Mission"),

    /** Deputies to the 14th National People's Congress of China, by delegation */
    CN_NPC_DEPUTIES("China National People's Congress Deputies"),

    /**
     * Lithuanian Gambling Supervisory Authority list of illegal gambling operators and their
     * blocked domains
     */
    LT_ILLEGAL_GAMBLING("Lithuania Illegal Gambling Operators"),

    /** Nebraska DHHS Medicaid Excluded Providers list (NMEP) */
    US_NE_MEDICAID_EXCLUSIONS("US Nebraska Medicaid Excluded Providers"),

    /** Delaware Medicaid Sanctioned Provider Report */
    US_DE_SANCTIONED_PROVIDERS("US Delaware Sanctioned Providers");

    private final String displayName;

    ListSource(String displayName) {
        this.displayName = displayName;
    }

    /**
     * Returns the human-readable display name for this list source.
     *
     * @return the display name, never {@code null}
     */
    public String displayName() {
        return displayName;
    }

    /**
     * Resolves a {@link ListSource} from a case-insensitive string value.
     *
     * <p>Accepts the enum constant name (e.g., {@code "OFAC_SDN"}), the display name (e.g., {@code
     * "OFAC SDN"}), or a hyphenated form (e.g., {@code "ofac-sdn"}).
     *
     * @param value the string to parse, must not be {@code null}
     * @return the matching {@link ListSource}
     * @throws IllegalArgumentException if no matching source is found
     * @throws NullPointerException if {@code value} is {@code null}
     */
    public static ListSource fromString(String value) {
        Objects.requireNonNull(value, "ListSource value must not be null");
        String normalized = value.strip().toUpperCase().replace('-', '_');
        for (ListSource source : values()) {
            if (source.name().equals(normalized)
                    || source.displayName.equalsIgnoreCase(value.strip())) {
                return source;
            }
        }
        throw new IllegalArgumentException("Unknown ListSource: " + value);
    }
}
