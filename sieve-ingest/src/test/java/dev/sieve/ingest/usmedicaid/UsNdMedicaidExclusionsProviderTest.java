package dev.sieve.ingest.usmedicaid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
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

class UsNdMedicaidExclusionsProviderTest {

    private static final UsNdMedicaidExclusionsProvider PROVIDER =
            new UsNdMedicaidExclusionsProvider(
                    URI.create("http://localhost/list.xlsx"), HttpClient.newHttpClient());

    // The title, header and ten rows of the real workbook (read 2026-12-20), copied into a small
    // workbook with the same date cells; the street address and ZIP columns are left empty.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UsNdMedicaidExclusionsProviderTest.class.getResourceAsStream(
                        "/us_nd_medicaid_sample.xlsx")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadPeopleAndBusinesses() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Debhanna Aaker",
                        "George Abdilnour",
                        "Christopher Adams",
                        "Rebecca Anderson",
                        "Blessed Comfort Home Care LLC",
                        "Melissa Doppler",
                        "Bethany Glick",
                        "Grace Hornbaker",
                        "Alyssa Payer",
                        "UMA Home Health Care Systems, LLC");
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all)
                .filteredOn(e -> e.entityType() == EntityType.ENTITY)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Blessed Comfort Home Care LLC", "UMA Home Health Care Systems, LLC");
    }

    @Test
    void shouldMapPerson() throws Exception {
        SanctionedEntity e = sample().get(1);
        assertThat(e.id()).startsWith("us-nd-med-");
        assertThat(e.listSource()).isEqualTo(ListSource.US_ND_MEDICAID_EXCLUSIONS);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().givenName()).isEqualTo("George");
        assertThat(e.primaryName().familyName()).isEqualTo("Abdilnour");
        assertThat(e.identifiers())
                .extracting(Identifier::value)
                .containsExactly("R35497", "L10270");
        assertThat(e.addresses()).hasSize(1);
        assertThat(e.addresses().get(0).street()).isNull();
        assertThat(e.addresses().get(0).fullAddress()).isEqualTo("Cando, ND");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2014-09-18T00:00:00Z"));
        assertThat(e.remarks())
                .isEqualTo(
                        "Excluded by North Dakota Medicaid from 2014-09-18; reason: Reciprocal to"
                                + " OIG Exclusion; provider type: Registered Nurse");
        assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
    }

    @Test
    void shouldReadNpiAndSkipNotApplicable() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all.get(0).identifiers()).isEmpty();
        assertThat(all.get(2).identifiers())
                .extracting(Identifier::value)
                .containsExactly("1447411459", "47069 (KY)");
    }

    @Test
    void shouldTurnBracketedNamesIntoAliases() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all.get(3).aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Rebecca Fruge");
        assertThat(all.get(5).aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Missy Doppler");
        assertThat(all.get(7).aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Grace Kuznia");
        assertThat(all.get(8).aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Alyssa Decoteau", "Alyssa Martinez");
    }

    @Test
    void shouldFailWhenNotAWorkbook() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "not a workbook".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
