package dev.sieve.ingest.itsenato;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Tests {@link ItSenatoProvider} on rows taken from a live answer of the Senate's endpoint. */
class ItSenatoProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                ItSenatoProviderTest.class.getResourceAsStream("/it_senato_sample.json")) {
            return ItSenatoProvider.parse(new ObjectMapper().readTree(in));
        }
    }

    @Test
    void readsEverySenatorOnce() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly("it-sen-1275", "it-sen-28543", "it-sen-32435");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsASenator() throws Exception {
        SanctionedEntity s = sample().get(0);

        assertThat(s.primaryName().fullName()).isEqualTo("Ignazio La Russa");
        assertThat(s.primaryName().givenName()).isEqualTo("Ignazio");
        assertThat(s.primaryName().familyName()).isEqualTo("La Russa");
        assertThat(s.datesOfBirth()).containsExactly(LocalDate.of(1947, 7, 18));
        assertThat(s.placesOfBirth()).containsExactly("Paterno' (Catania)");
        assertThat(s.nationalities()).containsExactly("IT");
        assertThat(s.remarks()).isEqualTo("Senator (Italy); since 2022-10-13");
    }

    @Test
    void readsLifeSenators() throws Exception {
        SanctionedEntity s = sample().get(2);

        assertThat(s.primaryName().fullName()).isEqualTo("Liliana Segre");
        assertThat(s.remarks()).isEqualTo("Senator for life (Italy); since 2022-10-13");
        assertThat(s.datesOfBirth()).containsExactly(LocalDate.of(1930, 9, 10));
        assertThat(s.placesOfBirth()).containsExactly("Milano");
    }

    @Test
    void readsCompactDates() throws Exception {
        String json =
                "{\"results\":{\"bindings\":[{\"senatore\":{\"value\":\"http://dati.senato.it/senatore/1\"},"
                        + "\"nome\":{\"value\":\"A\"},\"cognome\":{\"value\":\"B\"},"
                        + "\"dataNascita\":{\"value\":\"19300910\"}}]}}";
        SanctionedEntity s = ItSenatoProvider.parse(new ObjectMapper().readTree(json)).get(0);

        assertThat(s.datesOfBirth()).containsExactly(LocalDate.of(1930, 9, 10));
        assertThat(s.placesOfBirth()).isEmpty();
    }

    @Test
    void failsOnAnEmptyAnswer() {
        assertThatThrownBy(
                        () ->
                                ItSenatoProvider.parse(
                                        new ObjectMapper()
                                                .readTree("{\"results\":{\"bindings\":[]}}")))
                .isInstanceOf(ListIngestionException.class);
    }

    @Test
    void queryTargetsTheCurrentLegislature() {
        assertThat(ItSenatoProvider.QUERY)
                .contains("osr:Senatore")
                .contains("\"19\"")
                .contains("?mandato osr:tipoMandato ?tipoMandato .");
    }
}
