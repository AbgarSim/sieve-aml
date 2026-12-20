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

class KeEnvironmentLandCourtJudgesProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                KeEnvironmentLandCourtJudgesProviderTest.class.getResourceAsStream(
                        "/ke_environment_land_court_judges_sample.html")) {
            return KeEnvironmentLandCourtJudgesProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryJudgeCardWhenParsingThePage() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "ke-elcj-33431",
                        "ke-elcj-33435",
                        "ke-elcj-33439",
                        "ke-elcj-33855",
                        "ke-elcj-33888",
                        "ke-elcj-38245",
                        "ke-elcj-38254",
                        "ke-elcj-38263");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.listSource())
                                    .isEqualTo(ListSource.KE_ENVIRONMENT_LAND_COURT_JUDGES);
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("KE");
                        });
    }

    @Test
    void shouldDropStyleAndTitlesWhenTheStyleVaries() throws IOException {
        assertThat(sample())
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Oscar Amugo Angote",
                        "John M. Mutungi",
                        "Antony Oteng’o Ombwayo",
                        "J.G. Kemei",
                        "Onga-rora Fred Nyagaka",
                        "John Walter Wanyonyi",
                        "Charity Chebii Oluoch",
                        "Robert Omondi Owino");
    }

    @Test
    void shouldKeepDesignationAndGenderWhenReadingACard() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(0).remarks())
                .isEqualTo(
                        "Presiding Judge, Environment and Land Court of Kenya; styled Hon. Mr."
                                + " Justice Oscar Amugo Angote");
        assertThat(entities.get(0).gender()).isEqualTo(Gender.MALE);
        assertThat(entities.get(6).gender()).isEqualTo(Gender.FEMALE);
        assertThat(entities.get(4).gender()).isNull();
    }

    @Test
    void shouldFailWhenThePageHasNoJudges() {
        assertThatThrownBy(() -> KeEnvironmentLandCourtJudgesProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
