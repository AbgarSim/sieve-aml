package dev.sieve.ingest.au;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class AuListedTerroristsProviderTest {

    @Test
    void shouldReadEveryListedOrganisation() throws Exception {
        List<SanctionedEntity> entities = parse();

        assertThat(entities).hasSize(30);
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.listSource()).isEqualTo(ListSource.AU_LISTED_TERRORISTS);
                            assertThat(e.entityType()).isEqualTo(EntityType.ORGANIZATION);
                            assertThat(e.id()).startsWith("au-terror-");
                            assertThat(e.primaryName().fullName()).doesNotContain("\u200b");
                        });
    }

    @Test
    void shouldReadAcronymsAndListingDates() throws Exception {
        SanctionedEntity asg = byName("Abu Sayyaf Group");

        assertThat(asg.aliases()).extracting(NameInfo::fullName).containsExactly("ASG");
        assertThat(asg.listedDate()).isEqualTo(Instant.parse("2002-11-14T00:00:00Z"));
        assertThat(byName("Terrorgram").listedDate())
                .isEqualTo(Instant.parse("2025-06-27T00:00:00Z"));
    }

    @Test
    void shouldReadFormerNamesFromTheDateCell() throws Exception {
        SanctionedEntity jnim = byName("Jama’at Nusrat al-Islam wal-Muslimin");

        assertThat(jnim.aliases()).extracting(NameInfo::fullName).containsExactly("Al-Murabitun");
        assertThat(jnim.listedDate()).isEqualTo(Instant.parse("2014-11-05T00:00:00Z"));
    }

    private static SanctionedEntity byName(String name) throws Exception {
        return parse().stream()
                .filter(e -> e.primaryName().fullName().equals(name))
                .findFirst()
                .orElseThrow();
    }

    private static List<SanctionedEntity> parse() throws Exception {
        AuListedTerroristsProvider provider =
                new AuListedTerroristsProvider(
                        URI.create("https://example.invalid/"), HttpClient.newHttpClient());
        try (InputStream in =
                AuListedTerroristsProviderTest.class.getResourceAsStream(
                        "/au_listed_terrorists_sample.html")) {
            return provider.parseResponse(in.readAllBytes());
        }
    }
}
