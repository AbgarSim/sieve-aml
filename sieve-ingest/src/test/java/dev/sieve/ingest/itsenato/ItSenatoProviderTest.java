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

/**
 * Tests {@link ItSenatoProvider} on a hand-written SPARQL JSON answer in the endpoint's format; the
 * senator numbers in the fixture are placeholders, not the people's real Senate ids.
 */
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
                .containsExactly("it-sen-3923", "it-sen-25208", "it-sen-1445");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsASenator() throws Exception {
        SanctionedEntity s = sample().get(0);

        assertThat(s.primaryName().fullName()).isEqualTo("Ignazio La Russa");
        assertThat(s.primaryName().givenName()).isEqualTo("Ignazio");
        assertThat(s.primaryName().familyName()).isEqualTo("La Russa");
        assertThat(s.datesOfBirth()).containsExactly(LocalDate.of(1947, 7, 18));
        assertThat(s.placesOfBirth()).containsExactly("Paternò (Catania)");
        assertThat(s.nationalities()).containsExactly("IT");
        assertThat(s.remarks())
                .isEqualTo("Senator (Italy); group: Fratelli d'Italia; since 2022-10-13");
    }

    @Test
    void readsLifeSenatorsAndCompactDates() throws Exception {
        SanctionedEntity s = sample().get(1);

        assertThat(s.remarks()).isEqualTo("Senator for life (Italy); since 2018-01-19");
        assertThat(s.datesOfBirth()).containsExactly(LocalDate.of(1930, 9, 10));
        assertThat(s.placesOfBirth()).containsExactly("Milano");
    }

    @Test
    void toleratesMissingBirthData() throws Exception {
        SanctionedEntity s = sample().get(2);

        assertThat(s.datesOfBirth()).isEmpty();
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
        assertThat(ItSenatoProvider.QUERY).contains("osr:Senatore").contains("\"19\"");
    }
}
