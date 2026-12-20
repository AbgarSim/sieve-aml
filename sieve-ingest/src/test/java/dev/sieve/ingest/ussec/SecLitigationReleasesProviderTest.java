package dev.sieve.ingest.ussec;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityLink;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class SecLitigationReleasesProviderTest {

    private static final SecLitigationReleasesProvider PROVIDER =
            new SecLitigationReleasesProvider(
                    URI.create("http://localhost/litigation-releases"), HttpClient.newHttpClient());

    // Twelve releases from the first, second, 41st and last pages of the list as read on
    // 2026-12-20, in the page's row markup with the "See also" files and page chrome trimmed (the
    // shown dates are written from each row's datetime), and the first page's "Last" pager link.
    private static String html() throws Exception {
        try (InputStream in =
                SecLitigationReleasesProviderTest.class.getResourceAsStream(
                        "/us_sec_litigation_sample.html")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static List<SanctionedEntity> sample() throws Exception {
        return PROVIDER.parseResponse(html().getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void shouldSplitCaptionsIntoPartiesWhenPageIsParsed() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all).hasSize(27);
        assertThat(all)
                .extracting(e -> e.primaryName().fullName())
                .startsWith(
                        "Jaime Castle",
                        "Patricia Mentas",
                        "Ismael Zarco Sanchez",
                        "Goldco Direct LLC",
                        "Trevor Gerszt",
                        "Johnathan Douglas Koehler")
                .contains("Sisu Capital, LLC", "PACCAR Inc", "SocalAmeritix Limited Partnership")
                .doesNotContain("CryptoFX", "Adondakis", "Edit Fintzi Ferder");
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all)
                .allSatisfy(
                        e -> {
                            assertThat(e.listSource()).isEqualTo(ListSource.US_SEC_LITIGATION);
                            assertThat(e.topics()).containsExactly(RiskTopic.REGULATORY);
                            assertThat(e.id()).startsWith("us-sec-lr-");
                        });
    }

    @Test
    void shouldMapPartyWithReleaseWhenNamed() throws Exception {
        SanctionedEntity e = sample().get(0);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2026-12-18T00:00:00Z"));
        assertThat(e.remarks())
                .isEqualTo(
                        "SEC litigation release LR-26726 (2026-12-18) naming: Jaime Castle and"
                                + " Patricia Mentas");
        assertThat(e.links())
                .extracting(EntityLink::url)
                .containsExactly(
                        "https://www.sec.gov/enforcement-litigation/litigation-releases/lr-26726");
    }

    @Test
    void shouldKeepFormerNameAsAliasAndTypeCompaniesWhenListed() throws Exception {
        SanctionedEntity sangrix =
                sample().stream()
                        .filter(e -> e.primaryName().fullName().equals("Sangrix Inc."))
                        .findFirst()
                        .orElseThrow();
        assertThat(sangrix.entityType()).isEqualTo(EntityType.ORGANIZATION);
        assertThat(sangrix.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Bit Origin Ltd");
    }

    @Test
    void shouldLeaveOutReliefDefendantsWhenCaptionLabelsThem() {
        assertThat(
                        SecLitigationReleasesProvider.caption(
                                "Mordechai Haim Ferder and Simba IL Holdings LLC, Defendants;"
                                        + " Mordechai Haim Ferder and Edit Fintzi Ferder in Their"
                                        + " Capacities as Trustees of the Haim Family Trust,"
                                        + " Relief Defendants"))
                .isEqualTo("Mordechai Haim Ferder and Simba IL Holdings LLC");
        assertThat(SecLitigationReleasesProvider.caption("CryptoFX: Ismael Zarco Sanchez et al."))
                .isEqualTo("Ismael Zarco Sanchez et al.");
    }

    @Test
    void shouldReadLastPageWhenPagerLinksIt() throws Exception {
        assertThat(SecLitigationReleasesProvider.lastPage(html())).isEqualTo(120);
        assertThat(SecLitigationReleasesProvider.lastPage("<html></html>")).isZero();
    }

    @Test
    void shouldFailWhenPageHasNoReleases() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "<html></html>".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
