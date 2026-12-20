package dev.sieve.ingest.usfincenea;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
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

class UsFincenEnforcementProviderTest {

    private static final UsFincenEnforcementProvider PROVIDER =
            new UsFincenEnforcementProvider(
                    URI.create("http://localhost/enforcement-actions"), HttpClient.newHttpClient());

    // Fourteen rows of the real page's table (fetched 2026-12-19).
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UsFincenEnforcementProviderTest.class.getResourceAsStream(
                        "/us_fincen_enforcement_sample.html")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    private static SanctionedEntity named(String name) throws Exception {
        return sample().stream()
                .filter(e -> e.primaryName().fullName().equals(name))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void shouldMakeOneRecordPerSubjectWhenActionsRepeat() throws Exception {
        List<SanctionedEntity> all = sample();

        assertThat(all).hasSize(13);
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all)
                .allSatisfy(
                        e -> {
                            assertThat(e.id()).startsWith("us-fincen-ea-");
                            assertThat(e.listSource()).isEqualTo(ListSource.US_FINCEN_ENFORCEMENT);
                            assertThat(e.entityType()).isEqualTo(EntityType.ENTITY);
                            assertThat(e.topics()).containsExactly(RiskTopic.REGULATORY);
                        });
    }

    @Test
    void shouldMapActionWhenTitleIsInTheMatterOf() throws Exception {
        SanctionedEntity e = named("Bank of America, N.A.");

        assertThat(e.aliases()).isEmpty();
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2026-10-13T00:00:00Z"));
        assertThat(e.remarks())
                .isEqualTo(
                        "2026-10-13: FinCEN enforcement action 2026-03 (Depository"
                                + " Institutions). https://www.fincen.gov/system/files/2026-10/"
                                + "BoA-Consent-Order-Execution-Final.pdf");
        assertThat(e.programs().get(0).code()).isEqualTo("US-FINCEN-ENFORCEMENT");
    }

    @Test
    void shouldJoinActionsWhenSubjectRepeats() throws Exception {
        SanctionedEntity e = named("HSBC Bank USA N.A.");

        assertThat(e.remarks().split("\n"))
                .containsExactly(
                        "2012-12-11: FinCEN enforcement action 2012-02 (Depository Institutions)."
                                + " https://www.fincen.gov/system/files/enforcement_action/"
                                + "2020-05-21/HSBC_ASSESSMENT.pdf",
                        "2012-12-11: FinCEN enforcement action 2012-02 (Money Services"
                                + " Businesses). https://www.fincen.gov/system/files/"
                                + "enforcement_action/20121211.pdf");
    }

    @Test
    void shouldReadAliasesWhenTitleHasDoingBusinessAs() throws Exception {
        assertThat(named("Kustandy Rayyan").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Thriftway Food Mart");
        assertThat(named("BTC-E").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Canton Business Corporation and Alexander Vinnik");
        assertThat(named("Lower Sioux Indian Community").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Jackpot Junction Casino Hotel");
        assertThat(named("Gulfside Casino Partnership").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Copa Casino");
    }

    @Test
    void shouldDropNotesWhenTitleCarriesThem() {
        assertThat(
                        UsFincenEnforcementProvider.names(
                                "In the Matter of Binance Holdings Limited, et. al. d/b/a Binance"
                                        + " and Binance.com"))
                .containsExactly("Binance Holdings Limited", "Binance and Binance.com");
        assertThat(
                        UsFincenEnforcementProvider.names(
                                "In the Matter of Artichoke Joe’s Casino [UPDATED, See #2018-02]"))
                .containsExactly("Artichoke Joe’s Casino");
        assertThat(
                        UsFincenEnforcementProvider.names(
                                "In the Matter of Ripple Labs, Inc. XRP Fund II, LLC Attachment A:"
                                        + " Statement of Facts and Violations"))
                .containsExactly("Ripple Labs, Inc. XRP Fund II, LLC");
        assertThat(UsFincenEnforcementProvider.names("Paxful, Inc. and Paxful USA, Inc."))
                .containsExactly("Paxful, Inc. and Paxful USA, Inc.");
    }

    @Test
    void shouldFailWhenPageHasNoTable() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "<html><body>Maintenance</body></html>"
                                                .getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
