package dev.sieve.ingest.ltlpt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityLink;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.LinkKind;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class LtIllegalGamblingProviderTest {

    private static final LtIllegalGamblingProvider PROVIDER =
            new LtIllegalGamblingProvider(
                    URI.create("http://localhost/sarasas/"), HttpClient.newHttpClient());

    // Twelve rows of the real page (read 2026-12-20), with its header table and table header.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                LtIllegalGamblingProviderTest.class.getResourceAsStream(
                        "/lt_illegal_gambling_sample.html")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    private static SanctionedEntity named(List<SanctionedEntity> all, String name) {
        return all.stream()
                .filter(e -> e.primaryName().fullName().equals(name))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void shouldMakeOneRecordPerOperatorWhenRowsShareIt() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Unibet (International) Ltd.",
                        "WHG (International) Limited",
                        "admiralxxx.best",
                        "PinBet Malta Ltd",
                        "Ragnarok Corporation NV.",
                        "Disrupt Entertainment N.V.",
                        "Disrupt Entertainment Limited N.V.",
                        "Spin City Ltd",
                        "OCEAVENTURE LIMITED",
                        "MT SecureTrade Limited",
                        "Altacore N.V.",
                        "Altaprime Limited",
                        "PPB Counterparty Services Limited",
                        "PPB Entertainment Limited",
                        "Betfair Casino Limited",
                        "Brivio Limited",
                        "Invicta Networks N.V.");
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all).allSatisfy(e -> assertThat(e.id()).startsWith("lt-lpt-"));
        assertThat(all).allSatisfy(e -> assertThat(e.entityType()).isEqualTo(EntityType.ENTITY));
        assertThat(all)
                .allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.REGULATORY));
    }

    @Test
    void shouldGatherDomainsAndRulingsWhenOperatorRepeats() throws Exception {
        SanctionedEntity unibet = sample().get(0);
        assertThat(unibet.listSource()).isEqualTo(ListSource.LT_ILLEGAL_GAMBLING);
        assertThat(unibet.links())
                .extracting(EntityLink::url)
                .containsExactly("unibet.lt", "unibet.com");
        assertThat(unibet.links()).extracting(EntityLink::kind).containsOnly(LinkKind.WEBSITE);
        assertThat(unibet.listingReasons())
                .containsExactly(
                        "Vilniaus apygardos administracinio teismo 2016 m. sausio 15 d. nutartis"
                                + " administracinėje byloje Nr. I-5545-484/2016");
        assertThat(unibet.listedDate()).isEqualTo(Instant.parse("2016-01-15T00:00:00Z"));
        assertThat(unibet.remarks()).isEqualTo("Illegal gambling operator; blocked domains: 2");

        SanctionedEntity brivio = named(sample(), "Brivio Limited");
        assertThat(brivio.links())
                .extracting(EntityLink::url)
                .containsExactly("vulkanvegas1.com", "icecasino.com");
        assertThat(brivio.listingReasons()).hasSize(2);
        assertThat(brivio.listedDate()).isEqualTo(Instant.parse("2021-07-30T00:00:00Z"));
        assertThat(brivio.remarks())
                .isEqualTo(
                        "Illegal gambling operator; blocked domains: 2\n"
                                + "Listed together with: Invicta Networks N.V.");
    }

    @Test
    void shouldNameRecordAfterDomainWhenOperatorNotGiven() throws Exception {
        SanctionedEntity e = named(sample(), "admiralxxx.best");
        assertThat(e.links()).extracting(EntityLink::url).containsExactly("admiralxxx.best");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2021-08-12T00:00:00Z"));
    }

    @Test
    void shouldSplitDomainCellWhenItHoldsSeveral() throws Exception {
        SanctionedEntity e = named(sample(), "MT SecureTrade Limited");
        assertThat(e.links())
                .extracting(EntityLink::url)
                .containsExactly(
                        "www.betspin.com", "www.guts.com", "rizk.com", "www.metalcasino.com");
    }

    @Test
    void shouldSplitOperatorNamesWhenQuotesAndSeparatorsVary() {
        assertThat(
                        LtIllegalGamblingProvider.operators(
                                "„PPB Counterparty Services Limited“, „PPB Entertainment Limited“"
                                        + " ir „Betfair Casino Limited“"))
                .containsExactly(
                        "PPB Counterparty Services Limited",
                        "PPB Entertainment Limited",
                        "Betfair Casino Limited");
        assertThat(LtIllegalGamblingProvider.operators("„WIRAON B.V.“; „BRIANTIE LIMITED“"))
                .containsExactly("WIRAON B.V.", "BRIANTIE LIMITED");
        assertThat(
                        LtIllegalGamblingProvider.operators(
                                "„Hillside (Sports) ENC” „Hillside (Gaming) ENC”"))
                .containsExactly("Hillside (Sports) ENC", "Hillside (Gaming) ENC");
        assertThat(LtIllegalGamblingProvider.operators("„TechSolutions Group N.V."))
                .containsExactly("TechSolutions Group N.V.");
        assertThat(LtIllegalGamblingProvider.operators("Nenurodomas")).isEmpty();
        assertThat(LtIllegalGamblingProvider.key("„Bittech B.V"))
                .isEqualTo(LtIllegalGamblingProvider.key("Bittech B.V."));
    }

    @Test
    void shouldReadBothDatesWhenRulingNamesTwo() {
        assertThat(
                        LtIllegalGamblingProvider.rulingDates(
                                "Regionų administracinio teismo 2026 m. kovo 27 d. ir 2026 m. kovo"
                                        + " 31 d. nutartis administracinėje byloje Nr."
                                        + " eI2-10809-438/2026"))
                .containsExactly(LocalDate.of(2026, 3, 27), LocalDate.of(2026, 3, 31));
        assertThat(
                        LtIllegalGamblingProvider.rulingDates(
                                "Vilniaus apygardos administracinio teismo 2022 m. rugpjūčio 10 d"
                                        + " nutartis"))
                .containsExactly(LocalDate.of(2022, 8, 10));
    }

    @Test
    void shouldFailWhenPageHasNoRows() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "<html><table><tr><td>Nr.</td></tr></table></html>"
                                                .getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("No numbered rows");
    }
}
