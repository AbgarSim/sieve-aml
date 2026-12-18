package dev.sieve.ingest.clcamara;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class ClCamaraProviderTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 18);

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                ClCamaraProviderTest.class.getResourceAsStream("/cl_camara_sample.xml")) {
            return ClCamaraProvider.parse(in.readAllBytes(), TODAY);
        }
    }

    @Test
    void readsEveryDeputy() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly("cl-dip-1141", "cl-dip-1208", "cl-dip-1216");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsADeputy() throws IOException {
        SanctionedEntity d = sample().get(0);

        assertThat(d.primaryName().fullName()).isEqualTo("LUIS MALLA VALENZUELA");
        assertThat(d.primaryName().familyName()).isEqualTo("MALLA VALENZUELA");
        assertThat(d.datesOfBirth()).containsExactly(LocalDate.of(1992, 5, 16));
        assertThat(d.gender()).isEqualTo(Gender.MALE);
        assertThat(d.nationalities()).containsExactly("CL");
        assertThat(d.remarks())
                .isEqualTo(
                        "Member of the Chamber of Deputies of Chile for district 1; party: Partido"
                                + " Liberal de Chile");
        assertThat(sample().get(2).gender()).isEqualTo(Gender.FEMALE);
    }

    @Test
    void keepsTheSecondGivenNameAsAnAlias() throws IOException {
        assertThat(sample().get(1).aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("JORGE ELÍAS GREGORIO DÍAZ IBARRA");
    }

    @Test
    void failsOnAnEmptyAnswer() {
        byte[] empty =
                "<DiputadosPeriodoColeccion xmlns=\"http://opendata.camara.cl/camaradiputados/v1\"/>"
                        .getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> ClCamaraProvider.parse(empty, TODAY))
                .isInstanceOf(ListIngestionException.class);
    }
}
