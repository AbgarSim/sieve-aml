package dev.sieve.ingest.srdna;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class SrNationalAssemblyProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                SrNationalAssemblyProviderTest.class.getResourceAsStream(
                        "/sr_national_assembly_sample.html")) {
            return SrNationalAssemblyProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryMemberOnceWhenParsingTheSample() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "sr-dna-10207",
                        "sr-dna-10215",
                        "sr-dna-10748",
                        "sr-dna-10216",
                        "sr-dna-10218",
                        "sr-dna-10622",
                        "sr-dna-10238");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.nationalities()).containsExactly("SR");
                        });
    }

    @Test
    void shouldMoveTitlesAndDegreesOutOfTheNameWhenThePageAddsThem() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Michael A. Adhin",
                        "Ronnie Brunswijk",
                        "Ingrid Karta - Bink",
                        "Rossellie Cotino",
                        "Cheryl Dijksteel",
                        "Le-Roy Doorson",
                        "Tashana Lösche");
        assertThat(entities.get(0).primaryName().title()).isEqualTo("dr. h. c. ir.");
        assertThat(entities.get(4).primaryName().title()).isEqualTo("mr. MPH MS Bioetics");
        assertThat(entities.get(5).primaryName().title()).isNull();
    }

    @Test
    void shouldReadFunctionFactionAndPartyWhenPanelHasThem() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(0).remarks())
                .isEqualTo(
                        "Member of the National Assembly of Suriname; function: Voorzitter;"
                                + " faction: Nationale Democratische Partij;"
                                + " party: Nationale Democratische Partij");
        assertThat(entities.get(3).remarks()).contains("; function: Lid/ 2e vervanger;");
        assertThat(entities.get(0).images())
                .singleElement()
                .satisfies(
                        i ->
                                assertThat(i.url())
                                        .isEqualTo("https://www.dna.sr/media/fzlbqqg3/2.jpg"));
    }

    @Test
    void shouldFailWhenPageHasNoMemberPanels() {
        assertThatThrownBy(() -> SrNationalAssemblyProvider.parse("<html><body></body></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
