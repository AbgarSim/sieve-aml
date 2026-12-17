package dev.sieve.ingest.ukpsc;

import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/** Made-up listed parties and register lines for the UK PSC tests. */
final class PscTestData {

    private PscTestData() {}

    /** A listed person, born in March 1970, written family name first as the UK list does. */
    static final SanctionedEntity PERSON =
            entity(
                    "uk-RUS9001",
                    EntityType.INDIVIDUAL,
                    ListSource.UK_HMT,
                    new NameInfo(
                            "PETROVSKY, Ivan Sergeyevich",
                            "Ivan",
                            "Petrovsky",
                            "Sergeyevich",
                            null,
                            NameType.PRIMARY,
                            NameStrength.STRONG,
                            null),
                    List.of(),
                    List.of(LocalDate.of(1970, 3, 14)),
                    "RUS");

    /** A namesake on another list with no date of birth: never matched by name alone. */
    static final SanctionedEntity NO_BIRTH =
            entity(
                    "ofac-sdn-9002",
                    EntityType.INDIVIDUAL,
                    ListSource.OFAC_SDN,
                    name("Anna KOVAL"),
                    List.of(),
                    List.of(),
                    "RUSSIA-EO14024");

    /** A listed company with a UK company number. */
    static final SanctionedEntity HOLDING =
            entity(
                    "uk-RUS9003",
                    EntityType.ENTITY,
                    ListSource.UK_HMT,
                    name("NORTHWIND HOLDINGS LIMITED"),
                    List.of(
                            new Identifier(
                                    IdentifierType.BUSINESS_REGISTRATION,
                                    "UK Company no. 0123456",
                                    null,
                                    null)),
                    List.of(),
                    "RUS");

    /** A listed foreign company, matched by name. */
    static final SanctionedEntity FOREIGN =
            entity(
                    "ofac-sdn-9004",
                    EntityType.ENTITY,
                    ListSource.OFAC_SDN,
                    name("Volga Trade Ltd"),
                    List.of(),
                    List.of(),
                    "RUSSIA-EO14024",
                    "Russia");

    /** A listed person with a two-word name, born in June 1975. */
    static final SanctionedEntity SHORT_NAME =
            entity(
                    "un-9005",
                    EntityType.INDIVIDUAL,
                    ListSource.UN_CONSOLIDATED,
                    name("CHEN Wei"),
                    List.of(),
                    List.of(LocalDate.of(1975, 6, 2)),
                    "KPi",
                    "China");

    /** A listed person whose list states only a year of birth (written as 1 January). */
    static final SanctionedEntity YEAR_ONLY =
            entity(
                    "un-9006",
                    EntityType.INDIVIDUAL,
                    ListSource.UN_CONSOLIDATED,
                    name("Omar Abdul Karim"),
                    List.of(),
                    List.of(LocalDate.of(1965, 1, 1)),
                    "SOi",
                    "Somalia");

    static List<SanctionedEntity> listed() {
        return List.of(PERSON, NO_BIRTH, HOLDING, FOREIGN, SHORT_NAME, YEAR_ONLY);
    }

    /** Register lines: one per entry, made up. */
    static List<String> register() {
        return List.of(
                // the listed person controls company 11111111 (name in register order, month)
                person(
                        "11111111",
                        "Ivan",
                        "Sergeyevich",
                        "Petrovsky",
                        3,
                        1970,
                        "ownership-of-shares-75-to-100-percent",
                        null),
                // same name, other birth month: a namesake
                person(
                        "22222222",
                        "Ivan",
                        "Sergeyevich",
                        "Petrovsky",
                        9,
                        1970,
                        "ownership-of-shares-75-to-100-percent",
                        null),
                // listed person, but only 25-50%: not control
                person(
                        "33333333",
                        "Ivan",
                        null,
                        "Petrovsky",
                        3,
                        1970,
                        "ownership-of-shares-25-to-50-percent",
                        null),
                // listed person, but ceased
                person(
                        "44444444",
                        "Ivan",
                        null,
                        "Petrovsky",
                        3,
                        1970,
                        "voting-rights-75-to-100-percent",
                        "2020-01-01"),
                // a person on a list with no date of birth
                person(
                        "55555555",
                        "Anna",
                        null,
                        "Koval",
                        1,
                        1980,
                        "ownership-of-shares-75-to-100-percent",
                        null),
                // the listed UK company owns 66666666 by number
                corporate(
                        "66666666",
                        "Northwind Holdings Ltd",
                        "0123456",
                        "England & Wales",
                        "right-to-appoint-and-remove-directors"),
                // 66666666 owns 77777777 in turn
                corporate(
                        "77777777",
                        "Northwind Retail Limited",
                        "66666666",
                        "England And Wales",
                        "ownership-of-shares-50-to-75-percent"),
                // the foreign listed company controls 88888888, matched by name
                corporate(
                        "88888888",
                        "VOLGA TRADE LIMITED",
                        "1027700000000",
                        "Russia",
                        "voting-rights-75-to-100-percent-as-firm"),
                // a namesake of the listed foreign company, registered in another country
                corporate(
                        "10101010",
                        "Volga Trade Limited",
                        "556677",
                        "Cyprus",
                        "ownership-of-shares-75-to-100-percent"),
                // two-word name and birth month agree, nationality agrees: a match
                person(
                        "13131313",
                        "Wei",
                        null,
                        "Chen",
                        6,
                        1975,
                        "ownership-of-shares-75-to-100-percent",
                        null,
                        "Chinese"),
                // two-word name and birth month agree, but another nationality: a namesake
                person(
                        "14141414",
                        "Wei",
                        null,
                        "Chen",
                        6,
                        1975,
                        "ownership-of-shares-75-to-100-percent",
                        null,
                        "British"),
                // year-only listing: three-word name, year and nationality agree
                person(
                        "15151515",
                        "Omar",
                        "Abdul",
                        "Karim",
                        4,
                        1965,
                        "ownership-of-shares-75-to-100-percent",
                        null,
                        "Somali"),
                // year-only listing, nationality differs: a namesake
                person(
                        "16161616",
                        "Omar",
                        "Abdul",
                        "Karim",
                        4,
                        1965,
                        "ownership-of-shares-75-to-100-percent",
                        null,
                        "British"),
                // 11111111 owns the listed company itself: skipped as listed
                corporate(
                        "00123456",
                        "Petrovsky Capital Limited",
                        "11111111",
                        "United Kingdom",
                        "ownership-of-shares-75-to-100-percent"),
                // 99999999 is controlled by the listed person but dissolved (not in company data)
                person(
                        "99999999",
                        "Ivan",
                        "Sergeyevich",
                        "Petrovsky",
                        3,
                        1970,
                        "ownership-of-shares-75-to-100-percent",
                        null),
                // owners of the listed company 00123456: a minority holder (kept as an owner),
                // a ceased one (not), a protected one and a no-owner statement (not)
                person(
                        "00123456",
                        "Maria",
                        null,
                        "Lindqvist",
                        7,
                        1981,
                        "ownership-of-shares-25-to-50-percent",
                        null,
                        "Swedish"),
                person(
                        "00123456",
                        "Olaf",
                        null,
                        "Berg",
                        2,
                        1960,
                        "ownership-of-shares-25-to-50-percent",
                        "2021-06-01",
                        "Norwegian"),
                "{\"company_number\":\"00123456\",\"data\":{\"kind\":"
                        + "\"super-secure-person-with-significant-control\",\"ceased\":false,"
                        + "\"links\":{\"self\":\"/company/00123456/persons-with-significant-"
                        + "control/super-secure/ss1\"}}}",
                "{\"company_number\":\"00123456\",\"data\":{\"kind\":"
                        + "\"persons-with-significant-control-statement\",\"statement\":"
                        + "\"psc-exists-but-not-identified\"}}",
                "{\"company_number\":\"12121212\",\"data\":{\"kind\":"
                        + "\"persons-with-significant-control-statement\",\"statement\":"
                        + "\"no-individual-or-entity-with-signficant-control\"}}",
                "{\"data\":{\"kind\":\"totals#persons-of-significant-control-snapshot\"}}");
    }

    /** The free company data CSV for the live companies. */
    static String companies() {
        return "CompanyName, CompanyNumber,RegAddress.CareOf,RegAddress.POBox,"
                + "RegAddress.AddressLine1, RegAddress.AddressLine2,RegAddress.PostTown,"
                + "RegAddress.County,RegAddress.Country,RegAddress.PostCode,CompanyCategory,"
                + "CompanyStatus,CountryOfOrigin,DissolutionDate,IncorporationDate,"
                + "PreviousName_1.CONDATE, PreviousName_1.CompanyName\n"
                + row("PETROVSKY CAPITAL LIMITED", "11111111", "OLD PCL LIMITED")
                + row("NAMESAKE LIMITED", "22222222", "")
                + row("NORTHWIND PROPERTY LIMITED", "66666666", "")
                + row("NORTHWIND RETAIL LIMITED", "77777777", "")
                + row("VOLGA UK LIMITED", "88888888", "")
                + row("NORTHWIND HOLDINGS LIMITED", "00123456", "");
    }

    private static String row(String name, String number, String previous) {
        return "\""
                + name
                + "\",\""
                + number
                + "\",\"\",\"\",\"1, HIGH STREET\",\"\",\"LONDON\","
                + "\"\",\"UNITED KINGDOM\",\"EC1A 1AA\",\"Private Limited Company\",\"Active\","
                + "\"United Kingdom\",\"\",\"01/02/2015\",\"\",\""
                + previous
                + "\"\n";
    }

    static String person(
            String company,
            String given,
            String middle,
            String family,
            int month,
            int year,
            String nature,
            String ceased) {
        return person(company, given, middle, family, month, year, nature, ceased, "Russian");
    }

    static String person(
            String company,
            String given,
            String middle,
            String family,
            int month,
            int year,
            String nature,
            String ceased,
            String nationality) {
        return "{\"company_number\":\""
                + company
                + "\",\"data\":{"
                + (ceased == null ? "" : "\"ceased_on\":\"" + ceased + "\",")
                + "\"kind\":\"individual-person-with-significant-control\","
                + "\"name\":\"Mr "
                + given
                + " "
                + family
                + "\","
                + "\"name_elements\":{\"title\":\"Mr\",\"forename\":\""
                + given
                + "\","
                + (middle == null ? "" : "\"middle_name\":\"" + middle + "\",")
                + "\"surname\":\""
                + family.toUpperCase()
                + "\"},"
                + "\"date_of_birth\":{\"month\":"
                + month
                + ",\"year\":"
                + year
                + "},"
                + "\"nationality\":\""
                + nationality
                + "\",\"country_of_residence\":\"Cyprus\","
                + "\"natures_of_control\":[\""
                + nature
                + "\"],"
                + "\"notified_on\":\"2019-05-01\"}}";
    }

    static String corporate(
            String company, String name, String number, String country, String nature) {
        return "{\"company_number\":\""
                + company
                + "\",\"data\":{"
                + "\"kind\":\"corporate-entity-person-with-significant-control\","
                + "\"name\":\""
                + name
                + "\","
                + "\"identification\":{\"country_registered\":\""
                + country
                + "\","
                + "\"legal_form\":\"Limited\",\"registration_number\":\""
                + number
                + "\"},"
                + "\"natures_of_control\":[\""
                + nature
                + "\"],"
                + "\"notified_on\":\"2018-02-01\"}}";
    }

    static NameInfo name(String full) {
        return new NameInfo(
                full, null, null, null, null, NameType.PRIMARY, NameStrength.STRONG, null);
    }

    private static SanctionedEntity entity(
            String id,
            EntityType type,
            ListSource list,
            NameInfo name,
            List<Identifier> identifiers,
            List<LocalDate> born,
            String program,
            String... countries) {
        return new SanctionedEntity(
                id,
                type,
                list,
                name,
                List.of(),
                List.of(),
                identifiers,
                List.of(countries),
                List.of(),
                born,
                List.of(),
                null,
                List.of(new SanctionsProgram(program, program, list)),
                Instant.parse("2022-03-15T00:00:00Z"),
                Instant.parse("2022-03-15T00:00:00Z"),
                Set.of(RiskTopic.SANCTION),
                List.of());
    }
}
