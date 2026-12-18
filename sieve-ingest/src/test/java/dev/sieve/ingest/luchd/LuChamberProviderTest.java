package dev.sieve.ingest.luchd;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class LuChamberProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                LuChamberProviderTest.class.getResourceAsStream("/lu_chamber_deputies.html")) {
            return LuChamberProvider.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void readsEveryDeputyOnce() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly("lu-mp-843", "lu-mp-874");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsADeputy() throws IOException {
        SanctionedEntity d = sample().get(0);

        assertThat(d.primaryName().fullName()).isEqualTo("Franz Fayot");
        assertThat(d.nationalities()).containsExactly("LU");
        assertThat(d.remarks())
                .isEqualTo(
                        "Member of the Chamber of Deputies of Luxembourg for the Centre"
                                + " constituency; group: Groupe politique socialiste");
    }

    @Test
    void marksAGroupPresident() throws IOException {
        assertThat(sample().get(1).remarks())
                .isEqualTo(
                        "Member of the Chamber of Deputies of Luxembourg for the Sud constituency;"
                                + " group: Groupe politique chrétien-social; group president");
    }

    @Test
    void failsOnAPageWithoutDeputies() {
        assertThatThrownBy(() -> LuChamberProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
