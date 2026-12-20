package dev.sieve.ingest.pecongreso;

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

class PeCongresoProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                PeCongresoProviderTest.class.getResourceAsStream("/pe_congreso_sample.html")) {
            return PeCongresoProvider.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryMemberOnceWhenParsingTheSample() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "pe-cong-1112",
                        "pe-cong-1160",
                        "pe-cong-1096",
                        "pe-cong-1037",
                        "pe-cong-1142",
                        "pe-cong-1073");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.nationalities()).containsExactly("PE");
                        });
    }

    @Test
    void shouldMapNamePeriodAndGroupWhenRowHasThem() throws Exception {
        SanctionedEntity m = sample().get(0);

        assertThat(m.primaryName().fullName()).isEqualTo("Acuña Peralta María Grimaneza");
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the Congress of the Republic of Peru;"
                                + " period: Parlamentario 2021 - 2026;"
                                + " parliamentary group: ALIANZA PARA EL PROGRESO");
        assertThat(sample().get(5).primaryName().fullName())
                .isEqualTo("Echaíz Ramos vda de Núñez Gladys Margot");
    }

    @Test
    void shouldResolveThePhotoWhenRowHasOne() throws Exception {
        assertThat(sample().get(0).images())
                .singleElement()
                .satisfies(
                        i ->
                                assertThat(i.url())
                                        .isEqualTo(
                                                "https://www3.congreso.gob.pe/Storage/tbl_congresistas/fld_47_Fotografia_file/1112-v2Kz5Cm4Di9Bc1L.jpg"));
    }

    @Test
    void shouldFailWhenPageHasNoMembersTable() {
        assertThatThrownBy(() -> PeCongresoProvider.parse("<html><table></table></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
