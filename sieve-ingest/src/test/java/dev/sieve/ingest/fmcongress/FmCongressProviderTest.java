package dev.sieve.ingest.fmcongress;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.Test;

class FmCongressProviderTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                FmCongressProviderTest.class.getResourceAsStream("/fm_congress_sample.json")) {
            return FmCongressProvider.parse(MAPPER.readTree(in));
        }
    }

    @Test
    void shouldReadTheMembersPageWhenTheAnswerHoldsOtherPages() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities).hasSize(14);
        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .startsWith("Esmond B. Moses", "Robson U. Romolow", "Julio M marar")
                .contains("Victor 'Vicki' Gouland", "Johnson A. Asher")
                .endsWith("Andrew R. Yatilman");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.id()).startsWith("fm-cong-");
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.listSource()).isEqualTo(ListSource.FM_CONGRESS);
                            assertThat(e.nationalities()).containsExactly("FM");
                            assertThat(e.images()).hasSize(1);
                        });
        assertThat(entities).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
    }

    @Test
    void shouldNameTheOfficeOrTheStateWhenTheCardGivesOne() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(0).remarks())
                .isEqualTo(
                        "Member of the Congress of the Federated States of Micronesia (24th"
                                + " Congress); office: SPEAKER");
        assertThat(entities.get(3).remarks())
                .isEqualTo(
                        "Member of the Congress of the Federated States of Micronesia (24th"
                                + " Congress); State of Pohnpei");
        assertThat(entities.get(0).images().get(0).url())
                .isEqualTo(
                        "https://www.cfsm.gov.fm/wp-content/uploads/2024/03/speaker-moses-773x1024.jpg");
        assertThat(entities.get(0).images().get(0).pageUrl())
                .isEqualTo("https://www.cfsm.gov.fm/24th-congress-members/");
    }

    @Test
    void shouldFailWhenNoPageIsAMembersPage() throws IOException {
        assertThatThrownBy(
                        () ->
                                FmCongressProvider.parse(
                                        MAPPER.readTree("[{\"slug\":\"24th-bills\"}]")))
                .isInstanceOf(ListIngestionException.class);
    }
}
