package dev.sieve.ingest.cisenat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class CiSenateProviderTest {

    private static String sample() throws IOException {
        try (InputStream in =
                CiSenateProviderTest.class.getResourceAsStream("/ci_senate_sample.html")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void shouldReadEverySenatorWhenParsingTheSenatorsTab() throws Exception {
        List<SanctionedEntity> entities = CiSenateProvider.parse(sample());

        assertThat(entities).hasSize(8);
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.id()).startsWith("ci-sen-");
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("CI");
                        });
        assertThat(entities).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
    }

    @Test
    void shouldMarkThePresidentWhenTheCardHasAnOffice() throws Exception {
        SanctionedEntity president = CiSenateProvider.parse(sample()).get(0);

        assertThat(president.primaryName().fullName()).isEqualTo("KANDIA KAMISSOKO CAMARA");
        assertThat(president.remarks()).isEqualTo("Présidente du Sénat (Côte d'Ivoire)");
        assertThat(president.images().get(0).url())
                .isEqualTo("https://www.senat.ci/upload/image_site/1816982341641113.jpg");
    }

    @Test
    void shouldKeepNamesAsPublishedWhenReadingSenators() throws Exception {
        List<SanctionedEntity> entities = CiSenateProvider.parse(sample());

        assertThat(entities.get(1).primaryName().fullName()).isEqualTo("ABDOULAYE TANO");
        assertThat(entities.get(1).remarks()).isEqualTo("Member of the Senate of Côte d'Ivoire");
        assertThat(entities.get(1).images().get(0).url())
                .isEqualTo("https://www.senat.ci/upload/image_site/1790080730357385.jpg");
        assertThat(entities.get(5).primaryName().fullName())
                .isEqualTo("AMBLARD MARIE ELISABETH EPSE ZUNON-KIPRE");
        assertThat(entities.get(7).primaryName().fullName()).isEqualTo("ATSE N'DE ZEPP");
    }

    @Test
    void shouldSkipTheOtherTabsWhenTheyRepeatSenators() throws Exception {
        assertThat(CiSenateProvider.parse(sample()))
                .extracting(e -> e.primaryName().fullName())
                .doesNotContain("SARRA FADIKA SAKO");
    }

    @Test
    void shouldFailWhenThePageHasNoSenators() {
        assertThatThrownBy(() -> CiSenateProvider.parse("<html><body></body></html>"))
                .isInstanceOf(ListIngestionException.class);
        assertThatThrownBy(() -> CiSenateProvider.parse("<div id=\"bloc-senateur\"></div>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
