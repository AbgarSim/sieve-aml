package dev.sieve.ingest.uscftc;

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

class UsCftcEnforcementProviderTest {

    // The action table and pager of the real first page (fetched 2026-12-19).
    private static String page() throws Exception {
        try (InputStream in =
                UsCftcEnforcementProviderTest.class.getResourceAsStream(
                        "/us_cftc_enforcement_page0.html")) {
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
    void shouldReadEveryPartyOnceWhenPagesRepeat() throws Exception {
        List<SanctionedEntity> all = UsCftcEnforcementProvider.parse(List.of(page(), page()));

        assertThat(all).hasSize(19);
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all)
                .allSatisfy(
                        e -> {
                            assertThat(e.id()).startsWith("us-cftc-");
                            assertThat(e.listSource()).isEqualTo(ListSource.US_CFTC_ENFORCEMENT);
                            assertThat(e.topics()).containsExactly(RiskTopic.REGULATORY);
                        });
        assertThat(all)
                .extracting(e -> e.primaryName().fullName())
                .doesNotContain("27-WB-01", "Whistleblower Award Orders");
    }

    @Test
    void shouldJoinDocumentsWhenPartyIsNamedInSeveral() throws Exception {
        SanctionedEntity e =
                named(
                        UsCftcEnforcementProvider.parse(List.of(page())),
                        "Backward Hat Capital Fund LP");

        assertThat(e.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2026-11-20T00:00:00Z"));
        assertThat(e.remarks().split("\n")).hasSize(4);
        assertThat(e.remarks().split("\n")[0])
                .isEqualTo(
                        "2026-11-20: Complaint (CFTC Charges 11 Companies and Two Indiana"
                                + " Executives in $550 Million Fraud Scheme)."
                                + " https://www.cftc.gov/media/14966/"
                                + "ENF_BackwardHatCapitalFundComplaint111726/download");
        assertThat(e.programs().get(0).code()).isEqualTo("US-CFTC-ENFORCEMENT");
    }

    @Test
    void shouldJoinCutTitleWhenFullNameIsInSameRow() throws Exception {
        List<SanctionedEntity> all = UsCftcEnforcementProvider.parse(List.of(page()));
        SanctionedEntity e = named(all, "Walter Dunning Larrick III");

        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.remarks().split("\n")).hasSize(2);
        assertThat(all)
                .extracting(x -> x.primaryName().fullName())
                .filteredOn(n -> n.startsWith("Walter"))
                .hasSize(1);
    }

    @Test
    void shouldSplitPartiesWhenTwoPeopleAreNamed() {
        assertThat(UsCftcEnforcementProvider.parties("Brian Early and Alisha Kingrey"))
                .containsExactly("Brian Early", "Alisha Kingrey");
        assertThat(
                        UsCftcEnforcementProvider.parties(
                                "Solerti-Coto and Global Financial Institution LLC"))
                .containsExactly("Solerti-Coto and Global Financial Institution LLC");
        assertThat(UsCftcEnforcementProvider.parties("Michael B. DePetrillo, et al."))
                .containsExactly("Michael B. DePetrillo");
    }

    @Test
    void shouldReadPartyWhenTitleHasColonOrVersus() {
        assertThat(UsCftcEnforcementProvider.split("Administrative Order: Michael Talento"))
                .containsExactly("Administrative Order", "Michael Talento");
        assertThat(
                        UsCftcEnforcementProvider.split(
                                "TRO and Asset Freeze Order, CFTC v. Backward Hat Capital Fund LP,"
                                        + " et al."))
                .containsExactly(
                        "TRO and Asset Freeze Order", "Backward Hat Capital Fund LP, et al.");
        assertThat(UsCftcEnforcementProvider.split("Whistleblower Award Orders")).isNull();
    }

    @Test
    void shouldAddPageNumberWhenBuildingLaterPages() {
        assertThat(
                        UsCftcEnforcementProvider.pageUri(
                                URI.create(
                                        "https://www.cftc.gov/LawRegulation/EnforcementActions/"
                                                + "index.htm"),
                                261))
                .hasToString(
                        "https://www.cftc.gov/LawRegulation/EnforcementActions/index.htm?page=261");
    }

    @Test
    void shouldFailWhenPageHasNoActions() {
        assertThatThrownBy(() -> UsCftcEnforcementProvider.parse(List.of("<html></html>")))
                .isInstanceOf(ListIngestionException.class);
    }
}
