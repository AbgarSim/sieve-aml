package dev.sieve.ingest.grparl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class GrParliamentProviderTest {

    private static String resource(String name) throws IOException {
        try (InputStream in = GrParliamentProviderTest.class.getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static List<SanctionedEntity> sample() throws IOException {
        return GrParliamentProvider.parse(
                List.of(
                        resource("/gr_parliament_sample.html"),
                        resource("/gr_parliament_page2.html")));
    }

    @Test
    void shouldReadEveryMemberOnEveryPageWhenPagesAreGiven() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "gr-mp-8c9d4a10-e7df-4f9f-a047-b01900db1a52",
                        "gr-mp-38d8eebb-6f0f-4a25-a5be-ae4d00d047f2",
                        "gr-mp-8586dc52-4803-4a03-85a9-b01900d9a93d",
                        "gr-mp-4c9702a5-bbed-4f62-997f-b01900da1f2a",
                        "gr-mp-da28629f-8ff3-4d16-9b94-91d0675b3cc4",
                        "gr-mp-60d8e525-9b5d-4c91-8b20-438333549712");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void shouldSplitFamilyFatherAndGivenNamesWhenTheNameHasThree() throws IOException {
        SanctionedEntity mp = sample().get(0);

        assertThat(mp.primaryName().fullName()).isEqualTo("Eirini Agapidaki");
        assertThat(mp.primaryName().familyName()).isEqualTo("Agapidaki");
        assertThat(mp.primaryName().middleName()).isEqualTo("Stylianou");
        assertThat(mp.primaryName().givenName()).isEqualTo("Eirini");
        assertThat(mp.nationalities()).containsExactly("GR");
        assertThat(mp.remarks())
                .isEqualTo("Member of the Hellenic Parliament for State; party: NEA DIMOKRATIA");
    }

    @Test
    void shouldKeepNamesInCommonUseWhenListedAfterTheGivenName() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(2).primaryName().fullName())
                .isEqualTo("Maria Nefeli Chatziioannidou");
        assertThat(entities.get(4).primaryName().fullName()).isEqualTo("Garyfallia Liana Kanelli");
        assertThat(entities.get(5).remarks())
                .isEqualTo(
                        "Member of the Hellenic Parliament for Athens B1 Constituency (North);"
                                + " party: NEA DIMOKRATIA");
    }

    @Test
    void shouldTakeThePartyFromTheTitleWhenTheLinkPointsElsewhere() throws IOException {
        assertThat(sample().get(3).remarks()).endsWith("; party: INDEPENDENT");
    }

    @Test
    void shouldReadOnceWhenAPageRepeats() throws IOException {
        String first = resource("/gr_parliament_sample.html");

        assertThat(GrParliamentProvider.parse(List.of(first, first))).hasSize(4);
    }

    @Test
    void shouldFindTheLastPageWhenThePagerLinksIt() throws IOException {
        assertThat(GrParliamentProvider.lastPage(resource("/gr_parliament_sample.html")))
                .isEqualTo(30);
        assertThat(GrParliamentProvider.lastPage("<html></html>")).isEqualTo(1);
    }

    @Test
    void shouldFailWhenThePagesHaveNoMembers() {
        assertThatThrownBy(() -> GrParliamentProvider.parse(List.of("<html></html>")))
                .isInstanceOf(ListIngestionException.class);
    }
}
