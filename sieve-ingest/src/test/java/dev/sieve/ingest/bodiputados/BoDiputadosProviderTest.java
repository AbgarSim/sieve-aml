package dev.sieve.ingest.bodiputados;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class BoDiputadosProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                BoDiputadosProviderTest.class.getResourceAsStream("/bo_diputados_sample.html")) {
            return BoDiputadosProvider.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void readsEveryRowOnce() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "bo-dip-adelia-cruz-paz",
                        "bo-dip-juana-chauca-chauca",
                        "bo-dip-roberto-julio-castro-salazar",
                        "bo-dip-glenda-marlene-aguilera-padilla");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsADeputy() throws Exception {
        SanctionedEntity d = sample().get(1);

        assertThat(d.primaryName().fullName()).isEqualTo("Juana Chauca Chauca");
        assertThat(d.primaryName().givenName()).isNull();
        assertThat(d.primaryName().script()).isEqualTo(ScriptType.LATIN);
        assertThat(d.nationalities()).containsExactly("BO");
        assertThat(d.datesOfBirth()).isEmpty();
        assertThat(d.remarks())
                .isEqualTo(
                        "Deputy or alternate deputy, Chamber of Deputies of Bolivia;"
                                + " party: PDC (Partido Demócrata Cristiano);"
                                + " constituency: La Paz, Uninominal, C-10");
    }

    @Test
    void readsTheBoardOffice() throws Exception {
        assertThat(sample().get(2).remarks())
                .isEqualTo(
                        "Deputy or alternate deputy, Chamber of Deputies of Bolivia;"
                                + " board: Presidencia;"
                                + " party: PDC (Partido Demócrata Cristiano);"
                                + " constituency: Chuquisaca, Plurinominal");
    }

    @Test
    void prefersTheMixedCaseNameOverCapitals() throws Exception {
        assertThat(sample().get(3).primaryName().fullName())
                .isEqualTo("Glenda Marlene Aguilera Padilla");
        assertThat(sample().get(2).primaryName().fullName())
                .isEqualTo("ROBERTO JULIO CASTRO SALAZAR");
    }

    @Test
    void failsOnAPageWithoutTheTable() {
        assertThatThrownBy(() -> BoDiputadosProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
