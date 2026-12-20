package dev.sieve.ingest.hncongreso;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.Test;

class HnCongresoProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                HnCongresoProviderTest.class.getResourceAsStream("/hn_legislature_sample.json")) {
            return HnCongresoProvider.parse(new ObjectMapper().readTree(in));
        }
    }

    @Test
    void shouldReadEveryDeputyWhenParsingTheSample() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "hn-dip-360",
                        "hn-dip-114",
                        "hn-dip-115",
                        "hn-dip-118",
                        "hn-dip-305",
                        "hn-dip-386");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.nationalities()).containsExactly("HN");
                            assertThat(e.images()).isEmpty();
                        });
    }

    @Test
    void shouldKeepTheAccentedDisplayNameWhenTheSplitNameDropsAccents() throws Exception {
        SanctionedEntity d = sample().get(3);

        assertThat(d.primaryName().fullName()).isEqualTo("JOSÉ CARLENTON DÁVILA MONDRAGÓN");
        assertThat(d.remarks())
                .isEqualTo(
                        "Deputy, National Congress of Honduras; department: FRANCISCO MORAZAN;"
                                + " party: PARTIDO INNOVACION Y UNIDAD SOCIAL DEMOCRATA");
    }

    @Test
    void shouldNameTheBoardOfficeWhenTheDeputySitsOnTheBoard() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(0).remarks())
                .isEqualTo(
                        "Deputy, National Congress of Honduras; board: Presidente;"
                                + " department: VALLE; party: PARTIDO NACIONAL DE HONDURAS");
        assertThat(entities.get(4).remarks()).contains("; board: I Secretario;");
    }

    @Test
    void shouldMarkAnAlternateWhenTheRoleIsSuplente() throws Exception {
        assertThat(sample().get(2).remarks())
                .startsWith("Alternate deputy, National Congress of Honduras; department:");
    }

    @Test
    void shouldSkipInactiveAndDuplicateRecordsWhenTheAnswerHasThem() throws Exception {
        String json =
                "{\"data\":{\"diputados\":["
                        + "{\"userId\":1,\"displayName\":\"ANA RUIZ\",\"isActive\":true},"
                        + "{\"userId\":1,\"displayName\":\"ANA RUIZ\",\"isActive\":true},"
                        + "{\"userId\":2,\"displayName\":\"LUIS PAZ\",\"isActive\":false}]}}";

        assertThat(HnCongresoProvider.parse(new ObjectMapper().readTree(json)))
                .extracting(SanctionedEntity::id)
                .containsExactly("hn-dip-1");
    }

    @Test
    void shouldFailWhenTheAnswerHasNoDeputies() {
        assertThatThrownBy(
                        () ->
                                HnCongresoProvider.parse(
                                        new ObjectMapper()
                                                .readTree("{\"isError\":true,\"data\":null}")))
                .isInstanceOf(ListIngestionException.class);
    }
}
