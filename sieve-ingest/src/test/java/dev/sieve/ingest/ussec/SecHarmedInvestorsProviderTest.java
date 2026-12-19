package dev.sieve.ingest.ussec;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.core.model.EntityLink;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class SecHarmedInvestorsProviderTest {

    @Test
    void shouldReadCasesAndRelatedMattersUnderSearchCases() throws Exception {
        List<SecHarmedInvestorsProvider.Case> cases = SecHarmedInvestorsProvider.cases(read());

        assertThat(cases).hasSize(30);
        assertThat(cases.get(0).caption())
                .isEqualTo("7S Oil and Gas, LLC and William Alexander Sewell");
        assertThat(cases.get(0).url())
                .isEqualTo(
                        "https://www.sec.gov/enforcement-litigation/distributions-harmed-investors/sec-v-7s-oil-gas-llc-et-al-case-no-17-cv-22914-uu-sd-fla");
        assertThat(cases)
                .extracting(SecHarmedInvestorsProvider.Case::caption)
                .doesNotContain("Investor Bulletin: How Harmed Investors May Recover Money");
        SecHarmedInvestorsProvider.Case mckinnies = caseNamed(cases, "Mark McKinnies");
        assertThat(mckinnies.parentCaption()).isEqualTo("Advanced Emissions Solutions, Inc.");
        assertThat(mckinnies.url())
                .endsWith("advanced-emissions-systems-inc-admin-proc-file-no-3-17892");
        assertThat(
                        caseNamed(
                                        cases,
                                        "Northern Trust Hedge Fund Services LLC, Northern Trust Global"
                                                + " Fund Services Cayman Limited")
                                .url())
                .isEqualTo(
                        "https://www.sec.gov/divisions/enforce/claims/northern-trust-hedge-fund-services.htm");
    }

    @Test
    void shouldReturnOneEntityPerPartyWithCaseLinks() throws Exception {
        List<SanctionedEntity> entities = parse();

        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.listSource())
                                    .isEqualTo(ListSource.US_SEC_HARMED_INVESTORS);
                            assertThat(e.id()).startsWith("us-sec-hi-");
                            assertThat(e.topics()).containsExactly(RiskTopic.REGULATORY);
                            assertThat(e.links()).isNotEmpty();
                            assertThat(e.remarks()).startsWith("Case: ");
                        });
        SanctionedEntity sewell = byName(entities, "William Alexander Sewell");
        assertThat(sewell.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(sewell.remarks())
                .isEqualTo("Case: 7S Oil and Gas, LLC and William Alexander Sewell");
        assertThat(sewell.links())
                .extracting(EntityLink::title)
                .containsExactly("7S Oil and Gas, LLC and William Alexander Sewell");
        assertThat(byName(entities, "7S Oil and Gas, LLC").entityType())
                .isEqualTo(EntityType.ORGANIZATION);
    }

    @Test
    void shouldSplitPartiesWhenItemHasTwoLinks() throws Exception {
        List<SanctionedEntity> entities = parse();

        assertThat(byName(entities, "Angelo Haligiannis").entityType())
                .isEqualTo(EntityType.INDIVIDUAL);
        assertThat(byName(entities, "Sterling Watters Capital Management, Inc.").entityType())
                .isEqualTo(EntityType.ORGANIZATION);
        assertThat(byName(entities, "Securities America Advisors, Inc.")).isNotNull();
    }

    @Test
    void shouldMarkRelatedMattersAndKeepAliases() throws Exception {
        List<SanctionedEntity> entities = parse();

        assertThat(byName(entities, "Cory D. Williams").remarks())
                .isEqualTo(
                        "Case: - Cory D. Williams (related to Signator Investors, Inc. and Gregory"
                                + " J. Mitchell)");
        assertThat(byName(entities, "Blockchain Credit Partners").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("DeFi Money Market");
        assertThat(byName(entities, "Khaled Bassily").entityType())
                .isEqualTo(EntityType.INDIVIDUAL);
        assertThat(byName(entities, "Moore Stephens Wurth Frazer & Torbet LLP").entityType())
                .isEqualTo(EntityType.ORGANIZATION);
    }

    private static SecHarmedInvestorsProvider.Case caseNamed(
            List<SecHarmedInvestorsProvider.Case> cases, String caption) {
        return cases.stream()
                .filter(c -> c.caption().equals(caption))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No case " + caption));
    }

    private static SanctionedEntity byName(List<SanctionedEntity> entities, String name) {
        return entities.stream()
                .filter(e -> e.primaryName().fullName().equals(name))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No entity named " + name));
    }

    private static List<SanctionedEntity> parse() throws IOException {
        return SecHarmedInvestorsProvider.parse(read());
    }

    private static String read() throws IOException {
        try (InputStream in =
                SecHarmedInvestorsProviderTest.class.getResourceAsStream(
                        "/us_sec_harmed_investors_sample.html")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
