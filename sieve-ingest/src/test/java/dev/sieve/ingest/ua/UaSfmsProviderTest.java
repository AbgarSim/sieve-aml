package dev.sieve.ingest.ua;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class UaSfmsProviderTest {

    private static final UaSfmsProvider PROVIDER =
            new UaSfmsProvider(URI.create("http://localhost/list.xml"), HttpClient.newHttpClient());

    // Seven records of the real BlackListFull.xml (version 541 of 11 Dec 2026, read 2026-12-19):
    // two UN entries, two people convicted by Ukrainian courts and three groups on the national
    // list of terrorist organisations. Long comments are shortened.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in = UaSfmsProviderTest.class.getResourceAsStream("/ua_sfms_sample.xml")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    private static SanctionedEntity byId(String id) throws Exception {
        return sample().stream().filter(e -> e.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void shouldSkipUnSecurityCouncilEntriesWhenParsingSample() throws Exception {
        assertThat(sample())
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "ua-sfms-1652",
                        "ua-sfms-1653",
                        "ua-sfms-1818",
                        "ua-sfms-1822",
                        "ua-sfms-1823");
    }

    @Test
    void shouldMapConvictedPersonWhenLatinNameIsGiven() throws Exception {
        SanctionedEntity e = byId("ua-sfms-1653");
        assertThat(e.listSource()).isEqualTo(ListSource.UA_SFMS);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().fullName()).isEqualTo("EROL Anar Alik oglu");
        assertThat(e.primaryName().script()).isEqualTo(ScriptType.LATIN);
        assertThat(e.aliases())
                .extracting(NameInfo::fullName, NameInfo::script)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(
                                "ЕРОЛ Анар Алік огли", ScriptType.CYRILLIC));
        assertThat(e.datesOfBirth()).containsExactly(LocalDate.of(1988, 8, 5));
        assertThat(e.placesOfBirth()).containsExactly("Азербайджанська Республіка, місто Баку");
        assertThat(e.nationalities()).containsExactly("Азербайджанська Республіка");
        assertThat(e.citizenships()).containsExactly("Азербайджанська Республіка");
        assertThat(e.identifiers()).hasSize(1);
        Identifier doc = e.identifiers().get(0);
        assertThat(doc.type()).isEqualTo(IdentifierType.OTHER);
        assertThat(doc.value()).isEqualTo("серія С № 00206629");
        assertThat(doc.remarks()).startsWith("issued 2014-02-14, Міністерство закордонних справ");
        assertThat(e.addresses())
                .singleElement()
                .satisfies(a -> assertThat(a.fullAddress()).contains("м. Харків"));
        assertThat(e.remarks()).contains("Терористична діяльність").contains("641/11752/15-к");
        assertThat(e.programs())
                .singleElement()
                .satisfies(p -> assertThat(p.name()).isEqualTo("Рішення суду"));
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2023-04-25T00:00:00Z"));
        assertThat(e.topics()).containsExactly(RiskTopic.SANCTION);
    }

    @Test
    void shouldAddCountryToAddressWhenGivenSeparately() throws Exception {
        SanctionedEntity e = byId("ua-sfms-1652");
        assertThat(e.primaryName().fullName()).isEqualTo("KHAKMI YASER");
        assertThat(e.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("ХАКМІ ЯСЕР М. РАСУЛ");
        assertThat(e.citizenships()).containsExactly("Україна");
        assertThat(e.nationalities()).isEmpty();
        assertThat(e.addresses())
                .singleElement()
                .satisfies(a -> assertThat(a.fullAddress()).endsWith("61121, Україна"));
    }

    @Test
    void shouldMapOrganisationWithAliasesAndRegistrationNumber() throws Exception {
        SanctionedEntity e = byId("ua-sfms-1818");
        assertThat(e.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(e.primaryName().fullName()).isEqualTo("Vsevelikoje voisko Donskoje");
        assertThat(e.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly(
                        "Всевеликое войско Донское",
                        "Всевелике військо Донське",
                        "Don Republic",
                        "International Union of Public Associations \"Vsevelikoje voisko Donskoje\"",
                        "VVD",
                        "Донська Республіка",
                        "Міжнародна спілка громадських об’єднань \"Всевелике військо Донське\"",
                        "ВВД");
        assertThat(e.aliases()).allSatisfy(a -> assertThat(a.nameType()).isEqualTo(NameType.AKA));
        assertThat(e.identifiers())
                .extracting(Identifier::type, Identifier::value)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(
                                IdentifierType.REGISTRATION_NUMBER, "ОКПО 46573020"));
        assertThat(e.datesOfBirth()).isEmpty();
        assertThat(e.placesOfBirth()).isEmpty();
        assertThat(e.remarks()).startsWith("Founded: 1995-04-12, російська федерація\n");
        assertThat(e.programs().get(0).name())
                .isEqualTo("Перелік терористичних організацій (груп)");
    }

    @Test
    void shouldKeepFoundingDateAsWrittenWhenNotAFullDate() throws Exception {
        assertThat(byId("ua-sfms-1822").remarks())
                .startsWith("Founded: квітень 2014, м. Брянка Алчевського району");
        SanctionedEntity viking = byId("ua-sfms-1823");
        assertThat(viking.remarks()).startsWith("Founded: 2014, м. Кальміуське");
        assertThat(viking.aliases()).hasSize(2);
    }

    @Test
    void shouldReadCompactDatesOnly() {
        assertThat(UaSfmsProvider.compactDate("19711119")).isEqualTo(LocalDate.of(1971, 11, 19));
        assertThat(UaSfmsProvider.compactDate("2014")).isNull();
        assertThat(UaSfmsProvider.compactDate("20141399")).isNull();
        assertThat(UaSfmsProvider.compactDate(null)).isNull();
    }

    @Test
    void shouldFailWhenFileHasNoRecords() {
        byte[] empty =
                "<list-terror><count-record>0</count-record></list-terror>"
                        .getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> PROVIDER.parseResponse(empty))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("no acount-list");
    }
}
