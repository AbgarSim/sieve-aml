package dev.sieve.ingest.usmedicaid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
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

class UsKyMedicaidTerminationsProviderTest {

    private static final UsKyMedicaidTerminationsProvider PROVIDER =
            new UsKyMedicaidTerminationsProvider(
                    URI.create("http://localhost/list.xlsx"), HttpClient.newHttpClient());

    // The title row, the header and ten rows of the real workbook (read 2026-12-19), copied into a
    // small workbook with the same date cells.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UsKyMedicaidTerminationsProviderTest.class.getResourceAsStream(
                        "/us_ky_medicaid_sample.xlsx")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadEveryRowAfterTheTitleBlock() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all).hasSize(10);
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all.stream().filter(e -> e.entityType() == EntityType.INDIVIDUAL))
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Christopher Adams", "Atley D. Adkins", "Gregory Babigian", "Sharen Baker");
    }

    @Test
    void shouldMapPractice() throws Exception {
        SanctionedEntity e = sample().get(0);
        assertThat(e.id()).startsWith("us-ky-med-");
        assertThat(e.listSource()).isEqualTo(ListSource.US_KY_MEDICAID_TERMINATIONS);
        assertThat(e.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(e.primaryName().fullName()).isEqualTo("Active Life ADHC LLC");
        assertThat(e.identifiers())
                .extracting(Identifier::value)
                .containsExactly("1225810707", "750210");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2026-03-31T00:00:00Z"));
        assertThat(e.remarks())
                .isEqualTo(
                        "Terminated or excluded by Kentucky Medicaid from 2026-03-31; reason:"
                                + " Violation of KMAP Policy");
        assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
    }

    @Test
    void shouldDropCredentialFromSurname() throws Exception {
        SanctionedEntity e = sample().get(3);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().givenName()).isEqualTo("Atley D.");
        assertThat(e.primaryName().familyName()).isEqualTo("Adkins");
        assertThat(UsKyMedicaidTerminationsProvider.withoutCredential("Abad MD")).isEqualTo("Abad");
        assertThat(UsKyMedicaidTerminationsProvider.withoutCredential("Baker, CRNA"))
                .isEqualTo("Baker");
        assertThat(UsKyMedicaidTerminationsProvider.withoutCredential("Anna")).isEqualTo("Anna");
    }

    @Test
    void shouldTreatNotApplicableAsMissing() throws Exception {
        SanctionedEntity e = sample().get(5);
        assertThat(e.primaryName().fullName()).isEqualTo("Arrow-Med Ambulance");
        assertThat(e.identifiers()).isEmpty();
        assertThat(e.remarks())
                .isEqualTo("Terminated or excluded by Kentucky Medicaid from 2018-07-31");
        SanctionedEntity undated = sample().get(8);
        assertThat(undated.primaryName().fullName()).isEqualTo("Steven Marcum PT, LLC");
        assertThat(undated.listedDate()).isNull();
    }

    @Test
    void shouldFailWhenHeaderIsMissing() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "not a workbook".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
