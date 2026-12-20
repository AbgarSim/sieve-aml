package dev.sieve.ingest.niasamblea;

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

class NiAsambleaNacionalProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                NiAsambleaNacionalProviderTest.class.getResourceAsStream(
                        "/ni_legislature_sample.html")) {
            return NiAsambleaNacionalProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryDeputyOnceWhenParsingTheSample() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "ni-an-1C786353A878F8F0062587C6000A5D0F",
                        "ni-an-2A78E9716B8353F0062587C6000984A4",
                        "ni-an-024EAB05B5ACABF5062587C600066783",
                        "ni-an-7969780AA24B9762062587C6000ADFF3",
                        "ni-an-F26A436FDAC4115706258A46004DE6B4",
                        "ni-an-0DFCA6A612DFC6E9062587C6000642FA");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.nationalities()).containsExactly("NI");
                            assertThat(e.images()).isEmpty();
                        });
    }

    @Test
    void shouldTrimTheNameWhenTheLinkTextEndsInASpace() throws Exception {
        SanctionedEntity d = sample().get(2);

        assertThat(d.primaryName().fullName()).isEqualTo("Amada Pineda Montenegro");
        assertThat(d.remarks()).isEqualTo("Deputy in office, National Assembly of Nicaragua");
        assertThat(sample().get(3).primaryName().fullName())
                .isEqualTo("Ana María Velásquez Suárez");
    }

    @Test
    void shouldFailWhenPageLinksToNoDeputies() {
        assertThatThrownBy(() -> NiAsambleaNacionalProvider.parse("<html><table></table></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
