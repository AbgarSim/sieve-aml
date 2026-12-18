package dev.sieve.ingest.arsenado;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.Test;

class ArSenadoProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                ArSenadoProviderTest.class.getResourceAsStream("/ar_senado_sample.json")) {
            return ArSenadoProvider.parse(new ObjectMapper().readTree(in));
        }
    }

    @Test
    void readsEverySenator() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly("ar-sen-546", "ar-sen-564", "ar-sen-597");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsASenator() throws IOException {
        SanctionedEntity s = sample().get(0);

        assertThat(s.primaryName().fullName()).isEqualTo("MAXIMILIANO ABAD");
        assertThat(s.primaryName().givenName()).isEqualTo("MAXIMILIANO");
        assertThat(s.primaryName().familyName()).isEqualTo("ABAD");
        assertThat(s.nationalities()).containsExactly("AR");
        assertThat(s.remarks())
                .isEqualTo(
                        "Senator of Argentina for BUENOS AIRES; bloc: UCR - UNIÓN CÍVICA RADICAL;"
                                + " elected for: JUNTOS POR EL CAMBIO; term 2023-12-10 to"
                                + " 2029-12-09");
    }

    @Test
    void readsTheDateASenatorTookOffice() throws IOException {
        assertThat(sample().get(2).remarks()).endsWith("; term 2026-10-29 to 2029-12-09");
    }

    @Test
    void failsOnAnEmptyExport() {
        assertThatThrownBy(
                        () ->
                                ArSenadoProvider.parse(
                                        new ObjectMapper().readTree("{\"table\":{\"rows\":[]}}")))
                .isInstanceOf(ListIngestionException.class);
    }
}
