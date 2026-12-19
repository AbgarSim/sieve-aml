package dev.sieve.ingest.usocc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.IdentifierType;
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

class UsOccEnforcementProviderTest {

    private static final UsOccEnforcementProvider PROVIDER =
            new UsOccEnforcementProvider(
                    URI.create("http://localhost/export"), HttpClient.newHttpClient());

    // Eleven actions of the real JSON export (read 2026-12-19), three of them against one bank.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UsOccEnforcementProviderTest.class.getResourceAsStream(
                        "/us_occ_enforcement_sample.json")) {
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
    void shouldGroupActionsBySubject() throws Exception {
        assertThat(sample())
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Tracy Rethwisch",
                        "William R. Blanton",
                        "Larry Brown Jr.",
                        "Donald McKinney",
                        "DocX, LLC",
                        "1st National Bank",
                        "American Express Bank, FSB",
                        "Advanta National Bank",
                        "ServiceLink Holdings, LLC");
    }

    @Test
    void shouldMapPersonWithProhibitionOrder() throws Exception {
        SanctionedEntity e = named("Tracy Rethwisch");
        assertThat(e.id()).startsWith("us-occ-").hasSize("us-occ-".length() + 12);
        assertThat(e.listSource()).isEqualTo(ListSource.US_OCC_ENFORCEMENT);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().givenName()).isEqualTo("Tracy");
        assertThat(e.primaryName().familyName()).isEqualTo("Rethwisch");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2021-08-25T00:00:00Z"));
        assertThat(e.addresses())
                .singleElement()
                .satisfies(
                        a -> {
                            assertThat(a.city()).isEqualTo("Baxter");
                            assertThat(a.stateOrProvince()).isEqualTo("MN");
                            assertThat(a.country()).isEqualTo("US");
                        });
        assertThat(e.remarks())
                .contains("2021-08-25: Prohibition/Removal Orders")
                .contains("American National Bank of Minnesota")
                .contains("docket AA-CE-2021-16")
                .contains("document 2021-033")
                .contains("Breach of Fiduciary Duty");
        assertThat(e.topics()).containsExactly(RiskTopic.REGULATORY);
    }

    @Test
    void shouldKeepPenaltyAndTermination() throws Exception {
        SanctionedEntity e = named("William R. Blanton");
        assertThat(e.remarks())
                .contains("Civil Money Penalty (CMP)")
                .contains("penalty $10,000.00")
                .contains("terminated 2019-03-11");
        assertThat(named("Donald McKinney").remarks())
                .contains("affiliated with ANLC (subsidiary of American National Bank)")
                .doesNotContain("terminated");
    }

    @Test
    void shouldPutSuffixAfterFamilyName() {
        NameInfo name = UsOccEnforcementProvider.personName("Brown, Jr., Larry");
        assertThat(name.fullName()).isEqualTo("Larry Brown Jr.");
        assertThat(name.givenName()).isEqualTo("Larry");
        assertThat(name.familyName()).isEqualTo("Brown");
    }

    @Test
    void shouldMergeActionsAgainstOneBank() throws Exception {
        SanctionedEntity e = named("Advanta National Bank");
        assertThat(e.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(e.identifiers())
                .singleElement()
                .satisfies(
                        i -> {
                            assertThat(i.type()).isEqualTo(IdentifierType.REGISTRATION_NUMBER);
                            assertThat(i.value()).isEqualTo("15033");
                        });
        assertThat(e.remarks().lines()).hasSize(3);
        assertThat(e.remarks().lines().findFirst())
                .hasValue("2001-02-28: Formal Agreement, document 2001-128, terminated 2007-05-03");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2000-05-31T00:00:00Z"));
    }

    @Test
    void shouldReadCompanyWithoutBank() throws Exception {
        SanctionedEntity e = named("ServiceLink Holdings, LLC");
        assertThat(e.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(e.addresses()).isEmpty();
        assertThat(e.identifiers()).isEmpty();
    }

    @Test
    void shouldKeepIdsStableAcrossReads() throws Exception {
        assertThat(sample())
                .extracting(SanctionedEntity::id)
                .doesNotHaveDuplicates()
                .containsExactlyElementsOf(sample().stream().map(SanctionedEntity::id).toList());
    }

    @Test
    void shouldFailOnEmptyExport() {
        assertThatThrownBy(() -> PROVIDER.parseResponse("[]".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
