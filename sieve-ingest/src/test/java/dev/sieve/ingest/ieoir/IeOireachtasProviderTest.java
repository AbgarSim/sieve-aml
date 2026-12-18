package dev.sieve.ingest.ieoir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class IeOireachtasProviderTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                IeOireachtasProviderTest.class.getResourceAsStream(
                        "/ie_oireachtas_dail_sample.json")) {
            List<JsonNode> items = new ArrayList<>();
            MAPPER.readTree(in).path("results").forEach(items::add);
            return IeOireachtasProvider.parse(items);
        }
    }

    @Test
    void readsEveryMember() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "ie-mp-CiaranAhern", "ie-mp-CatherineArdagh", "ie-mp-CatherineConnolly");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsAMember() throws IOException {
        SanctionedEntity m = sample().get(0);

        assertThat(m.primaryName().fullName()).isEqualTo("Ciarán Ahern");
        assertThat(m.primaryName().familyName()).isEqualTo("Ahern");
        assertThat(m.nationalities()).containsExactly("IE");
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the Oireachtas of Ireland (34th Dáil) for Dublin South-West;"
                                + " party: Labour Party; since 2024-11-29");
    }

    @Test
    void namesCurrentOffices() throws IOException {
        assertThat(sample().get(1).remarks())
                .contains("; Minister of State at the Department of Justice, Home Affairs and");
    }

    @Test
    void notesTheEndOfAMembership() throws IOException {
        assertThat(sample().get(2).remarks()).endsWith("; since 2024-11-29; until 2025-10-25");
    }

    @Test
    void findsTheSittingHouses() throws IOException {
        JsonNode houses =
                MAPPER.readTree(
                        "{\"results\":["
                                + "{\"house\":{\"houseCode\":\"seanad\",\"houseNo\":\"27\","
                                + "\"dateRange\":{\"start\":\"2025-01-29\",\"end\":null}}},"
                                + "{\"house\":{\"houseCode\":\"dail & seanad\",\"houseNo\":\"27\","
                                + "\"dateRange\":{\"end\":null}}},"
                                + "{\"house\":{\"houseCode\":\"dail\",\"houseNo\":\"34\","
                                + "\"dateRange\":{\"end\":null}}},"
                                + "{\"house\":{\"houseCode\":\"dail\",\"houseNo\":\"33\","
                                + "\"dateRange\":{\"end\":\"2024-11-08\"}}}]}");

        assertThat(IeOireachtasProvider.currentHouses(houses))
                .isEqualTo(Map.of("seanad", "27", "dail", "34"));
    }

    @Test
    void failsOnAnEmptyAnswer() {
        assertThatThrownBy(() -> IeOireachtasProvider.parse(List.of()))
                .isInstanceOf(ListIngestionException.class);
    }
}
