package dev.sieve.ingest.usstate;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class UsStateFtoProviderTest {

    @Test
    void shouldReadOnlyTheDesignatedTable() throws Exception {
        List<SanctionedEntity> entities = parse();

        assertThat(entities).hasSize(101);
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.listSource()).isEqualTo(ListSource.US_STATE_FTO);
                            assertThat(e.entityType()).isEqualTo(EntityType.ORGANIZATION);
                            assertThat(e.id()).startsWith("us-fto-");
                            assertThat(e.listedDate()).isNotNull();
                        });
        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .doesNotContain("Aum Shinrikyo", "Basque Fatherland and Liberty");
    }

    @Test
    void shouldReadAkaNamesAndDates() throws Exception {
        SanctionedEntity juarez = byName("Juarez Cartel");

        assertThat(juarez.aliases()).extracting(NameInfo::fullName).containsExactly("La Linea");
        assertThat(juarez.listedDate()).isEqualTo(Instant.parse("2026-07-16T00:00:00Z"));
    }

    @Test
    void shouldKeepAmendmentsAsRemarks() throws Exception {
        SanctionedEntity sinai = byName("ISIS-Sinai Province");

        assertThat(sinai.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Ansar Bayt al-Maqdis");
        assertThat(sinai.remarks()).contains("ISIL Sinai Province Amendment (September 30, 2015)");
    }

    @Test
    void shouldReadAcronymsAsAliases() throws Exception {
        assertThat(byName("Islamic Revolutionary Guard Corps").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("IRGC");
    }

    @Test
    void shouldReadDates() {
        assertThat(UsStateFtoProvider.date("November 16, 2026"))
                .isEqualTo(LocalDate.of(2026, 11, 16));
        assertThat(UsStateFtoProvider.date("Date Implemented")).isNull();
    }

    private static SanctionedEntity byName(String name) throws Exception {
        return parse().stream()
                .filter(e -> e.primaryName().fullName().equals(name))
                .findFirst()
                .orElseThrow();
    }

    private static List<SanctionedEntity> parse() throws Exception {
        UsStateFtoProvider provider =
                new UsStateFtoProvider(
                        URI.create("https://example.invalid/"), HttpClient.newHttpClient());
        try (InputStream in =
                UsStateFtoProviderTest.class.getResourceAsStream("/us_state_fto_sample.html")) {
            return provider.parseResponse(in.readAllBytes());
        }
    }
}
