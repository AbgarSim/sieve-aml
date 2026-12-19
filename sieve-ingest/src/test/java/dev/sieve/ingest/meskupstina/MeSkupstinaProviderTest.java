package dev.sieve.ingest.meskupstina;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class MeSkupstinaProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                MeSkupstinaProviderTest.class.getResourceAsStream("/me_skupstina_sample.json")) {
            return MeSkupstinaProvider.parse(new ObjectMapper().readTree(in));
        }
    }

    @Test
    void shouldReadEveryMemberWhenTheAnswerIsParsed() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "me-mp-3667",
                        "me-mp-3738",
                        "me-mp-3761",
                        "me-mp-3785",
                        "me-mp-3791",
                        "me-mp-3676",
                        "me-mp-3631",
                        "me-mp-3782");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.nationalities()).containsExactly("ME"));
    }

    @Test
    void shouldMapThePresidentWhenTheFlagIsSet() throws IOException {
        SanctionedEntity m = sample().get(0);

        assertThat(m.primaryName().fullName()).isEqualTo("Andrija Mandić");
        assertThat(m.datesOfBirth()).containsExactly(LocalDate.of(1965, 1, 19));
        assertThat(m.placesOfBirth()).containsExactly("Šavnik");
        assertThat(m.remarks())
                .startsWith("President of the Parliament of Montenegro; electoral list: ")
                .endsWith(
                        "; party: Nova srpska demokratija (NSD); Klub poslanika ZBCG - Nova srpska"
                                + " demokratija");
        assertThat(m.images())
                .singleElement()
                .satisfies(
                        i ->
                                assertThat(i.url())
                                        .startsWith(
                                                "https://media-api.skupstina.me/media/skupstina/"
                                                        + "2022/09/22/1663830528-am1.png"));
    }

    @Test
    void shouldMarkFormerMembersWhenTheTermHasExpired() throws IOException {
        SanctionedEntity m = sample().get(2);

        assertThat(m.primaryName().fullName()).isEqualTo("Ilir Çapuni");
        assertThat(m.remarks()).startsWith("Former member of the Parliament of Montenegro;");
        assertThat(m.datesOfBirth()).isEmpty();
        assertThat(sample().get(1).remarks())
                .startsWith("Vice-President of the Parliament of Montenegro;");
    }

    @Test
    void shouldReadDatesOfBirthWhenWrittenWithMonthNamesOrNumbers() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(3).datesOfBirth()).containsExactly(LocalDate.of(1988, 10, 29));
        assertThat(entities.get(4).datesOfBirth()).isEmpty();
        assertThat(entities.get(6).datesOfBirth()).containsExactly(LocalDate.of(1979, 11, 12));
        assertThat(MeSkupstinaProvider.date("7.  januar 1968."))
                .isEqualTo(LocalDate.of(1968, 1, 7));
        assertThat(MeSkupstinaProvider.date("1. 09. 1959.")).isEqualTo(LocalDate.of(1959, 9, 1));
    }

    @Test
    void shouldLeavePartyOutWhenTheMemberHasNone() throws IOException {
        assertThat(sample().get(5).remarks())
                .isEqualTo(
                        "Member of the Parliament of Montenegro; Klub poslanika Demokratske"
                                + " partije socijalista");
    }

    @Test
    void shouldFailWhenTheAnswerHasNoMembers() {
        assertThatThrownBy(
                        () ->
                                MeSkupstinaProvider.parse(
                                        new ObjectMapper().readTree("{\"data\":{\"data\":[]}}")))
                .isInstanceOf(ListIngestionException.class);
    }
}
