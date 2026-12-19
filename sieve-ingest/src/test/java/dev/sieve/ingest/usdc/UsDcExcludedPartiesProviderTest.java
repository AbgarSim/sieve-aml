package dev.sieve.ingest.usdc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
import dev.sieve.core.model.EntityType;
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

class UsDcExcludedPartiesProviderTest {

    private static final UsDcExcludedPartiesProvider PROVIDER =
            new UsDcExcludedPartiesProvider(
                    URI.create("http://localhost/excluded-parties-list"),
                    HttpClient.newHttpClient());

    // The list part of the real OCP page (read 2026-12-19) with three current individuals, four
    // current companies and two rows of each past table; individuals' street addresses are cut
    // to city, state and ZIP.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UsDcExcludedPartiesProviderTest.class.getResourceAsStream(
                        "/us_dc_exclusions_sample.html")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadCurrentTablesAndSkipPastListWhenPageHasBoth() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Robert Terrell",
                        "Alfonzo Duckett",
                        "Rosa I. Williams",
                        "District Logistics, LLC",
                        "Light Weight Technologies, LWT LLC",
                        "IJS Limited, LLC dba EJ’s Pest Control",
                        "Heaven Bound Cremation Services, LLC");
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all).allSatisfy(e -> assertThat(e.id()).startsWith("us-dc-ocp-"));
        assertThat(all.subList(0, 3))
                .allSatisfy(e -> assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL));
        assertThat(all.subList(3, 7))
                .allSatisfy(e -> assertThat(e.entityType()).isEqualTo(EntityType.ENTITY));
    }

    @Test
    void shouldMapCompanyWhenRowIsComplete() throws Exception {
        SanctionedEntity e = sample().get(3);
        assertThat(e.listSource()).isEqualTo(ListSource.US_DC_EXCLUDED_PARTIES);
        assertThat(e.addresses())
                .extracting(Address::fullAddress)
                .containsExactly("2585 Rhode Island Ave., NE, Washington, DC 20018");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2026-05-08T00:00:00Z"));
        assertThat(e.remarks())
                .isEqualTo(
                        "Excluded from District of Columbia contracts from 2026-05-08 until"
                                + " 2031-05-07; action by OCP; reason: Indictment under 18 U.S.C."
                                + " § 1343 and 18 U.S.C. § 1957");
        assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
        assertThat(e.programs()).extracting(p -> p.code()).containsExactly("US-DC-EPL");
    }

    @Test
    void shouldReadFirstDateWhenCellHoldsTwo() {
        assertThat(UsDcExcludedPartiesProvider.date("May 28, 2009 and June 14, 2010"))
                .isEqualTo(LocalDate.of(2009, 5, 28));
        assertThat(UsDcExcludedPartiesProvider.date("n/a")).isNull();
    }

    @Test
    void shouldFailWhenPageHasNoCurrentTable() {
        byte[] page =
                "<html><body><p>Page not found</p></body></html>".getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> PROVIDER.parseResponse(page))
                .isInstanceOf(ListIngestionException.class);
    }
}
