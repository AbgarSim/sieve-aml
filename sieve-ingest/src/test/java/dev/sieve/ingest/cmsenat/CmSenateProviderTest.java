package dev.sieve.ingest.cmsenat;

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

class CmSenateProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                CmSenateProviderTest.class.getResourceAsStream("/cm_senate_sample.html")) {
            return CmSenateProvider.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEverySenatorCardWhenParsingThePage() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities).hasSize(9);
        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .startsWith("cm-sen-aboubakary-abdoulaye", "cm-sen-begala-mikel-n-epse-akono");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.nationalities()).containsExactly("CM"));
    }

    @Test
    void shouldMoveTheRoyalStyleToTheRemarksWhenTheNameHasOne() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(0).primaryName().fullName()).isEqualTo("ABOUBAKARY ABDOULAYE");
        assertThat(entities.get(0).remarks())
                .isEqualTo("Senator of Cameroon; styled Sa Majesté; Président du Sénat");
        assertThat(entities.get(2).primaryName().fullName()).isEqualTo("NFOR TABETANDO NDIEB-NSO");
        assertThat(entities.get(2).images().get(0).url())
                .isEqualTo(
                        "https://senat.cm/wp-content/uploads/2023/09/Portrait-des-Senateurs88.jpg");
    }

    @Test
    void shouldKeepOfficeAndNoteWhenTheCardHasBoth() throws IOException {
        SanctionedEntity m = sample().get(3);

        assertThat(m.id()).isEqualTo("cm-sen-nkili-robert");
        assertThat(m.primaryName().fullName()).isEqualTo("Nkili Robert");
        assertThat(m.remarks())
                .isEqualTo(
                        "Senator of Cameroon; Vice-président; membre de la commission des affaires"
                                + " économiques ; de la commission des résolutions et des"
                                + " pétitions Ancien Ministre, membre titulaire du Comité central"
                                + " du RDPC");
        assertThat(m.deceased()).isNull();
        assertThat(sample().get(4).remarks()).isEqualTo("Senator of Cameroon");
    }

    @Test
    void shouldMarkTheSenatorDeceasedWhenTheCardSaysDecede() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.subList(5, 9))
                .allSatisfy(e -> assertThat(e.deceased()).isTrue())
                .allSatisfy(
                        e ->
                                assertThat(e.remarks())
                                        .endsWith(
                                                "; marked deceased (Décédé) on the Senate's"
                                                        + " page"));
        assertThat(entities.get(5).remarks())
                .isEqualTo(
                        "Senator of Cameroon; Sénateur de la région du Sud; marked deceased"
                                + " (Décédé) on the Senate's page");
        assertThat(entities.get(8).remarks()).contains("Sénateur de la région de l'Est");
    }

    @Test
    void shouldFailWhenThePageHasNoSenators() {
        assertThatThrownBy(() -> CmSenateProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
