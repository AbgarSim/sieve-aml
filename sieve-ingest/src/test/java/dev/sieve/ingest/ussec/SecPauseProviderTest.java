package dev.sieve.ingest.ussec;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.core.model.EntityLink;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.LinkKind;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class SecPauseProviderTest {

    @Test
    void shouldReadEveryRowWhenPageHasCategoryTableFirst() throws Exception {
        List<SanctionedEntity> entities = parse();

        assertThat(entities).hasSize(7);
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.listSource()).isEqualTo(ListSource.US_SEC_PAUSE);
                            assertThat(e.entityType()).isEqualTo(EntityType.ORGANIZATION);
                            assertThat(e.id()).startsWith("us-sec-pause-");
                            assertThat(e.topics()).containsExactly(RiskTopic.REGULATORY);
                            assertThat(e.links()).hasSize(1);
                        });
        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .doesNotContain("Unregistered Soliciting Entities", "Fictitious Regulators");
    }

    @Test
    void shouldLinkAlertPageAndKeepCategory() throws Exception {
        SanctionedEntity entity = byName("1st American Securities");

        assertThat(entity.links())
                .extracting(EntityLink::url, EntityLink::kind)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(
                                "https://www.sec.gov/enforcement-litigation/public-alerts-unregistered-soliciting-entities/1st-american-securities",
                                LinkKind.SOURCE_PAGE));
        assertThat(entity.remarks()).isEqualTo("PAUSE category: Unregistered Soliciting Entities");
        assertThat(byName("Anti Cyber Crime & Financial").remarks())
                .isEqualTo("PAUSE category: Fictitious Regulators");
    }

    @Test
    void shouldWarnThatMatchMayBeGenuineFirmWhenCategoryIsImpersonator() throws Exception {
        assertThat(byName("12 West Capital Management").remarks())
                .contains("Impersonators of Genuine Firms")
                .contains("a match may be the genuine firm");
    }

    @Test
    void shouldSplitAliasesWhenNameHasAkaOrSlash() throws Exception {
        assertThat(byName("Astride Capitals").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Astride Forex Trade");
        assertThat(byName("Hillton Stock Investment Limited").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Hillton Stocks Investments");
        assertThat(byName("Hillton Stock Investment Limited").remarks()).isNull();
        assertThat(byName("Athens Capital Management LLC").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Athens Investments");
        assertThat(byName("Bernstein, Whitman & Lloyds").aliases()).isEmpty();
    }

    @Test
    void shouldReadEachAlertOnceWhenPagesRepeatRows() throws Exception {
        String page = read();

        assertThat(SecPauseProvider.parse(List.of(page, page))).hasSize(7);
    }

    @Test
    void shouldSendDescriptiveUserAgentWithoutPersonalContact() {
        assertThat(SecPauseProvider.USER_AGENT).isEqualTo("sieve-aml/1.0 (+https://sieveaml.org)");
    }

    private static SanctionedEntity byName(String name) throws IOException {
        return parse().stream()
                .filter(e -> e.primaryName().fullName().equals(name))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No entity named " + name));
    }

    private static List<SanctionedEntity> parse() throws IOException {
        return SecPauseProvider.parse(List.of(read()));
    }

    private static String read() throws IOException {
        try (InputStream in =
                SecPauseProviderTest.class.getResourceAsStream("/us_sec_pause_sample.html")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
