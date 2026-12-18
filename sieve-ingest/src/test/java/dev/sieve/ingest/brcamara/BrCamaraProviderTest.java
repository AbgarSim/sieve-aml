package dev.sieve.ingest.brcamara;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The fixture's CPF numbers are well-known test numbers, not the deputies' own. */
class BrCamaraProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                BrCamaraProviderTest.class.getResourceAsStream("/br_camara_sample.json")) {
            JsonNode root = new ObjectMapper().readTree(in);
            List<JsonNode> items = new ArrayList<>();
            root.path("deputados").forEach(items::add);
            Map<String, JsonNode> records = new HashMap<>();
            root.path("records")
                    .fields()
                    .forEachRemaining(e -> records.put(e.getKey(), e.getValue()));
            return BrCamaraProvider.parse(items, records);
        }
    }

    @Test
    void readsEveryDeputy() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly("br-dep-204379", "br-dep-220714", "br-dep-221328");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsADeputyRecord() throws IOException {
        SanctionedEntity d = sample().get(0);

        assertThat(d.primaryName().fullName()).isEqualTo("ACÁCIO DA SILVA FAVACHO NETO");
        assertThat(d.aliases()).extracting(NameInfo::fullName).containsExactly("Acácio Favacho");
        assertThat(d.identifiers()).extracting(Identifier::value).containsExactly("11144477735");
        assertThat(d.datesOfBirth()).containsExactly(LocalDate.of(1983, 9, 28));
        assertThat(d.placesOfBirth()).containsExactly("Macapá, AP");
        assertThat(d.gender()).isEqualTo(Gender.MALE);
        assertThat(d.nationalities()).containsExactly("BR");
        assertThat(d.remarks())
                .isEqualTo("Federal Deputy of Brazil for AP; party: MDB; status: Exercício");
    }

    @Test
    void keepsADeputyWhoseRecordWasNotRead() throws IOException {
        SanctionedEntity d = sample().get(2);

        assertThat(d.primaryName().fullName()).isEqualTo("Adilson Barroso");
        assertThat(d.identifiers()).isEmpty();
        assertThat(d.datesOfBirth()).isEmpty();
        assertThat(d.remarks()).isEqualTo("Federal Deputy of Brazil for SP; party: PL");
    }

    @Test
    void failsOnAnEmptyList() {
        assertThatThrownBy(() -> BrCamaraProvider.parse(List.of(), Map.of()))
                .isInstanceOf(ListIngestionException.class);
    }
}
