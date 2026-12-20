package dev.sieve.ingest.auparliament;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class AuParliamentProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                AuParliamentProviderTest.class.getResourceAsStream("/au_parliament_sample.json")) {
            return AuParliamentProvider.parse(new ObjectMapper().readTree(in));
        }
    }

    private static SanctionedEntity byId(String id) throws Exception {
        return sample().stream().filter(e -> e.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void shouldReadOnlySittingParliamentariansWhenAFormerOneIsListed() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "au-mp-R36",
                        "au-mp-315618",
                        "au-mp-290544",
                        "au-mp-25813",
                        "au-mp-E5D",
                        "au-mp-140651",
                        "au-mp-BK6",
                        "au-mp-309484");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.nationalities()).containsExactly("AU"));
    }

    @Test
    void shouldMapAHouseMemberWhenTheRecordIsComplete() throws Exception {
        SanctionedEntity e = byId("au-mp-R36");

        assertThat(e.primaryName().fullName()).isEqualTo("Anthony Norman ALBANESE");
        assertThat(e.primaryName().givenName()).isEqualTo("Anthony");
        assertThat(e.primaryName().middleName()).isEqualTo("Norman");
        assertThat(e.primaryName().familyName()).isEqualTo("ALBANESE");
        assertThat(e.primaryName().title()).isEqualTo("Hon.");
        assertThat(e.datesOfBirth()).containsExactly(LocalDate.of(1963, 3, 2));
        assertThat(e.gender()).isEqualTo(Gender.MALE);
        assertThat(e.remarks())
                .isEqualTo(
                        "Member of the Australian House of Representatives for Grayndler, New"
                                + " South Wales; party: Australian Labor Party");
        assertThat(e.programs()).extracting(p -> p.code()).containsExactly("AU-HOUSE");
    }

    @Test
    void shouldKeepThePreferredNameAsAnAliasWhenOneIsGiven() throws Exception {
        SanctionedEntity e = byId("au-mp-140651");

        assertThat(e.primaryName().fullName()).isEqualTo("Deborah Mary O'NEILL");
        assertThat(e.aliases()).extracting(NameInfo::fullName).containsExactly("Deb O'NEILL");
    }

    @Test
    void shouldMakeASenatorWhenThereIsNoElectorate() throws Exception {
        SanctionedEntity e = byId("au-mp-290544");

        assertThat(e.primaryName().title()).isEqualTo("Dr");
        assertThat(e.remarks()).isEqualTo("Senator for Victoria; party: Australian Labor Party");
        assertThat(e.programs()).extracting(p -> p.code()).containsExactly("AU-SENATE");
        assertThat(e.gender()).isEqualTo(Gender.FEMALE);
    }

    @Test
    void shouldUseTheHomeStateWhenASenatorHasNoSenateState() throws Exception {
        assertThat(byId("au-mp-25813").remarks())
                .isEqualTo("Senator for Tasmania; party: Australian Greens");
    }

    @Test
    void shouldSitInTheHouseWhenAFormerSenatorHasAnElectorate() throws Exception {
        SanctionedEntity e = byId("au-mp-E5D");

        assertThat(e.remarks())
                .isEqualTo(
                        "Member of the Australian House of Representatives for New England, New"
                                + " South Wales; party: One Nation; born 1967");
        assertThat(e.datesOfBirth()).isEmpty();
    }

    @Test
    void shouldLeaveTheBirthDateEmptyWhenTheHandbookHasNone() throws Exception {
        assertThat(byId("au-mp-309484").datesOfBirth()).isEmpty();
    }

    @Test
    void shouldFailWhenNoOneSits() {
        assertThatThrownBy(
                        () ->
                                AuParliamentProvider.parse(
                                        new ObjectMapper().readTree("{\"value\":[]}")))
                .isInstanceOf(ListIngestionException.class);
    }
}
