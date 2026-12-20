package dev.sieve.ingest.kejudges;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class KeHighCourtJudgesProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                KeHighCourtJudgesProviderTest.class.getResourceAsStream(
                        "/ke_high_court_judges_sample.html")) {
            return KeHighCourtJudgesProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryJudgeCardWhenParsingThePage() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "ke-hcj-33456",
                        "ke-hcj-33468",
                        "ke-hcj-33472",
                        "ke-hcj-33502",
                        "ke-hcj-33580",
                        "ke-hcj-33745",
                        "ke-hcj-33767",
                        "ke-hcj-33780",
                        "ke-hcj-38227");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.nationalities()).containsExactly("KE"));
    }

    @Test
    void shouldDropStyleTitlesAndHonoursWhenReadingTheName() throws IOException {
        assertThat(sample())
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Eric Kennedy Okumu Ogola",
                        "Joseph K. Sergon",
                        "Kanyi Kimondo",
                        "Jacqueline N. Kamau",
                        "Anne Colleta Apondi Adwera-Ong’injo",
                        "Nixon Wanyama Sifuna",
                        "Freda Mugambi",
                        "Alice Chepngetich Bett Soi",
                        "Nabil Mokaya Orina");
    }

    @Test
    void shouldKeepDesignationAndStyleWhenTheJudgeIsPrincipalJudge() throws IOException {
        SanctionedEntity m = sample().get(0);

        assertThat(m.remarks())
                .isEqualTo(
                        "Principal Judge, High Court of Kenya; styled Hon. Justice Eric Kennedy"
                                + " Okumu Ogola, EBS");
        assertThat(m.gender()).isNull();
        assertThat(m.images())
                .singleElement()
                .satisfies(
                        i ->
                                assertThat(i.pageUrl())
                                        .isEqualTo(
                                                "https://judiciary.go.ke/team_member/"
                                                        + "hon-justice-eric-kennedy-okumu-ogola-ebs/"));
    }

    @Test
    void shouldSetGenderWhenTheStyleIsLadyOrMrJustice() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(2).gender()).isEqualTo(Gender.MALE);
        assertThat(entities.get(3).gender()).isEqualTo(Gender.FEMALE);
        assertThat(entities.get(7).gender()).isEqualTo(Gender.FEMALE);
        assertThat(entities.get(3).remarks())
                .isEqualTo(
                        "Judge, High Court of Kenya; styled Hon.Lady Justice Jacqueline N. Kamau");
    }

    @Test
    void shouldFailWhenThePageHasNoJudges() {
        assertThatThrownBy(() -> KeHighCourtJudgesProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
