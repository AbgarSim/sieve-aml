package dev.sieve.ingest.ttparl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class TtParliamentProviderTest {

    private static String sample() throws IOException {
        try (InputStream in =
                TtParliamentProviderTest.class.getResourceAsStream("/tt_parliament_sample.html")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void shouldReadEachMemberOnceWhenPagesRepeat() throws Exception {
        String page = sample();
        List<SanctionedEntity> entities = TtParliamentProvider.parse(List.of(page, page));

        assertThat(entities).hasSize(8);
        assertThat(entities.get(0).id()).isEqualTo("tt-mp-mustapha-abdul-hamid");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("TT");
                        });
    }

    @Test
    void shouldDescribeARepresentativeWhenTheRowHasAConstituency() throws Exception {
        SanctionedEntity m = TtParliamentProvider.parse(List.of(sample())).get(3);

        assertThat(m.id()).isEqualTo("tt-mp-roger-alexander");
        assertThat(m.primaryName().fullName()).isEqualTo("Roger Alexander");
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the House of Representatives of Trinidad and Tobago;"
                                + " constituency: Tunapuna; party: UNC; current member");
        assertThat(m.images().get(0).url())
                .isEqualTo(
                        "https://www.ttparliament.org/wp-content/uploads/2025/05/RogerAlexanderWEB.jpg");
    }

    @Test
    void shouldDescribeASenatorWhenTheNameIsStyledSenator() throws Exception {
        List<SanctionedEntity> entities = TtParliamentProvider.parse(List.of(sample()));

        assertThat(entities.get(0).primaryName().fullName()).isEqualTo("Mustapha Abdul-Hamid");
        assertThat(entities.get(0).remarks())
                .isEqualTo(
                        "Senator, Parliament of Trinidad and Tobago (Temporary Senator);"
                                + " party: PNM; former member");
        assertThat(entities.get(1).primaryName().fullName()).isEqualTo("Faris Al-Rawi");
        assertThat(entities.get(2).primaryName().fullName()).isEqualTo("Phillip Alexander");
        assertThat(entities.get(7).primaryName().fullName()).isEqualTo("Marlene Attzs");
        assertThat(entities.get(7).remarks())
                .isEqualTo(
                        "Senator, Parliament of Trinidad and Tobago; party: Independent;"
                                + " current member");
    }

    @Test
    void shouldRemoveStylesWhenTheNameCarriesThem() {
        assertThat(TtParliamentProvider.name("Dr. Aiyna Ali, MP")).isEqualTo("Aiyna Ali");
        assertThat(TtParliamentProvider.name("The Honourable Khadijah Ameen, MP"))
                .isEqualTo("Khadijah Ameen");
        assertThat(TtParliamentProvider.name("Senator the Honourable Darrell Allahar"))
                .isEqualTo("Darrell Allahar");
    }

    @Test
    void shouldFindTheLastPageWhenThePageLinksToOthers() throws Exception {
        assertThat(TtParliamentProvider.lastPage(sample())).isEqualTo(10);
        assertThat(TtParliamentProvider.lastPage("<html></html>")).isEqualTo(1);
    }

    @Test
    void shouldFailWhenThePageHasNoMembers() {
        assertThatThrownBy(() -> TtParliamentProvider.parse(List.of("<html></html>")))
                .isInstanceOf(ListIngestionException.class);
    }
}
