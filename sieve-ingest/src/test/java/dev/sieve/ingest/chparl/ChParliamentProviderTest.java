package dev.sieve.ingest.chparl;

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

class ChParliamentProviderTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                ChParliamentProviderTest.class.getResourceAsStream(
                        "/ch_parliament_members_sample.json")) {
            return ChParliamentProvider.parse(MAPPER.readTree(in));
        }
    }

    @Test
    void readsEveryMember() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "ch-mp-491", "ch-mp-1109", "ch-mp-3999", "ch-mp-1108", "ch-mp-4231");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsAMember() throws IOException {
        SanctionedEntity m = sample().get(0);

        assertThat(m.primaryName().fullName()).isEqualTo("Pierre-Yves Maillard");
        assertThat(m.datesOfBirth()).containsExactly(LocalDate.of(1968, 3, 16));
        assertThat(m.placesOfBirth()).containsExactly("Lausanne");
        assertThat(m.gender()).isEqualTo(Gender.MALE);
        assertThat(m.nationalities()).containsExactly("CH");
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the Swiss Council of States (Vaud); party: Parti socialiste"
                                + " suisse; group: Groupe socialiste; since 2023-12-04");
        assertThat(sample().get(2).gender()).isEqualTo(Gender.FEMALE);
    }

    @Test
    void namesTheOffice() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(1).remarks()).startsWith("Member of the Swiss National Council");
        assertThat(entities.get(3).remarks()).startsWith("Member of the Swiss Federal Council");
        assertThat(entities.get(4).remarks()).startsWith("Federal Chancellor of Switzerland");
    }

    @Test
    void failsOnAnEmptyAnswer() {
        assertThatThrownBy(
                        () ->
                                ChParliamentProvider.parse(
                                        MAPPER.readTree("{\"d\":{\"results\":[]}}")))
                .isInstanceOf(ListIngestionException.class);
    }
}
