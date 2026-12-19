package dev.sieve.ingest.fieduskunta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.Test;

class FiEduskuntaProviderTest {

    private static JsonNode page(int n) throws IOException {
        try (InputStream in =
                FiEduskuntaProviderTest.class.getResourceAsStream(
                        "/fi_eduskunta_page" + n + ".json")) {
            return new ObjectMapper().readTree(in);
        }
    }

    private static List<SanctionedEntity> sample() throws IOException {
        return FiEduskuntaProvider.parse(List.of(page(0), page(1), page(2)));
    }

    @Test
    void shouldReadEveryRowOfEveryPageWhenPagesAreGiven() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities).hasSize(13);
        assertThat(entities.get(0).id()).isEqualTo("fi-mp-1109");
        assertThat(entities.get(12).id()).isEqualTo("fi-mp-1528");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void shouldGiveNamePartyAndSeatWhenTheRowHasThem() throws IOException {
        SanctionedEntity mp = sample().get(0);

        assertThat(mp.primaryName().fullName()).isEqualTo("Jussi Halla-aho");
        assertThat(mp.primaryName().givenName()).isEqualTo("Jussi");
        assertThat(mp.primaryName().familyName()).isEqualTo("Halla-aho");
        assertThat(mp.nationalities()).containsExactly("FI");
        assertThat(mp.remarks())
                .isEqualTo("Member of the Parliament of Finland; party code: ps; seat 0");
    }

    @Test
    void shouldMarkMinistersWhenTheFlagIsSet() throws IOException {
        SanctionedEntity mp = sample().get(3);

        assertThat(mp.primaryName().fullName()).isEqualTo("Joakim Strand");
        assertThat(mp.remarks())
                .isEqualTo("Member of the Parliament of Finland; minister; party code: r; seat 27");
    }

    @Test
    void shouldReadOnceWhenAPageRepeats() throws IOException {
        assertThat(FiEduskuntaProvider.parse(List.of(page(0), page(0)))).hasSize(9);
    }

    @Test
    void shouldFailWhenNoPageHasRows() throws IOException {
        assertThatThrownBy(() -> FiEduskuntaProvider.parse(List.of(page(2))))
                .isInstanceOf(ListIngestionException.class);
    }
}
