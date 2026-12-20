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

class KeCourtOfAppealJudgesProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                KeCourtOfAppealJudgesProviderTest.class.getResourceAsStream(
                        "/ke_court_of_appeal_judges_sample.html")) {
            return KeCourtOfAppealJudgesProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryJudgeCardWhenParsingThePage() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "ke-caj-33373",
                        "ke-caj-33375",
                        "ke-caj-33385",
                        "ke-caj-33391",
                        "ke-caj-33407",
                        "ke-caj-33415",
                        "ke-caj-38409",
                        "ke-caj-38430");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.listSource())
                                    .isEqualTo(ListSource.KE_COURT_OF_APPEAL_JUDGES);
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("KE");
                            assertThat(e.programs())
                                    .singleElement()
                                    .satisfies(
                                            p ->
                                                    assertThat(p.code())
                                                            .isEqualTo("KE-COURT-OF-APPEAL"));
                        });
    }

    @Test
    void shouldDropStyleTitlesAndHonoursWhenReadingTheName() throws IOException {
        assertThat(sample())
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Daniel Kiio Musinga",
                        "Wanjiru Karanja",
                        "Gatembu Kairu",
                        "Fatuma Sichale",
                        "Kibaya Imaana Laibuta",
                        "Lydia Achode",
                        "Chacha Mwita",
                        "Byram Ongaya");
    }

    @Test
    void shouldKeepDesignationStyleAndGenderWhenReadingACard() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(2).remarks())
                .isEqualTo(
                        "President-Elect, Court of Appeal of Kenya; styled Hon. Mr. Justice"
                                + " Gatembu Kairu, FCIArb");
        assertThat(entities.get(2).gender()).isEqualTo(Gender.MALE);
        assertThat(entities.get(5).gender()).isEqualTo(Gender.FEMALE);
        assertThat(entities.get(0).gender()).isNull();
        assertThat(entities.get(0).images())
                .singleElement()
                .satisfies(
                        i ->
                                assertThat(i.url())
                                        .isEqualTo(
                                                "https://judiciary.go.ke/wp-content/uploads/"
                                                        + "2024/05/Hon.-Justice-Daniel-Kiio-Musinga.png"));
    }

    @Test
    void shouldFailWhenThePageHasNoJudges() {
        assertThatThrownBy(() -> KeCourtOfAppealJudgesProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("Court of Appeal");
    }
}
