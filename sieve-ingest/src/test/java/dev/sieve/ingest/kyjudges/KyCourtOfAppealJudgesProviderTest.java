package dev.sieve.ingest.kyjudges;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class KyCourtOfAppealJudgesProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                KyCourtOfAppealJudgesProviderTest.class.getResourceAsStream(
                        "/ky_court_of_appeal_judges_sample.html")) {
            return KyCourtOfAppealJudgesProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadSittingAndFormerJudgesWhenParsingThePage() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "ky-caj-7653",
                        "ky-caj-7647",
                        "ky-caj-7655",
                        "ky-caj-7521",
                        "ky-caj-8410",
                        "ky-caj-7660",
                        "ky-caj-7651");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.listSource())
                                    .isEqualTo(ListSource.KY_COURT_OF_APPEAL_JUDGES);
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                        });
        assertThat(entities.get(0).remarks())
                .isEqualTo(
                        "Judge of the Court of Appeal of the Cayman Islands; styled Hon. Justice"
                                + " John Martin KC");
        assertThat(entities.get(6).remarks())
                .startsWith("Former Judge of the Court of Appeal of the Cayman Islands;");
    }

    @Test
    void shouldDropRightHonourableSirAndPostNominalsWhenReadingTheName() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "John Martin",
                        "Richard Field",
                        "Jack Beatson",
                        "Anthony Smellie",
                        "Clare Montgomery",
                        "George Newman",
                        "Bernard Rix");
        assertThat(entities.get(3).remarks())
                .isEqualTo(
                        "Former Chief Justice, Judge of the Court of Appeal of the Cayman Islands;"
                                + " styled Rt. Hon. Sir Anthony Smellie KCMG KC PC");
    }

    @Test
    void shouldLinkThePhotoToTheJudgesPageWhenTheCardHasOne() throws IOException {
        assertThat(sample().get(0).images())
                .singleElement()
                .satisfies(
                        i -> {
                            assertThat(i.url())
                                    .isEqualTo(
                                            "https://judicial.ky/wp-content/uploads/"
                                                    + "john-martin-col.jpg");
                            assertThat(i.pageUrl())
                                    .isEqualTo(
                                            "https://judicial.ky/team/"
                                                    + "hon-justice-sir-john-martin-kc/");
                        });
    }

    @Test
    void shouldFailWhenThePageHasNoJudges() {
        assertThatThrownBy(() -> KyCourtOfAppealJudgesProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("Court of Appeal");
    }
}
