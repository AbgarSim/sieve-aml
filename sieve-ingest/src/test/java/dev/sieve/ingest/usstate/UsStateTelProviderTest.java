package dev.sieve.ingest.usstate;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.util.List;
import org.junit.jupiter.api.Test;

class UsStateTelProviderTest {

    @Test
    void shouldReadTheDesigneesButNotTheDelistedGroups() throws Exception {
        List<SanctionedEntity> entities = parse();

        assertThat(entities).hasSize(56);
        assertThat(entities)
                .allSatisfy(e -> assertThat(e.listSource()).isEqualTo(ListSource.US_STATE_TEL));
        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .doesNotContain("Libyan Islamic Fighting Group");
    }

    @Test
    void shouldSplitAkaAndFkaNames() throws Exception {
        SanctionedEntity taqwa = byName("Al Taqwa Trade, Property and Industry Company Ltd");

        assertThat(taqwa.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly(
                        "Al Taqwa Trade, Property and Industry",
                        "Al Taqwa Trade, Property and Industry Establishment",
                        "Himmat Establishment",
                        "Waldenberg, AG");
    }

    @Test
    void shouldReadNestedBracketsAndQualifiers() throws Exception {
        assertThat(byName("Army for the Liberation of Rwanda").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("ALIR", "Interahamwe, Former Armed Forces (EX-FAR)");
        SanctionedEntity rihs = byName("Revival of Islamic Heritage Society");
        assertThat(rihs.remarks()).contains("Kuwait office not designated");
        assertThat(rihs.aliases()).extracting(NameInfo::fullName).contains("Jamia Ihya ul Turath");
    }

    @Test
    void shouldSplitCommaSeparatedAka() throws Exception {
        assertThat(byName("Tunisian Combat Group").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly(
                        "GCT",
                        "Groupe Combattant Tunisien",
                        "Jama’a Combattante Tunisien",
                        "JCT",
                        "Tunisian Combatant Group");
    }

    private static SanctionedEntity byName(String name) throws Exception {
        return parse().stream()
                .filter(e -> e.primaryName().fullName().equals(name))
                .findFirst()
                .orElseThrow();
    }

    private static List<SanctionedEntity> parse() throws Exception {
        UsStateTelProvider provider =
                new UsStateTelProvider(
                        URI.create("https://example.invalid/"), HttpClient.newHttpClient());
        try (InputStream in =
                UsStateTelProviderTest.class.getResourceAsStream("/us_state_tel_sample.html")) {
            return provider.parseResponse(in.readAllBytes());
        }
    }
}
