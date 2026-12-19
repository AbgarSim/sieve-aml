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

class UsMoMedicaidSanctionsProviderTest {

    private static final UsMoMedicaidSanctionsProvider PROVIDER =
            new UsMoMedicaidSanctionsProvider(
                    URI.create("http://localhost/page/"), HttpClient.newHttpClient());

    // The title row, the header and ten rows of the real workbook (read 2026-12-19), copied into a
    // small workbook with the same date cells (one termination date is text, as in the list).
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UsMoMedicaidSanctionsProviderTest.class.getResourceAsStream(
                        "/us_mo_medicaid_sample.xlsx")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadProvidersAndJoinSpecialties() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "ABBEY WOODS CENTER FOR REHABILITATION",
                        "ABSOLUTE QUALITY HOME CARE LLC",
                        "ACCURA MEDICAL LAB",
                        "MICHAEL L ADIX",
                        "THOMAS H ALMS JR",
                        "BERTHELOT COUNSELING CO",
                        "HENRY F. STEELE III",
                        "THOMAS K KIRISITS DPM PC",
                        "JOHN D. URE");
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all.get(1).remarks()).endsWith("provider type: 26-CDS, 27-REASSESS");
        assertThat(all.stream().filter(e -> e.entityType() == EntityType.INDIVIDUAL)).hasSize(4);
    }

    @Test
    void shouldMapPerson() throws Exception {
        SanctionedEntity e = sample().get(3);
        assertThat(e.id()).startsWith("us-mo-med-");
        assertThat(e.listSource()).isEqualTo(ListSource.US_MO_MEDICAID_SANCTIONS);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().familyName()).isEqualTo("ADIX");
        assertThat(e.identifiers())
                .extracting(Identifier::value)
                .containsExactly("1790709111", "2011040029");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2024-06-09T00:00:00Z"));
        assertThat(e.remarks())
                .isEqualTo(
                        "Terminated by Missouri Medicaid (MMAC) from 2024-06-09; reason: FRAUD;"
                                + " provider type: 24-PHYSICIAN");
        assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
    }

    @Test
    void shouldReadTextDateAndSkipNotApplicableLicence() throws Exception {
        SanctionedEntity e = sample().get(2);
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2019-02-28T00:00:00Z"));
        assertThat(e.identifiers()).extracting(Identifier::value).containsExactly("1831222595");
    }

    @Test
    void shouldFindTheSanctionListLink() {
        String html =
                "<a href=\"/wp-content/uploads/report.pdf\">Report</a>"
                        + "<a href=\"https://example.org/wp-content/uploads/MMAC-Sanction-List-2026-10-31.xlsx\">List</a>";
        assertThat(UsMoMedicaidSanctionsProvider.listLink(html))
                .isEqualTo(
                        "https://example.org/wp-content/uploads/MMAC-Sanction-List-2026-10-31.xlsx");
        assertThat(UsMoMedicaidSanctionsProvider.listLink("<p>nothing</p>")).isNull();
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
