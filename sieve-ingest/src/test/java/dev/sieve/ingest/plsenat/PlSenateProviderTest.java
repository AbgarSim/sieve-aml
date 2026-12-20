package dev.sieve.ingest.plsenat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class PlSenateProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                PlSenateProviderTest.class.getResourceAsStream("/pl_senate_sample.html")) {
            return PlSenateProvider.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEverySenatorWhenParsingTheListPage() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "pl-sen-994",
                        "pl-sen-997",
                        "pl-sen-998",
                        "pl-sen-1102",
                        "pl-sen-1098",
                        "pl-sen-116");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.listSource()).isEqualTo(ListSource.PL_SENATE);
                            assertThat(e.nationalities()).containsExactly("PL");
                        });
    }

    @Test
    void shouldKeepNameTermAndPhotoWhenReadingASenator() throws IOException {
        SanctionedEntity s = sample().get(4);

        assertThat(s.primaryName().fullName()).isEqualTo("Krzysztof Bieńkowski");
        assertThat(s.remarks()).isEqualTo("Senator of the Republic of Poland, term 11");
        assertThat(s.images()).hasSize(1);
        assertThat(s.images().get(0).url())
                .startsWith("https://www.senat.gov.pl/gfx/senat/")
                .endsWith(".jpg");
        assertThat(s.images().get(0).pageUrl())
                .isEqualTo(
                        "https://www.senat.gov.pl/en/senators/lista-senatorow/"
                                + "senator,1098,11,krzysztof-bienkowski.html");
    }

    @Test
    void shouldFailWhenThePageHasNoSenators() {
        assertThatThrownBy(() -> PlSenateProvider.parse("<html><body></body></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
