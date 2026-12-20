package dev.sieve.ingest.escongreso;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class EsCongresoProviderTest {

    private static String resource(String name) throws IOException {
        try (InputStream in = EsCongresoProviderTest.class.getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static List<SanctionedEntity> sample() throws IOException {
        return EsCongresoProvider.parse(
                new ObjectMapper().readTree(resource("/es_congreso_sample.json")));
    }

    @Test
    void shouldReadEveryDeputyWhenTheFileIsParsed() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities).hasSize(11);
        assertThat(entities).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.id()).matches("es-cd-[0-9a-f]{12}");
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("ES");
                        });
    }

    @Test
    void shouldSplitFamilyAndGivenNamesWhenTheNameHasAComma() throws IOException {
        SanctionedEntity d = sample().get(0);

        assertThat(d.primaryName().fullName()).isEqualTo("Santiago Abascal Conde");
        assertThat(d.primaryName().givenName()).isEqualTo("Santiago");
        assertThat(d.primaryName().familyName()).isEqualTo("Abascal Conde");
        assertThat(d.remarks())
                .isEqualTo(
                        "Member of the Congress of Deputies of Spain for Madrid; group: Grupo"
                                + " Parlamentario VOX; electoral list: VOX; since 2023-08-16");
    }

    @Test
    void shouldKeepParticlesAndGroupWhenTheDeputyChangedGroup() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(3).primaryName().familyName()).isEqualTo("De las Cuevas Cortés");
        assertThat(entities.get(9).primaryName().fullName()).isEqualTo("Míriam Nogueras i Camero");
        assertThat(entities.get(2).remarks())
                .contains("group: Grupo Parlamentario Mixto; electoral list: SUMAR");
    }

    @Test
    void shouldGiveTheSameIdWhenTheFileIsReadAgain() throws IOException {
        assertThat(sample())
                .extracting(SanctionedEntity::id)
                .containsExactlyElementsOf(sample().stream().map(SanctionedEntity::id).toList());
    }

    @Test
    void shouldFindTheActiveDeputiesFileWhenThePageLinksIt() throws IOException {
        assertThat(
                        EsCongresoProvider.dataLink(
                                resource("/es_congreso_opendata.html"),
                                URI.create("https://www.congreso.es/es/opendata/diputados")))
                .contains(
                        URI.create(
                                "https://www.congreso.es/webpublica/opendata/diputados/"
                                        + "DiputadosActivos__20261219050006.json"));
        assertThat(EsCongresoProvider.dataLink("<html></html>", URI.create("https://x.test/")))
                .isEmpty();
    }

    @Test
    void shouldFailWhenTheFileHasNoDeputies() {
        assertThatThrownBy(() -> EsCongresoProvider.parse(new ObjectMapper().readTree("[]")))
                .isInstanceOf(ListIngestionException.class);
    }
}
