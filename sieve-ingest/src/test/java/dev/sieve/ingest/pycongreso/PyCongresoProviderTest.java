package dev.sieve.ingest.pycongreso;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.Test;

class PyCongresoProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                PyCongresoProviderTest.class.getResourceAsStream("/py_congreso_sample.json")) {
            return PyCongresoProvider.parse(new ObjectMapper().readTree(in));
        }
    }

    @Test
    void shouldReadEveryMandateWhenParsingTheSample() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "py-cong-101405",
                        "py-cong-101414",
                        "py-cong-101378",
                        "py-cong-101475",
                        "py-cong-100985",
                        "py-cong-101311",
                        "py-cong-101342");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.nationalities()).containsExactly("PY");
                        });
    }

    @Test
    void shouldMapADeputyWithBlocOfficeWhenTheMemberLeadsTheBloc() throws Exception {
        SanctionedEntity d = sample().get(0);

        assertThat(d.primaryName().fullName()).isEqualTo("MARÍA ROCÍO ABED DE ZACARÍAS");
        assertThat(d.primaryName().givenName()).isEqualTo("MARÍA ROCÍO");
        assertThat(d.primaryName().familyName()).isEqualTo("ABED DE ZACARÍAS");
        assertThat(d.remarks())
                .isEqualTo(
                        "Deputy, Chamber of Deputies of Paraguay; period: 2023-2028;"
                                + " department: ALTO PARANÁ; party: Asociación Nacional"
                                + " Republicana; bloc: ASOCIACION NACIONAL REPUBLICANA PARTIDO"
                                + " COLORADO \"A\" (LIDER)");
    }

    @Test
    void shouldDescribeTheSeatTypeWhenTheMemberIsAnAlternateOrSenatorForLife() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(3).remarks())
                .startsWith("Alternate senator, Senate of Paraguay; period: 2023-2028;");
        assertThat(entities.get(4).remarks())
                .isEqualTo(
                        "Senator for life, Senate of Paraguay; period: 2018-2023;"
                                + " department: NACIONAL; party: Asociación Nacional Republicana");
        assertThat(entities.get(5).remarks())
                .isEqualTo(
                        "Senator, Senate of Paraguay; period: 1989-1993; department: NACIONAL;"
                                + " party: Asociación Nacional Republicana;"
                                + " bloc: ASOCIACIÓN NACIONAL REPUBLICANA");
    }

    @Test
    void shouldSkipDuplicatesAndNamelessRecordsWhenTheAnswerRepeatsThem() throws Exception {
        String json =
                "[{\"idParlamentario\":1,\"nombres\":\"Ana\",\"apellidos\":\"Ruiz\"},"
                        + "{\"idParlamentario\":1,\"nombres\":\"Ana\",\"apellidos\":\"Ruiz\"},"
                        + "{\"idParlamentario\":2,\"nombres\":\"\",\"apellidos\":\"Paz\"}]";

        assertThat(PyCongresoProvider.parse(new ObjectMapper().readTree(json)))
                .extracting(SanctionedEntity::id)
                .containsExactly("py-cong-1");
    }

    @Test
    void shouldFailWhenTheAnswerIsEmpty() {
        assertThatThrownBy(() -> PyCongresoProvider.parse(new ObjectMapper().readTree("[]")))
                .isInstanceOf(ListIngestionException.class);
    }
}
