package dev.sieve.ingest.usmedicaid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class UsScMedicaidExclusionsProviderTest {

    private static final UsScMedicaidExclusionsProvider PROVIDER =
            new UsScMedicaidExclusionsProvider(
                    URI.create("http://localhost/fraud"), HttpClient.newHttpClient());

    // The update line, title, header and fourteen rows of the real workbook (read 2026-12-20),
    // copied into a small workbook with the same date cells; the ZIP column is left empty.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UsScMedicaidExclusionsProviderTest.class.getResourceAsStream(
                        "/us_sc_medicaid_sample.xlsx")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadProvidersAndJoinProviderTypes() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "A Better Choice LLC",
                        "Abililife",
                        "Jessica Absher",
                        "Accident, Injury, and Rehabilitation Center, P. C.",
                        "Thomas J. Alessi Jr.",
                        "Lisa Barnes",
                        "Stamatina Bourret",
                        "John Newton Cagle III",
                        "Comfortland International, LLC",
                        "C. Wayne Fisgus",
                        "Kenneth Leon Martin");
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all.get(3).entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(all.get(3).remarks())
                .endsWith(
                        "provider type: Durable Medical Equipment BUS, Chiropractic Group -"
                                + " Chiropractic, Chiropractor, Physician Group - Family Practice,"
                                + " Physicial Therapy Group");
        assertThat(all.stream().filter(e -> e.entityType() == EntityType.INDIVIDUAL)).hasSize(7);
    }

    @Test
    void shouldMapPersonWithSuffix() throws Exception {
        SanctionedEntity e = sample().get(7);
        assertThat(e.id()).startsWith("us-sc-med-");
        assertThat(e.listSource()).isEqualTo(ListSource.US_SC_MEDICAID_EXCLUSIONS);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().givenName()).isEqualTo("John Newton");
        assertThat(e.primaryName().familyName()).isEqualTo("Cagle");
        assertThat(e.primaryName().title()).isEqualTo("III");
        assertThat(e.identifiers()).extracting(Identifier::value).containsExactly("1417047499");
        assertThat(e.addresses().get(0).fullAddress()).isEqualTo("Mount Pleasant, SC");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2011-01-15T00:00:00Z"));
        assertThat(e.remarks())
                .isEqualTo(
                        "Terminated for Cause by South Carolina Medicaid (SCDHHS) from 2011-01-15;"
                                + " provider type: Ind-Lic HC Serv Prov - Dentist");
        assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
    }

    @Test
    void shouldDropCredentialAndKeepAliases() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all.get(9).primaryName().givenName()).isEqualTo("C. Wayne");
        assertThat(all.get(5).aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Lisa F. Browning");
        assertThat(all.get(6).aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Nina Bourret");
        assertThat(all.get(8).aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Comfortland Medical Inc.");
        SanctionedEntity martin = all.get(10);
        assertThat(martin.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(martin.aliases())
                .extracting(NameInfo::fullName, NameInfo::nameType)
                .containsExactly(
                        tuple(
                                "Full Circle Counseling Services and Consultation, LLC",
                                NameType.AKA));
        assertThat(martin.identifiers())
                .extracting(Identifier::value)
                .containsExactly("1093899007", "1417341611");
    }

    @Test
    void shouldSkipNotFoundNpi() throws Exception {
        assertThat(sample().get(2).identifiers()).isEmpty();
    }

    @Test
    void shouldFindTheSanctionedListLink() {
        String html =
                "<a href=\"/sites/dhhs/files/report.pdf\">Report</a>"
                        + "<a href=\"https://www.scdhhs.gov/sites/dhhs/files/11%2030%202026%20%20SC"
                        + "%20Medicaid%20Sanctioned%20Individual.xlsx\" target=\"_blank\">List</a>";
        assertThat(UsScMedicaidExclusionsProvider.listLink(html))
                .isEqualTo(
                        "https://www.scdhhs.gov/sites/dhhs/files/11%2030%202026%20%20SC%20Medicaid"
                                + "%20Sanctioned%20Individual.xlsx");
        assertThat(UsScMedicaidExclusionsProvider.listLink("<p>nothing</p>")).isNull();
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
