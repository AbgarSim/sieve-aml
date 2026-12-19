package dev.sieve.ingest.usmedicaid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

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

class UsWaMedicaidTerminationsProviderTest {

    private static final UsWaMedicaidTerminationsProvider PROVIDER =
            new UsWaMedicaidTerminationsProvider(
                    URI.create("http://localhost/list.xlsx"), HttpClient.newHttpClient());

    // The title rows, the header and nine rows of the real workbook (read 2026-12-19), copied
    // into a small workbook with the same date cells.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UsWaMedicaidTerminationsProviderTest.class.getResourceAsStream(
                        "/us_wa_medicaid_sample.xlsx")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldSplitEveryNameLineIntoItsOwnRecord() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Accurate Dentures NW",
                        "Omni Dental and Denture",
                        "Svetlana L. Hinkle",
                        "Brandon Adams",
                        "John Compagno",
                        "West Coast Pathology Labs",
                        "Emerald Medical Services LLC",
                        "Lakeshore Pharmacy",
                        "Larry Lee Jr.",
                        "Michael Mann",
                        "Wheelchairs Plus",
                        "Thomas J. Osten",
                        "Prost Data Inc");
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all.stream().filter(e -> e.entityType() == EntityType.INDIVIDUAL)).hasSize(6);
    }

    @Test
    void shouldShareNumbersAndNameTheOthers() throws Exception {
        SanctionedEntity e = sample().get(2);
        assertThat(e.id()).startsWith("us-wa-med-");
        assertThat(e.listSource()).isEqualTo(ListSource.US_WA_MEDICAID_TERMINATIONS);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().familyName()).isEqualTo("Hinkle");
        assertThat(e.identifiers())
                .extracting(Identifier::value)
                .containsExactly("DN60406207", "1093130247", "1033875703");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2023-09-21T00:00:00Z"));
        assertThat(e.remarks())
                .isEqualTo(
                        "Terminated or excluded by Washington HCA on 2023-09-21; action:"
                                + " Terminate Medicaid Authority; listed together with Accurate"
                                + " Dentures NW, Omni Dental and Denture");
        assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
    }

    @Test
    void shouldReadProviderOneNumberAndSkipPlaceholderLicences() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all.get(7).identifiers())
                .extracting(Identifier::value, Identifier::remarks)
                .containsExactly(
                        tuple("CF00058547", "Washington licence"),
                        tuple("1079287", "Washington ProviderOne id"));
        assertThat(all.get(6).identifiers())
                .extracting(Identifier::value)
                .containsExactly("1578584306");
        assertThat(all.get(12).identifiers())
                .extracting(Identifier::value)
                .containsExactly("1760461909");
    }

    @Test
    void shouldDropCredentials() {
        assertThat(UsWaMedicaidTerminationsProvider.parse("Osten, Thomas J. D.O.").fullName())
                .isEqualTo("Thomas J. Osten");
        assertThat(UsWaMedicaidTerminationsProvider.parse("Miller, Scott C. PA-C").fullName())
                .isEqualTo("Scott C. Miller");
        assertThat(UsWaMedicaidTerminationsProvider.parse("Kimura, Irene K. MD/").fullName())
                .isEqualTo("Irene K. Kimura");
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
