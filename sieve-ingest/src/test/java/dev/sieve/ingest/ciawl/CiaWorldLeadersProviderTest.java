package dev.sieve.ingest.ciawl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class CiaWorldLeadersProviderTest {

    // The real France page-data document (read 2026-12-18).
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                CiaWorldLeadersProviderTest.class.getResourceAsStream(
                        "/cia_world_leaders_france.json")) {
            String json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return CiaWorldLeadersProvider.parse(List.of(json));
        }
    }

    @Test
    void shouldReadEveryOfficial() throws Exception {
        assertThat(sample()).hasSize(24).allSatisfy(e -> assertThat(e.id()).startsWith("cia-wl-"));
    }

    @Test
    void shouldMapOfficial() throws Exception {
        SanctionedEntity e = sample().get(0);
        assertThat(e.listSource()).isEqualTo(ListSource.CIA_WORLD_LEADERS);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().fullName()).isEqualTo("Emmanuel MACRON");
        assertThat(e.primaryName().givenName()).isEqualTo("Emmanuel");
        assertThat(e.primaryName().familyName()).isEqualTo("MACRON");
        assertThat(e.nationalities()).containsExactly("France");
        assertThat(e.remarks()).isEqualTo("Pres., France");
        assertThat(e.topics()).containsExactly(RiskTopic.PEP);
    }

    @Test
    void shouldSplitParticleNames() throws Exception {
        SanctionedEntity e =
                sample().stream()
                        .filter(x -> x.primaryName().fullName().startsWith("Francois VILLEROY"))
                        .findFirst()
                        .orElseThrow();
        assertThat(e.primaryName().givenName()).isEqualTo("Francois");
        assertThat(e.primaryName().familyName()).isEqualTo("VILLEROY de Galhau");
    }

    @Test
    void shouldFailWithoutOfficials() {
        assertThatThrownBy(() -> CiaWorldLeadersProvider.parse(List.of("{}")))
                .isInstanceOf(ListIngestionException.class);
    }
}
