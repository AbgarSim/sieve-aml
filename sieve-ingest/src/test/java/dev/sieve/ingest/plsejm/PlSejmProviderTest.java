package dev.sieve.ingest.plsejm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class PlSejmProviderTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                PlSejmProviderTest.class.getResourceAsStream("/pl_sejm_mps_sample.json")) {
            return PlSejmProvider.parse(MAPPER.readTree(in), 10);
        }
    }

    @Test
    void leavesOutMembersWhoDied() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly("pl-mp-10-1", "pl-mp-10-2", "pl-mp-10-3");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsAMember() throws IOException {
        SanctionedEntity m = sample().get(0);

        assertThat(m.primaryName().fullName()).isEqualTo("Andrzej Adamczyk");
        assertThat(m.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Andrzej Mieczysław Adamczyk");
        assertThat(m.datesOfBirth()).containsExactly(LocalDate.of(1959, 1, 4));
        assertThat(m.placesOfBirth()).containsExactly("Krzeszowice");
        assertThat(m.nationalities()).containsExactly("PL");
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the Sejm of the Republic of Poland (term 10) for Kraków"
                                + " (district 13); club: PiS; since 2023-11-13");
    }

    @Test
    void notesTheEndOfAMandate() throws IOException {
        assertThat(sample().get(2).remarks()).endsWith("; until 2025-08-07");
    }

    @Test
    void picksTheCurrentTerm() throws IOException {
        JsonNode terms =
                MAPPER.readTree(
                        "[{\"num\":9,\"current\":false},{\"num\":10,\"current\":true},"
                                + "{\"num\":8}]");
        assertThat(PlSejmProvider.currentTerm(terms)).isEqualTo(10);
        assertThat(PlSejmProvider.currentTerm(MAPPER.readTree("[{\"num\":7},{\"num\":11}]")))
                .isEqualTo(11);
    }

    @Test
    void failsOnAnEmptyList() {
        assertThatThrownBy(() -> PlSejmProvider.parse(MAPPER.readTree("[]"), 10))
                .isInstanceOf(ListIngestionException.class);
    }
}
