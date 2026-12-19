package dev.sieve.ingest.bjassemblee;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class BjNationalAssemblyProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                BjNationalAssemblyProviderTest.class.getResourceAsStream(
                        "/bj_national_assembly_sample.html")) {
            return BjNationalAssemblyProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryDeputyWhenParsingTheSample() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "ABALLO Jean",
                        "ADAM MOHAMMED Zacharie",
                        "AHOUANVOEBLA S. Augustin",
                        "do REGO Léansou B.",
                        "SALIOU Epouse AREKPA Alidjanatou",
                        "TIBOUTE Eps SAMA Emilie");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.nationalities()).containsExactly("BJ");
                            assertThat(e.remarks()).isEqualTo("Deputy, National Assembly of Benin");
                        });
    }

    @Test
    void shouldHashTheNameWhenBuildingIds() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(0).id()).isEqualTo("bj-dep-932ca4ec1827");
        assertThat(entities.get(5).id()).isEqualTo("bj-dep-afccd893c9ed");
        assertThat(entities).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
    }

    @Test
    void shouldFailWhenPageHasNoDeputiesTable() {
        assertThatThrownBy(() -> BjNationalAssemblyProvider.parse("<html><p>Liste</p></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
