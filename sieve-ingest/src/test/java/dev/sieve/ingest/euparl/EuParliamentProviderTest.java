package dev.sieve.ingest.euparl;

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
import org.junit.jupiter.api.Test;

class EuParliamentProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                EuParliamentProviderTest.class.getResourceAsStream("/ep_meps_sample.json")) {
            List<JsonNode> items = new ArrayList<>();
            new ObjectMapper().readTree(in).path("data").forEach(items::add);
            return EuParliamentProvider.parse(items);
        }
    }

    @Test
    void readsEveryMember() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities).hasSize(5);
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsNameCountryAndGroup() throws IOException {
        SanctionedEntity diRupo = sample().get(0);

        assertThat(diRupo.id()).isEqualTo("eu-mep-1294");
        assertThat(diRupo.primaryName().fullName()).isEqualTo("Elio Di Rupo");
        assertThat(diRupo.aliases()).isEmpty();
        assertThat(diRupo.nationalities()).containsExactly("BE");
        assertThat(diRupo.remarks())
                .isEqualTo("Member of the European Parliament for BE; political group: S&D");
    }

    @Test
    void failsOnAnEmptyAnswer() {
        assertThatThrownBy(() -> EuParliamentProvider.parse(List.of()))
                .isInstanceOf(ListIngestionException.class);
    }
}
