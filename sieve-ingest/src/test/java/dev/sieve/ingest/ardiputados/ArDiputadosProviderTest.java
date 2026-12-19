package dev.sieve.ingest.ardiputados;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class ArDiputadosProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                ArDiputadosProviderTest.class.getResourceAsStream("/ar_diputados_sample.html")) {
            return ArDiputadosProvider.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryDeputyWhenTheTableIsComplete() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "ar-dip-haguirre",
                        "ar-dip-gcaguero",
                        "ar-dip-enali",
                        "ar-dip-jgiordano",
                        "ar-dip-abasualdo",
                        "ar-dip-ndelcano",
                        "ar-dip-czulli");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.nationalities()).containsExactly("AR"));
    }

    @Test
    void shouldMapADeputyWhenTheRowHasEveryField() throws Exception {
        SanctionedEntity e = sample().get(1);

        assertThat(e.primaryName().fullName()).isEqualTo("Guillermo César Agüero");
        assertThat(e.primaryName().givenName()).isEqualTo("Guillermo César");
        assertThat(e.primaryName().familyName()).isEqualTo("Agüero");
        assertThat(e.aliases()).isEmpty();
        assertThat(e.datesOfBirth()).containsExactly(LocalDate.of(1971, 4, 23));
        assertThat(e.remarks())
                .isEqualTo(
                        "Deputy of Argentina for CHACO; bloc: UCR - UNIÓN CÍVICA RADICAL; term"
                                + " 2025-12-10 to 2029-12-09");
    }

    @Test
    void shouldKeepTheNicknameAsAnAliasWhenTheNameHasOne() throws Exception {
        SanctionedEntity e = sample().get(2);

        assertThat(e.primaryName().fullName()).isEqualTo("Ernesto Alí");
        assertThat(e.aliases()).extracting(NameInfo::fullName).containsExactly("Pipi Alí");
        assertThat(e.remarks()).endsWith("term 2024-01-31 to 2027-12-09");
    }

    @Test
    void shouldKeepALowerCaseParticleWhenTheFamilyNameHasOne() throws Exception {
        assertThat(sample().get(5).primaryName().familyName()).isEqualTo("del Caño");
    }

    @Test
    void shouldFailWhenThePageHasNoDeputiesTable() {
        assertThatThrownBy(() -> ArDiputadosProvider.parse("<html><body></body></html>"))
                .isInstanceOf(ListIngestionException.class);
    }

    @Test
    void shouldFailWhenTheTableIsEmpty() {
        assertThatThrownBy(
                        () ->
                                ArDiputadosProvider.parse(
                                        "<table id=\"tablaDiputados\"><tbody></tbody></table>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
