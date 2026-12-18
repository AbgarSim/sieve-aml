package dev.sieve.ingest.scotparl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class ScottishParliamentProviderTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static JsonNode read(String name) throws IOException {
        try (InputStream in =
                ScottishParliamentProviderTest.class.getResourceAsStream("/gb_scotparl/" + name)) {
            return MAPPER.readTree(in);
        }
    }

    private static List<SanctionedEntity> sample() throws Exception {
        return ScottishParliamentProvider.parse(
                read("members.json"),
                read("memberparties.json"),
                read("parties.json"),
                read("constituencystatuses.json"),
                read("constituencies.json"));
    }

    @Test
    void readsCurrentMembersOnce() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly("scot-msp-1735", "scot-msp-4987");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsAConstituencyMember() throws Exception {
        SanctionedEntity m = sample().get(0);

        assertThat(m.primaryName().fullName()).isEqualTo("Angela Constance");
        assertThat(m.primaryName().givenName()).isEqualTo("Angela");
        assertThat(m.primaryName().familyName()).isEqualTo("Constance");
        assertThat(m.nationalities()).containsExactly("GB");
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the Scottish Parliament; party: Scottish National Party;"
                                + " constituency: Almond Valley");
    }

    @Test
    void skipsAProtectedBirthDate() throws Exception {
        assertThat(sample().get(0).datesOfBirth()).isEmpty();
    }

    @Test
    void keepsAnOpenBirthDateAndLeavesRegionalMembersWithoutConstituency() throws Exception {
        SanctionedEntity m = sample().get(1);

        assertThat(m.primaryName().fullName()).isEqualTo("Miles Briggs");
        assertThat(m.datesOfBirth()).containsExactly(LocalDate.of(1983, 3, 30));
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the Scottish Parliament; party: Scottish Conservative and"
                                + " Unionist Party");
    }

    @Test
    void failsWhenNoMemberIsCurrent() throws Exception {
        JsonNode empty = MAPPER.readTree("[]");
        assertThatThrownBy(
                        () -> ScottishParliamentProvider.parse(empty, empty, empty, empty, empty))
                .isInstanceOf(ListIngestionException.class);
    }
}
