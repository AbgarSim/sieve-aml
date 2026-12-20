package dev.sieve.ingest.kejudges;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class KeEmploymentLabourCourtJudgesProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                KeEmploymentLabourCourtJudgesProviderTest.class.getResourceAsStream(
                        "/ke_employment_labour_court_judges_sample.html")) {
            return KeEmploymentLabourCourtJudgesProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryJudgeCardWhenParsingThePage() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "ke-elrcj-33298",
                        "ke-elrcj-33302",
                        "ke-elrcj-33304",
                        "ke-elrcj-33346",
                        "ke-elrcj-33350",
                        "ke-elrcj-33352");
        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Maureen Onyango",
                        "Monica Mbaru",
                        "DK Njagi Marete",
                        "Rutto Stella Chemtai",
                        "Kitiku Agnes Mueni-Nzei",
                        "Nderitu David Njagi");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.listSource())
                                    .isEqualTo(ListSource.KE_EMPLOYMENT_LABOUR_COURT_JUDGES);
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                        });
    }

    @Test
    void shouldSpellOutTheCourtWhenTheDesignationUsesItsInitials() throws IOException {
        SanctionedEntity m = sample().get(1);

        assertThat(m.remarks())
                .isEqualTo(
                        "Principal Judge, ELRC (Employment and Labour Relations Court of Kenya);"
                                + " styled Hon. Lady Justice Monica Mbaru");
        assertThat(m.programs())
                .singleElement()
                .satisfies(
                        p ->
                                assertThat(p.name())
                                        .isEqualTo(
                                                "Judge of the Employment and Labour Relations"
                                                        + " Court of Kenya"));
    }

    @Test
    void shouldSetGenderWhenLadyIsWrittenInLowerCase() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(3).gender()).isEqualTo(Gender.FEMALE);
        assertThat(entities.get(2).gender()).isEqualTo(Gender.MALE);
    }

    @Test
    void shouldFailWhenThePageHasNoJudges() {
        assertThatThrownBy(() -> KeEmploymentLabourCourtJudgesProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
