package dev.sieve.ingest.eu;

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

class EuEdesProviderTest {

    private static final EuEdesProvider PROVIDER =
            new EuEdesProvider(URI.create("http://localhost/cases"), HttpClient.newHttpClient());

    // The whole answer of the EDES cases endpoint (read 2026-12-20): five published cases.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                EuEdesProviderTest.class.getResourceAsStream("/eu_edes_sample.json")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadEveryCaseWhenTheAnswerStartsWithTheGuardLine() throws Exception {
        assertThat(sample())
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "AFRICAN DEVELOPMENT SOLUTIONS (ADESO) ASSOCIATION",
                        "UNIONE ITALIANA VINI SERVIZI SOCIETA COOPERATIVA",
                        "EY ADVISORY SPA",
                        "TRADE AND SERVICES COMPANY KONGRESE N SERVISEN CENTAR DOOEL SKOPJE",
                        "HAMASHA AHMED MUSTAPHA HASAN AHMAD");
        assertThat(sample()).allSatisfy(e -> assertThat(e.id()).startsWith("eu-edes-"));
    }

    @Test
    void shouldMapTheCaseWhenItIsAnExclusion() throws Exception {
        SanctionedEntity e = sample().get(0);

        assertThat(e.listSource()).isEqualTo(ListSource.EU_EDES);
        assertThat(e.entityType()).isEqualTo(EntityType.ORGANIZATION);
        assertThat(e.addresses().get(0).country()).isEqualTo("KE");
        assertThat(e.addresses().get(0).fullAddress())
                .isEqualTo("OLE NGURONE ROAD LAVINGTON 00400 NAIROBI");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2025-10-06T22:00:00Z"));
        assertThat(e.remarks())
                .contains("Measure: EXCLUSION")
                .contains("Period: 2025-10-07 to 2028-10-06")
                .contains("There is no final judgment or final administrative decision.");
        assertThat(e.listingReasons())
                .containsExactly("Exclusion Art. 138(1)(c) FR - grave professional misconduct");
        assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
    }

    @Test
    void shouldTypeAPersonWhenTheNameHasTwoPartsAndNoCompanyForm() throws Exception {
        assertThat(sample().get(4).entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(sample().get(2).entityType()).isEqualTo(EntityType.ORGANIZATION);
    }

    @Test
    void shouldKeepIdsWhenReadTwice() throws Exception {
        assertThat(sample())
                .extracting(SanctionedEntity::id)
                .isEqualTo(sample().stream().map(SanctionedEntity::id).toList());
    }

    @Test
    void shouldFailWhenTheAnswerHasNoCases() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "{\"content\":[]}".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
