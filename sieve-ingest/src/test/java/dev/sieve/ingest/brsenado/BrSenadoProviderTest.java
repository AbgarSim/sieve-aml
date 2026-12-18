package dev.sieve.ingest.brsenado;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BrSenadoProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                BrSenadoProviderTest.class.getResourceAsStream("/br_senado_sample.json")) {
            JsonNode root = new ObjectMapper().readTree(in);
            Map<String, JsonNode> records = new HashMap<>();
            root.path("records")
                    .fields()
                    .forEachRemaining(e -> records.put(e.getKey(), e.getValue()));
            return BrSenadoProvider.parse(BrSenadoProvider.senators(root.path("list")), records);
        }
    }

    @Test
    void readsEverySenator() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly("br-sen-5672", "br-sen-5012", "br-sen-6358");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsASenatorRecord() throws IOException {
        SanctionedEntity s = sample().get(1);

        assertThat(s.primaryName().fullName()).isEqualTo("Randolph Frederich Rodrigues Alves");
        assertThat(s.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Randolfe Rodrigues");
        assertThat(s.datesOfBirth()).containsExactly(LocalDate.of(1972, 11, 6));
        assertThat(s.placesOfBirth()).containsExactly("Garanhuns, PE");
        assertThat(s.gender()).isEqualTo(Gender.MALE);
        assertThat(s.nationalities()).containsExactly("BR");
        assertThat(s.remarks()).isEqualTo("Senator of Brazil for AP; party: PT");
    }

    @Test
    void marksASubstituteAndKeepsASenatorWithoutRecord() throws IOException {
        SanctionedEntity s = sample().get(2);

        assertThat(s.primaryName().fullName()).isEqualTo("Ana Paula Dias Lobato Nova Alves");
        assertThat(s.datesOfBirth()).isEmpty();
        assertThat(s.gender()).isEqualTo(Gender.FEMALE);
        assertThat(s.remarks())
                .isEqualTo("Senator of Brazil for MA (1º Suplente in office); party: PSB");
    }

    @Test
    void failsOnAnEmptyList() {
        assertThatThrownBy(() -> BrSenadoProvider.parse(List.of(), Map.of()))
                .isInstanceOf(ListIngestionException.class);
    }
}
