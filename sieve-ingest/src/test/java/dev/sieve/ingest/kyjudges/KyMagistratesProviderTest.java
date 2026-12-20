package dev.sieve.ingest.kyjudges;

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

class KyMagistratesProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                KyMagistratesProviderTest.class.getResourceAsStream(
                        "/ky_magistrates_sample.html")) {
            return KyMagistratesProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadSittingAndFormerMagistratesWhenParsingThePage() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly("ky-mag-7572", "ky-mag-7571", "ky-mag-18168", "ky-mag-7570");
        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Philippa McFarlane", "Vanessa Allard", "Duane Murray", "Kirsty-Ann Gunn");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.listSource()).isEqualTo(ListSource.KY_MAGISTRATES);
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                        });
        assertThat(entities.get(3).remarks())
                .isEqualTo(
                        "Former Magistrate of the Summary Court of the Cayman Islands; styled Her"
                                + " Hon. Mrs. Kirsty-Ann Gunn");
    }

    @Test
    void shouldSetGenderWhenTheStyleIsHisOrHerHonour() throws IOException {
        assertThat(sample())
                .extracting(SanctionedEntity::gender)
                .containsExactly(Gender.FEMALE, Gender.FEMALE, Gender.MALE, Gender.FEMALE);
    }

    @Test
    void shouldFailWhenThePageHasNoMagistrates() {
        assertThatThrownBy(() -> KyMagistratesProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
