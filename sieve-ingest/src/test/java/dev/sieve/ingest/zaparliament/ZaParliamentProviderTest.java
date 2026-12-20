package dev.sieve.ingest.zaparliament;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class ZaParliamentProviderTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 19);

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                ZaParliamentProviderTest.class.getResourceAsStream("/za_parliament_sample.json")) {
            return ZaParliamentProvider.parse(in.readAllBytes(), TODAY);
        }
    }

    private static SanctionedEntity byId(String id) throws Exception {
        return sample().stream().filter(e -> e.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void shouldKeepOnlySittingMembersWhenMembershipsHaveEnded() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "za-mp-639",
                        "za-mp-4174",
                        "za-mp-11308",
                        "za-mp-4534",
                        "za-mp-21975",
                        "za-mp-27502");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.nationalities()).containsExactly("ZA"));
    }

    @Test
    void shouldMapANationalAssemblyMemberWhenTheRecordIsComplete() throws Exception {
        SanctionedEntity e = byId("za-mp-639");

        assertThat(e.primaryName().fullName()).isEqualTo("Knowledge Malusi Nkanyezi Gigaba");
        assertThat(e.primaryName().givenName()).isEqualTo("Knowledge Malusi Nkanyezi");
        assertThat(e.primaryName().familyName()).isEqualTo("Gigaba");
        assertThat(e.primaryName().title()).isEqualTo("Mr");
        assertThat(e.aliases()).extracting(NameInfo::fullName).containsExactly("Malusi Gigaba");
        assertThat(e.datesOfBirth()).containsExactly(LocalDate.of(1971, 8, 30));
        assertThat(e.gender()).isEqualTo(Gender.MALE);
        assertThat(e.remarks())
                .isEqualTo(
                        "Member of the National Assembly of South Africa since 2024-06-14; party:"
                                + " African National Congress (ANC)");
        assertThat(e.programs()).extracting(p -> p.code()).containsExactly("ZA-NA");
    }

    @Test
    void shouldNameTheOfficeWhenAMemberHoldsOneInTheHouse() throws Exception {
        assertThat(byId("za-mp-4174").remarks())
                .startsWith("Member of the National Assembly of South Africa (Speaker) since");
    }

    @Test
    void shouldGiveTheProvinceWhenTheMemberIsAnNcopDelegate() throws Exception {
        SanctionedEntity ceza = byId("za-mp-11308");
        SanctionedEntity chair = byId("za-mp-4534");

        assertThat(ceza.remarks())
                .isEqualTo(
                        "Delegate to the National Council of Provinces of South Africa for"
                                + " Mpumalanga since 2024-06-15; party: Economic Freedom Fighters"
                                + " (EFF)");
        assertThat(ceza.programs()).extracting(p -> p.code()).containsExactly("ZA-NCOP");
        assertThat(chair.remarks())
                .startsWith(
                        "Delegate to the National Council of Provinces of South Africa for"
                                + " Mpumalanga (Chairperson) since 2024-06-15");
        assertThat(chair.gender()).isEqualTo(Gender.FEMALE);
    }

    @Test
    void shouldLeaveBirthDateAndGenderEmptyWhenTheExportHasNone() throws Exception {
        SanctionedEntity e = byId("za-mp-21975");

        assertThat(e.datesOfBirth()).isEmpty();
        assertThat(e.gender()).isNull();
        assertThat(e.remarks()).endsWith("party: Umkhonto Wesizwe");
    }

    @Test
    void shouldNameThePartyOnceWhenTheMemberHoldsTwoPartyPosts() throws Exception {
        assertThat(byId("za-mp-27502").remarks())
                .isEqualTo(
                        "Member of the National Assembly of South Africa since 2024-11-11; party:"
                                + " Patriotic Alliance (PA)");
    }

    @Test
    void shouldFailWhenNoOneSits() {
        byte[] empty = "{\"organizations\":[],\"persons\":[]}".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> ZaParliamentProvider.parse(empty, TODAY))
                .isInstanceOf(ListIngestionException.class);
    }

    @Test
    void shouldFailWhenTheBodyIsNotJson() {
        byte[] html = "<html></html>".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> ZaParliamentProvider.parse(html, TODAY))
                .isInstanceOf(ListIngestionException.class);
    }
}
