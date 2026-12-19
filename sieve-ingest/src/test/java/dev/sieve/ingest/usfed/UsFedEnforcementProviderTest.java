package dev.sieve.ingest.usfed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class UsFedEnforcementProviderTest {

    private static final UsFedEnforcementProvider PROVIDER =
            new UsFedEnforcementProvider(
                    URI.create("http://localhost/actions.csv"), HttpClient.newHttpClient());

    // Fifteen rows of the real CSV (read 2026-12-19), byte order mark included.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UsFedEnforcementProviderTest.class.getResourceAsStream(
                        "/us_fed_enforcement_sample.csv")) {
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
    void shouldMakeOneRecordPerPersonAndOrganisation() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all).hasSize(23);
        assertThat(all.stream().filter(e -> e.entityType() == EntityType.INDIVIDUAL)).hasSize(11);
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
    }

    @Test
    void shouldMapPerson() throws Exception {
        SanctionedEntity e = named("Calvin W. Nelson, Jr.");
        assertThat(e.id()).startsWith("us-frb-");
        assertThat(e.listSource()).isEqualTo(ListSource.US_FED_ENFORCEMENT);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2026-12-07T00:00:00Z"));
        assertThat(e.remarks())
                .isEqualTo(
                        "2026-12-07: Prohibition from Banking (Frost Bank, San Antonio, Texas)."
                                + " https://www.federalreserve.gov/newsevents/pressreleases/"
                                + "enforcement20261211a.htm");
        assertThat(e.topics()).containsExactly(RiskTopic.REGULATORY);
    }

    @Test
    void shouldMakeAbsoluteLinks() throws Exception {
        assertThat(named("Kevin Kavanaugh").remarks())
                .contains("Prohibition from Banking and Civil Money Penalty")
                .endsWith(
                        "https://www.federalreserve.gov/newsevents/pressreleases/"
                                + "enforcement20261217a.htm");
        assertThat(named("National Mortgage Bank of Greece").remarks())
                .isEqualTo("1989-09-25: Civil Money Penalty $2,000,000");
    }

    @Test
    void shouldSplitSeveralOrganisations() throws Exception {
        SanctionedEntity nv = named("The Royal Bank of Scotland N.V.");
        assertThat(nv.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(nv.addresses().get(0).city()).isEqualTo("Amsterdam");
        assertThat(nv.addresses().get(0).fullAddress()).isEqualTo("Amsterdam, The Netherlands");
        assertThat(nv.remarks())
                .startsWith("2011-07-26: Cease and Desist Order (with The Royal Bank")
                .contains("terminated 2018-03-06");
        assertThat(named("The Royal Bank of Scotland N.V. Chicago Branch").addresses())
                .singleElement()
                .satisfies(a -> assertThat(a.stateOrProvince()).isEqualTo("Illinois"));
    }

    @Test
    void shouldKeepCommaInOrganisationName() {
        assertThat(
                        UsFedEnforcementProvider.organisations(
                                "American Express Company, New York, New York; American Express"
                                        + " Travel Related Services Company, Inc., New York, New"
                                        + " York"))
                .extracting(o -> o[0])
                .containsExactly(
                        "American Express Company",
                        "American Express Travel Related Services Company, Inc.");
    }

    @Test
    void shouldSplitOrganisationsJoinedByAndOrComma() {
        assertThat(
                        UsFedEnforcementProvider.organisations(
                                "Fieldpoint Private Holdings, Inc., Greenwich, Connecticut and"
                                        + " Fieldpoint Private Bank and Trust, Greenwich,"
                                        + " Connecticut"))
                .extracting(o -> o[0])
                .containsExactly(
                        "Fieldpoint Private Holdings, Inc.", "Fieldpoint Private Bank and Trust");
        assertThat(
                        UsFedEnforcementProvider.organisations(
                                "SNB Bancshares, Inc., Eufaula, Oklahoma, and Bank of Eufaula,"
                                        + " Eufaula, Oklahoma"))
                .extracting(o -> o[0])
                .containsExactly("SNB Bancshares, Inc.", "Bank of Eufaula");
        assertThat(
                        UsFedEnforcementProvider.organisations(
                                "Pedcor Financial, LLC, Carmel, Indiana, Pedcor Financial Bancorp,"
                                        + " Carmel, Indiana, Fidelity Federal Bancorp, Evansville,"
                                        + " Indiana"))
                .extracting(o -> o[0] + " / " + o[1])
                .containsExactly(
                        "Pedcor Financial, LLC / Carmel, Indiana",
                        "Pedcor Financial Bancorp / Carmel, Indiana",
                        "Fidelity Federal Bancorp / Evansville, Indiana");
    }

    @Test
    void shouldFailOnEmptyFile() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "Effective Date,Individual\n"
                                                .getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
