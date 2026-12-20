package dev.sieve.ingest.eucor;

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

class EuCorMembersProviderTest {

    // Six cards of the first page of the real list (read 2026-12-20), photos and logos removed.
    private static String page() throws IOException {
        try (InputStream in =
                EuCorMembersProviderTest.class.getResourceAsStream("/eu_cor_members_sample.html")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void shouldReadEveryCardWhenThePageListsMembersAndAlternates() throws Exception {
        List<SanctionedEntity> entities = EuCorMembersProvider.parse(List.of(page()));

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "eu-cor-mikko-aaltonen",
                        "eu-cor-arnoldas-abramavicius",
                        "eu-cor-francesco-acquaroli",
                        "eu-cor-zaminou-ahamadi",
                        "eu-cor-celia-alberto-perez",
                        "eu-cor-nedzhmi-ali");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                        });
    }

    @Test
    void shouldSplitTheNameWhenTheFamilyNameIsInCapitals() throws Exception {
        SanctionedEntity e = EuCorMembersProvider.parse(List.of(page())).get(4);

        assertThat(e.primaryName().fullName()).isEqualTo("Celia ALBERTO PÉREZ");
        assertThat(e.primaryName().givenName()).isEqualTo("Celia");
        assertThat(e.primaryName().familyName()).isEqualTo("ALBERTO PÉREZ");
        assertThat(e.nationalities()).containsExactly("ES");
        assertThat(e.remarks())
                .isEqualTo(
                        "Alternate member of the European Committee of the Regions; member state:"
                                + " Spain; mandate: Director General for European Affairs,"
                                + " Government of the Canary Islands; group: EPP (European"
                                + " People's Party)");
    }

    @Test
    void shouldKeepTheGroupWhenTheMemberIsNonAttached() throws Exception {
        SanctionedEntity e = EuCorMembersProvider.parse(List.of(page())).get(5);

        assertThat(e.nationalities()).containsExactly("BG");
        assertThat(e.remarks())
                .startsWith("Member of the European Committee of the Regions")
                .endsWith("group: Non-attached");
    }

    @Test
    void shouldReadEachMemberOnceWhenPagesRepeatACard() throws Exception {
        assertThat(EuCorMembersProvider.parse(List.of(page(), page()))).hasSize(6);
    }

    @Test
    void shouldFailWhenThePageHasNoCards() {
        assertThatThrownBy(() -> EuCorMembersProvider.parse(List.of("<html></html>")))
                .isInstanceOf(ListIngestionException.class);
    }
}
