package dev.sieve.ingest.nostorting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class NoStortingProviderTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                NoStortingProviderTest.class.getResourceAsStream("/no_storting_sample.json")) {
            return NoStortingProvider.parse(MAPPER.readTree(in));
        }
    }

    @Test
    void readsEveryRepresentative() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly("no-mp-MARNIL", "no-mp-TIM", "no-mp-AMAGUN", "no-mp-TOBLIN");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsARepresentative() throws IOException {
        SanctionedEntity m = sample().get(0);

        assertThat(m.primaryName().fullName()).isEqualTo("Marius Arion Nilsen");
        assertThat(m.primaryName().familyName()).isEqualTo("Nilsen");
        assertThat(m.datesOfBirth()).containsExactly(LocalDate.of(1984, 8, 14));
        assertThat(m.gender()).isEqualTo(Gender.MALE);
        assertThat(m.nationalities()).containsExactly("NO");
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the Storting of Norway for Aust-Agder; party:"
                                + " Fremskrittspartiet");
        assertThat(sample().get(2).gender()).isEqualTo(Gender.FEMALE);
    }

    @Test
    void marksSittingSubstitutes() throws IOException {
        assertThat(sample().get(3).remarks())
                .startsWith("Member of the Storting of Norway (sitting substitute) for Akershus");
    }

    @Test
    void readsDotNetDates() {
        assertThat(NoStortingProvider.msDate("/Date(461282400000+0200)/"))
                .isEqualTo(LocalDate.of(1984, 8, 14));
        assertThat(NoStortingProvider.msDate("/Date(0)/")).isEqualTo(LocalDate.of(1970, 1, 1));
        assertThat(NoStortingProvider.msDate(null)).isNull();
    }

    @Test
    void failsOnAnEmptyExport() {
        assertThatThrownBy(
                        () ->
                                NoStortingProvider.parse(
                                        MAPPER.readTree("{\"dagensrepresentanter_liste\":[]}")))
                .isInstanceOf(ListIngestionException.class);
    }
}
