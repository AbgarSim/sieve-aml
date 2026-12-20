package dev.sieve.ingest.czsanctions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class CzNationalSanctionsProviderTest {

    private static final CzNationalSanctionsProvider PROVIDER =
            new CzNationalSanctionsProvider(
                    URI.create("http://localhost/jnp/cz/o_ministerstvu/otevrena_data/index_5.html"),
                    HttpClient.newHttpClient());

    private static byte[] resource(String name) throws Exception {
        try (InputStream in =
                CzNationalSanctionsProviderTest.class.getResourceAsStream("/" + name)) {
            return in.readAllBytes();
        }
    }

    // Eleven rows of the real CSV (update of 23 July 2026, fetched 2026-12-20): seven in force,
    // two amended and two revoked.
    private static List<SanctionedEntity> sample() throws Exception {
        return PROVIDER.parseResponse(resource("cz_national_sanctions_sample.csv"));
    }

    private static Map<String, SanctionedEntity> byName() throws Exception {
        return sample().stream()
                .collect(Collectors.toMap(e -> e.primaryName().fullName(), Function.identity()));
    }

    @Test
    void shouldFindCsvLinkOnPage() throws Exception {
        String page =
                new String(resource("cz_national_sanctions_page.html"), StandardCharsets.UTF_8);
        assertThat(CzNationalSanctionsProvider.csvLink(page))
                .isEqualTo("/file/6248997/Vnitrostatni_sankcni_seznam_2026_07_23.csv");
    }

    @Test
    void shouldKeepOnlyEntriesInForceWhenRowsAreAmendedOrRevoked() throws Exception {
        assertThat(sample())
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Vladimir Michajlovič GUNĎAJEV",
                        "Olga Borisovna ZORIKOVOVÁ",
                        "Rostislav Andrejevič ZORIKOV",
                        "Federální státní unitární podnik Podnik pro správu majetku vzahraničí"
                                + " Kanceláře prezidenta Ruské federace (Goszagransobstvennost)",
                        "Voice of Europe s.r.o.",
                        "Mikheil JINJOLIA",
                        "Al-Qard Al-Hassan Association");
        assertThat(sample()).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(sample()).allSatisfy(e -> assertThat(e.id()).startsWith("cz-nss-"));
    }

    @Test
    void shouldKeepIdsWhenReadTwice() throws Exception {
        assertThat(sample())
                .extracting(SanctionedEntity::id)
                .containsExactlyElementsOf(sample().stream().map(SanctionedEntity::id).toList());
    }

    @Test
    void shouldCombineSpellingsOfTheSameScriptWhenPersonIsListed() throws Exception {
        SanctionedEntity e = byName().get("Vladimir Michajlovič GUNĎAJEV");
        assertThat(e.listSource()).isEqualTo(ListSource.CZ_NATIONAL_SANCTIONS);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().givenName()).isEqualTo("Vladimir Michajlovič");
        assertThat(e.primaryName().familyName()).isEqualTo("GUNĎAJEV");
        assertThat(e.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly(
                        "Vladimir Mikhailovich GUNĎAJEV",
                        "Vladimir Michajlovič GUNDYAYEV",
                        "Vladimir Mikhailovich GUNDYAYEV",
                        "Владимир Михайлович ГУНДЯЕВ");
        assertThat(e.aliases().get(3).script()).isEqualTo(ScriptType.CYRILLIC);
        assertThat(e.datesOfBirth()).containsExactly(LocalDate.of(1946, 11, 20));
        assertThat(e.nationalities()).containsExactly("Ruská federace");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2023-04-26T00:00:00Z"));
        assertThat(e.remarks())
                .startsWith("Vladimir Michajlovič Gunďajev, známý rovněž jako patriarcha Kirill")
                .contains("Listing act: Usnesení vlády č. 295 ze dne 26. 4. 2023")
                .contains("Measures: ");
        assertThat(e.topics()).containsExactly(RiskTopic.SANCTION);
    }

    @Test
    void shouldTakeTheRowInForceWhenEntryWasAmended() throws Exception {
        SanctionedEntity e = byName().get("Rostislav Andrejevič ZORIKOV");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2023-10-25T00:00:00Z"));
        assertThat(e.remarks()).contains("Usnesení vlády č. 802");
    }

    @Test
    void shouldReadGeorgianSpellingAsOtherScript() throws Exception {
        SanctionedEntity e = byName().get("Mikheil JINJOLIA");
        assertThat(e.aliases()).extracting(NameInfo::fullName).containsExactly("მიხეილ ჯინჯოლია");
        assertThat(e.aliases().get(0).script()).isEqualTo(ScriptType.OTHER);
    }

    @Test
    void shouldReadOrganisationWithAliasesAndSeat() throws Exception {
        SanctionedEntity e = byName().get("Al-Qard Al-Hassan Association");
        assertThat(e.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(e.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("AQAH", "القرض الحسن");
        assertThat(e.addresses())
                .extracting(Address::country)
                .containsExactly("Libanonská republika");
        assertThat(e.nationalities()).isEmpty();
        assertThat(e.datesOfBirth()).isEmpty();
    }

    @Test
    void shouldFailWhenHeaderIsMissing() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "a,b,c\n1,2,3\n".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
