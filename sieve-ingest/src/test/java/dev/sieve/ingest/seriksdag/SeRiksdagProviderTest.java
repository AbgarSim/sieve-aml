package dev.sieve.ingest.seriksdag;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.Test;

class SeRiksdagProviderTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                SeRiksdagProviderTest.class.getResourceAsStream("/se_riksdag_sample.json")) {
            return SeRiksdagProvider.parse(MAPPER.readTree(in));
        }
    }

    @Test
    void readsEveryServingMember() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "se-mp-0723133822026", "se-mp-0836001490919", "se-mp-0386985788291");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsAMember() throws IOException {
        SanctionedEntity m = sample().get(0);

        assertThat(m.primaryName().fullName()).isEqualTo("Carl Nordblom");
        assertThat(m.datesOfBirth()).isEmpty();
        assertThat(m.gender()).isEqualTo(Gender.MALE);
        assertThat(m.nationalities()).containsExactly("SE");
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the Riksdag of Sweden (Tjänstgörande riksdagsledamot) for"
                                + " Stockholms kommun; party: M; born 1994");
        assertThat(sample().get(1).gender()).isEqualTo(Gender.FEMALE);
    }

    @Test
    void leavesOutPeopleNotServing() throws IOException {
        String json =
                "{\"personlista\":{\"person\":{\"intressent_id\":\"1\",\"tilltalsnamn\":\"A\","
                        + "\"efternamn\":\"B\",\"status\":\"Tidigare riksdagsledamot\"}}}";

        assertThatThrownBy(() -> SeRiksdagProvider.parse(MAPPER.readTree(json)))
                .isInstanceOf(ListIngestionException.class);
    }
}
