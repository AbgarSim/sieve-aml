package dev.sieve.ingest.uk;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.util.List;
import org.junit.jupiter.api.Test;

class UkProscribedProviderTest {

    @Test
    void shouldReadEveryOrganisationAndSkipRepealedEntries() throws Exception {
        List<SanctionedEntity> entities = parse();

        assertThat(entities).hasSize(98);
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.listSource()).isEqualTo(ListSource.UK_PROSCRIBED);
                            assertThat(e.entityType()).isEqualTo(EntityType.ORGANIZATION);
                            assertThat(e.id()).startsWith("uk-proscribed-");
                            assertThat(e.primaryName().fullName()).doesNotContain("...", "(");
                        });
        assertThat(entities).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
    }

    @Test
    void shouldTurnBracketedNamesIntoAliases() throws Exception {
        SanctionedEntity hamas = byName("Harakat al Muqawama al-Islamiyya");

        assertThat(hamas.aliases()).extracting(NameInfo::fullName).containsExactly("Hamas");

        SanctionedEntity isil = byName("Islamic State of Iraq and the Levant");
        assertThat(isil.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly(
                        "Islamic State of Iraq and al-Sham",
                        "Dawat al Islamiya fi Iraq wa al Sham (DAISh)");
    }

    @Test
    void shouldKeepIncludedGroupsAsARemark() throws Exception {
        SanctionedEntity awd = byName("Atomwaffen Division");

        assertThat(awd.aliases()).extracting(NameInfo::fullName).containsExactly("AWD");
        assertThat(awd.remarks()).isEqualTo("Including National Socialist Order (NSO)");
    }

    @Test
    void shouldDropTrailingFullStops() throws Exception {
        assertThat(byName("The Irish Republican Army").aliases()).isEmpty();
        assertThat(byName("Hizballah").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Party of God");
    }

    @Test
    void shouldSkipEllipsisEntries() {
        assertThat(UkProscribedProvider.OrganisationName.parse("...")).isNull();
        assertThat(UkProscribedProvider.OrganisationName.parse(" ")).isNull();
    }

    private static SanctionedEntity byName(String name) throws Exception {
        return parse().stream()
                .filter(e -> e.primaryName().fullName().equals(name))
                .findFirst()
                .orElseThrow();
    }

    private static List<SanctionedEntity> parse() throws Exception {
        UkProscribedProvider provider =
                new UkProscribedProvider(
                        URI.create("https://example.invalid/data.xml"), HttpClient.newHttpClient());
        try (InputStream in =
                UkProscribedProviderTest.class.getResourceAsStream("/uk_proscribed_sample.xml")) {
            return provider.parseResponse(in.readAllBytes());
        }
    }
}
