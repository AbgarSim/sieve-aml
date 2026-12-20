package dev.sieve.ingest.bysovrep;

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

class ByCouncilOfTheRepublicProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                ByCouncilOfTheRepublicProviderTest.class.getResourceAsStream(
                        "/by_council_republic_sample.html")) {
            return ByCouncilOfTheRepublicProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEverySenatorWhenParsingTheList() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "by-cr-518",
                        "by-cr-519",
                        "by-cr-520",
                        "by-cr-521",
                        "by-cr-522",
                        "by-cr-523",
                        "by-cr-524");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.listSource())
                                    .isEqualTo(ListSource.BY_COUNCIL_OF_THE_REPUBLIC);
                            assertThat(e.nationalities()).containsExactly("BY");
                            assertThat(e.remarks()).doesNotContain("<").doesNotEndWith("; B");
                        });
    }

    @Test
    void shouldKeepNamePostsAndPhotoWhenReadingASenator() throws IOException {
        SanctionedEntity s = sample().get(0);

        assertThat(s.primaryName().fullName()).isEqualTo("Akulovich Irina");
        assertThat(s.primaryName().familyName()).isEqualTo("Akulovich");
        assertThat(s.primaryName().givenName()).isEqualTo("Irina");
        assertThat(s.remarks())
                .isEqualTo(
                        "Member of the Council of the Republic of Belarus; Member of the Standing"
                                + " Committee of the Council of the Republic of the National Assembly"
                                + " of the Republic of Belarus for Legislation and State"
                                + " Administration; Elected member of the Council of the Republic of"
                                + " the National Assembly of the Republic of Belarus of the 6th"
                                + " convocation from Mogilev Province");
        assertThat(s.images().get(0).url())
                .isEqualTo("https://sovrep.gov.by/images/storage/person/thumb/000897_867226.jpg");
        assertThat(s.images().get(0).pageUrl())
                .isEqualTo("https://sovrep.gov.by/en/senators-en/view/akulovich-irina-518/");
    }

    @Test
    void shouldFailWhenThePageHasNoSenators() {
        assertThatThrownBy(() -> ByCouncilOfTheRepublicProvider.parse("<html><body></body></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
