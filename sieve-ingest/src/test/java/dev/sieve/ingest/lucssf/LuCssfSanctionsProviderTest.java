package dev.sieve.ingest.lucssf;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class LuCssfSanctionsProviderTest {

    // Eight publications of the first page of the real list (fetched 2026-12-19).
    private static String page() throws Exception {
        try (InputStream in =
                LuCssfSanctionsProviderTest.class.getResourceAsStream(
                        "/lu_cssf_sanctions_sample.html")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static SanctionedEntity named(List<SanctionedEntity> all, String name) {
        return all.stream()
                .filter(e -> e.primaryName().fullName().equals(name))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void shouldKeepNamedSubjectsOnceWhenPublicationsRepeat() throws Exception {
        List<SanctionedEntity> all = LuCssfSanctionsProvider.parse(List.of(page(), page()));

        assertThat(all)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "VP Fund Solutions (Luxembourg) SA",
                        "KSG Agro S.A.",
                        "Corestate Capital Holding S.A.",
                        "BigRep SE");
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all)
                .allSatisfy(
                        e -> {
                            assertThat(e.id()).startsWith("lu-cssf-");
                            assertThat(e.listSource()).isEqualTo(ListSource.LU_CSSF_SANCTIONS);
                            assertThat(e.entityType()).isEqualTo(EntityType.ENTITY);
                            assertThat(e.topics()).containsExactly(RiskTopic.REGULATORY);
                        });
    }

    @Test
    void shouldListEveryPublicationWhenSubjectWasSanctionedTwice() throws Exception {
        SanctionedEntity e = named(LuCssfSanctionsProvider.parse(List.of(page())), "BigRep SE");

        assertThat(e.listedDate()).isEqualTo(Instant.parse("2026-04-01T00:00:00Z"));
        assertThat(e.remarks().split("\n"))
                .containsExactly(
                        "2026-08-21: Sanction administrative du 21 août 2026."
                                + " https://www.cssf.lu/fr/Document/"
                                + "sanction-administrative-du-21-aout-2026-5/",
                        "2026-04-01: Sanction administrative du 1er avril 2026."
                                + " https://www.cssf.lu/fr/Document/"
                                + "sanction-administrative-du-1er-avril-2026/");
        assertThat(e.programs().get(0).code()).isEqualTo("LU-CSSF-SANCTIONS");
    }

    @Test
    void shouldSkipPublicationWhenSubjectIsUnnamed() {
        assertThat(
                        LuCssfSanctionsProvider.subject(
                                "Sanction administrative à l’encontre d’un réviseur d’entreprises"
                                        + " agréé"))
                .isNull();
        assertThat(
                        LuCssfSanctionsProvider.subject(
                                "Sanction administrative à l’encontre des membres du conseil"))
                .isNull();
        assertThat(
                        LuCssfSanctionsProvider.subject(
                                "Sanction administrative à l’encontre d’Opexia PSF S.A."))
                .isEqualTo("Opexia PSF S.A.");
    }

    @Test
    void shouldInsertPageNumberWhenBuildingLaterPages() {
        assertThat(
                        LuCssfSanctionsProvider.pageUri(
                                URI.create(
                                        "https://www.cssf.lu/fr/publications-donnees/"
                                                + "?content_type=1387%2C623%2C625"),
                                3))
                .hasToString(
                        "https://www.cssf.lu/fr/publications-donnees/page/3/"
                                + "?content_type=1387%2C623%2C625");
    }

    @Test
    void shouldFailWhenPageHasNoPublications() {
        assertThatThrownBy(() -> LuCssfSanctionsProvider.parse(List.of("<html></html>")))
                .isInstanceOf(ListIngestionException.class);
    }
}
