package dev.sieve.ingest.nz;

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
import java.util.StringJoiner;
import org.junit.jupiter.api.Test;

class NzDesignatedTerroristsProviderTest {

    @Test
    void shouldReadOnlyCurrentDesignations() throws Exception {
        List<SanctionedEntity> entities = parse();

        assertThat(entities).hasSize(21);
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.listSource())
                                    .isEqualTo(ListSource.NZ_DESIGNATED_TERRORISTS);
                            assertThat(e.id()).startsWith("nz-tsa-");
                        });
        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .doesNotContain("Euskadi Ta Askatasuna", "Islamic Resistance");
    }

    @Test
    void shouldReadAliasesAndDesignationDates() throws Exception {
        SanctionedEntity shabaab = byName("Al-Shabaab");

        assertThat(shabaab.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly(
                        "Al-Shabaab al-Islamiya",
                        "Harakat al-Shabaab al-Mujahideen",
                        "Mujahidin Youth Movement",
                        "Shabaab al-Mujahideen Movement",
                        "Young Mujahideen Movement in Somalia");
        assertThat(shabaab.listedDate()).isEqualTo(Instant.parse("2010-02-10T00:00:00Z"));
        assertThat(byName("Continuity Irish Republican Army").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Continuity IRA", "CIRA");
    }

    @Test
    void shouldReadTheDesignatedPerson() throws Exception {
        SanctionedEntity person = byName("Tarrant, Brenton Harrison");

        assertThat(person.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(person.primaryName().familyName()).isEqualTo("Tarrant");
        assertThat(person.primaryName().givenName()).isEqualTo("Brenton Harrison");
        assertThat(person.datesOfBirth()).containsExactly(LocalDate.of(1990, 10, 27));
    }

    @Test
    void shouldSplitSemicolonAliasLists() {
        StringJoiner remarks = new StringJoiner("\n");

        assertThat(
                        NzDesignatedTerroristsProvider.aliases(
                                "ISIL Sinai, formerly designated under the description Ansar Bayt"
                                        + " al-Maqdis (ABM); also known as Ansar Jerusalem; and,"
                                        + " Aknaf Bayt al-Maqdis.",
                                remarks))
                .containsExactly("Ansar Jerusalem", "Aknaf Bayt al-Maqdis");
        assertThat(remarks.toString())
                .isEqualTo(
                        "ISIL Sinai, formerly designated under the description Ansar Bayt"
                                + " al-Maqdis (ABM)");
    }

    private static SanctionedEntity byName(String name) throws Exception {
        return parse().stream()
                .filter(e -> e.primaryName().fullName().equals(name))
                .findFirst()
                .orElseThrow();
    }

    private static List<SanctionedEntity> parse() throws Exception {
        NzDesignatedTerroristsProvider provider =
                new NzDesignatedTerroristsProvider(
                        URI.create("https://example.invalid/"), HttpClient.newHttpClient());
        try (InputStream in =
                NzDesignatedTerroristsProviderTest.class.getResourceAsStream(
                        "/nz_designated_terrorists_sample.html")) {
            return provider.parseResponse(in.readAllBytes());
        }
    }
}
