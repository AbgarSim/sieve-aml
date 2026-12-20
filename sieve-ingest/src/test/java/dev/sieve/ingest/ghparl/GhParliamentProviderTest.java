package dev.sieve.ingest.ghparl;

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

class GhParliamentProviderTest {

    private static String page() throws IOException {
        try (InputStream in =
                GhParliamentProviderTest.class.getResourceAsStream("/gh_parliament_sample.html")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void shouldReadEveryMemberWhenParsingTheSample() throws IOException {
        List<SanctionedEntity> entities = GhParliamentProvider.parse(List.of(page()));

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "gh-mp-94278",
                        "gh-mp-94063",
                        "gh-mp-94042",
                        "gh-mp-94015",
                        "gh-mp-94018",
                        "gh-mp-94269");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.nationalities()).containsExactly("GH"));
    }

    @Test
    void shouldReadConstituencyPartyAndPhotoWhenAMemberIsListed() throws IOException {
        SanctionedEntity m = GhParliamentProvider.parse(List.of(page())).get(1);

        assertThat(m.primaryName().fullName()).isEqualTo("Abena Osei-Asare");
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the Parliament of Ghana; constituency: Atiwa East; party: New"
                                + " Patriotic Party");
        assertThat(m.images().get(0).url())
                .isEqualTo("https://www.parliament.gh/cspics/mps/94063.jpg");
        assertThat(m.images().get(0).pageUrl())
                .isEqualTo("https://www.parliament.gh/members?mp=94063");
    }

    @Test
    void shouldReadTheLastPageWhenThePageIsPaged() throws IOException {
        assertThat(GhParliamentProvider.lastPage(page())).isEqualTo(7);
        assertThat(GhParliamentProvider.lastPage("<html></html>")).isEqualTo(1);
    }

    @Test
    void shouldReadEachMemberOnceWhenPagesRepeatAMember() throws IOException {
        assertThat(GhParliamentProvider.parse(List.of(page(), page()))).hasSize(6);
    }

    @Test
    void shouldFailWhenThePagesHaveNoMembers() {
        assertThatThrownBy(() -> GhParliamentProvider.parse(List.of("<html></html>")))
                .isInstanceOf(ListIngestionException.class);
    }
}
