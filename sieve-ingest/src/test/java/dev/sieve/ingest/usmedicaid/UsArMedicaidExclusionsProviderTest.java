package dev.sieve.ingest.usmedicaid;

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
import java.util.List;
import org.junit.jupiter.api.Test;

class UsArMedicaidExclusionsProviderTest {

    private static final UsArMedicaidExclusionsProvider PROVIDER =
            new UsArMedicaidExclusionsProvider(
                    URI.create("http://localhost/download.csv"), HttpClient.newHttpClient());

    // Nineteen rows of the real CSV download (read 2026-12-19).
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UsArMedicaidExclusionsProviderTest.class.getResourceAsStream(
                        "/us_ar_medicaid_exclusions_sample.csv")) {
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
    void shouldMakeRecordsForPeopleAndFacilities() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all).hasSize(26);
        assertThat(all.stream().filter(e -> e.entityType() == EntityType.INDIVIDUAL)).hasSize(16);
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
    }

    @Test
    void shouldMapPerson() throws Exception {
        SanctionedEntity e = named("Everett E. Summerville");
        assertThat(e.id()).startsWith("us-ar-med-");
        assertThat(e.listSource()).isEqualTo(ListSource.US_AR_MEDICAID_EXCLUSIONS);
        assertThat(e.primaryName().familyName()).isEqualTo("Summerville");
        assertThat(e.primaryName().givenName()).isEqualTo("Everett E.");
        assertThat(e.addresses())
                .singleElement()
                .satisfies(
                        a -> {
                            assertThat(a.city()).isEqualTo("Sweet Home");
                            assertThat(a.postalCode()).isEqualTo("72164");
                            assertThat(a.country()).isEqualTo("US");
                        });
        assertThat(e.remarks())
                .isEqualTo(
                        "Excluding division: DCCECE\n"
                                + "Facility: Community Workers Organization Center");
        assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
    }

    @Test
    void shouldMapFacility() throws Exception {
        SanctionedEntity e = named("Community Workers Organization Center");
        assertThat(e.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(e.remarks()).contains("Excluded people listed with it: Everett E. Summerville");
        assertThat(named("A Touch of Grace").remarks()).isEmpty();
    }

    @Test
    void shouldCleanSpacingAndBlankState() throws Exception {
        SanctionedEntity e = named("Sharla Renea Christie");
        assertThat(e.addresses().get(0).stateOrProvince()).isNull();
        assertThat(named("Jonna Anne Butler").primaryName().givenName()).isEqualTo("Jonna Anne");
    }

    @Test
    void shouldMergeRepeatedPerson() throws Exception {
        SanctionedEntity e = named("Vanessa Brown");
        assertThat(e.remarks())
                .contains("Facility: Olivia's Senior Home Care llc; Olivias Senior Home Care LLC");
    }

    @Test
    void shouldSkipNamesWithoutLetters() throws Exception {
        String csv =
                "\"Division\",\"Facility Name\",\"Provider Name\",\"City\",\"State\",\"Zip\"\n"
                        + "\"OIG\",\"Example Care LLC\",\" , \",\"Conway\",\"AR\",\"72032\"\n";
        assertThat(PROVIDER.parseResponse(csv.getBytes(StandardCharsets.UTF_8)))
                .extracting(e -> e.primaryName().fullName())
                .containsExactly("Example Care LLC");
    }

    @Test
    void shouldFailOnEmptyFile() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "\"Division\",\"Facility Name\",\"Provider Name\"\n"
                                                .getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
