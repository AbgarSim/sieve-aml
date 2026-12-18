package dev.sieve.ingest.bgparl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BgNationalAssemblyProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                BgNationalAssemblyProviderTest.class.getResourceAsStream(
                        "/bg_national_assembly_sample.json")) {
            JsonNode root = new ObjectMapper().readTree(in);
            return BgNationalAssemblyProvider.parse(
                    root.path("en"), BgNationalAssemblyProvider.names(root.path("bg")));
        }
    }

    @Test
    void readsEveryMember() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly("bg-mp-5121", "bg-mp-5237", "bg-mp-5298");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsAMemberWithTheCyrillicName() throws IOException {
        SanctionedEntity m = sample().get(0);

        assertThat(m.primaryName().fullName()).isEqualTo("ATANAS PETROV ATANASOV");
        assertThat(m.primaryName().givenName()).isEqualTo("ATANAS");
        assertThat(m.primaryName().familyName()).isEqualTo("ATANASOV");
        assertThat(m.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("АТАНАС ПЕТРОВ АТАНАСОВ");
        assertThat(m.aliases()).extracting(NameInfo::script).containsExactly(ScriptType.CYRILLIC);
        assertThat(m.nationalities()).containsExactly("BG");
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the National Assembly of Bulgaria (52nd National Assembly);"
                                + " group: Parliamentary Group \"Democratic Bulgaria\"; position:"
                                + " Vice-President of the National Assembly");
    }

    @Test
    void keepsAMemberWithoutACyrillicName() throws IOException {
        SanctionedEntity m = sample().get(2);

        assertThat(m.aliases()).isEmpty();
        assertThat(m.remarks()).doesNotContain("position");
    }

    @Test
    void failsOnAnEmptyList() throws IOException {
        JsonNode empty = new ObjectMapper().readTree("{\"colListMP\":[]}");

        assertThatThrownBy(() -> BgNationalAssemblyProvider.parse(empty, Map.of()))
                .isInstanceOf(ListIngestionException.class);
    }
}
