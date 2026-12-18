package dev.sieve.ingest.au;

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

class AuSanctionedSponsorsProviderTest {

    private static final AuSanctionedSponsorsProvider PROVIDER =
            new AuSanctionedSponsorsProvider(
                    URI.create("http://localhost/data"), HttpClient.newHttpClient());

    // Eight rows of the real register answer (read 2026-12-18), two of them for one sponsor.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                AuSanctionedSponsorsProviderTest.class.getResourceAsStream(
                        "/au_sanctioned_sponsors_sample.json")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    private static SanctionedEntity byId(String id) throws Exception {
        return sample().stream().filter(e -> e.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void shouldGroupRowsBySponsor() throws Exception {
        assertThat(sample()).hasSize(7);
        SanctionedEntity e = byId("au-sponsor-73168860437");
        assertThat(e.remarks().lines()).hasSize(2);
    }

    @Test
    void shouldMapSponsor() throws Exception {
        SanctionedEntity e = byId("au-sponsor-66126049821");
        assertThat(e.listSource()).isEqualTo(ListSource.AU_SANCTIONED_SPONSORS);
        assertThat(e.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(e.primaryName().fullName()).isEqualTo("Western Institute Of Technology Pty Ltd");
        assertThat(e.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Western Institute Of Technology");
        assertThat(e.identifiers().get(0).type()).isEqualTo(IdentifierType.REGISTRATION_NUMBER);
        assertThat(e.identifiers().get(0).value()).isEqualTo("66126049821");
        assertThat(e.addresses().get(0).country()).isEqualTo("AU");
        assertThat(e.addresses().get(0).postalCode()).isEqualTo("3205");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2015-03-27T00:00:00Z"));
        assertThat(e.remarks())
                .contains("Sanction bar and infringement notice")
                .contains("$10,200.00 (paid)")
                .doesNotContain("<img");
        assertThat(e.topics()).containsExactly(RiskTopic.REGULATORY);
    }

    @Test
    void shouldDropReviewMarker() throws Exception {
        SanctionedEntity e = byId("au-sponsor-52169311059");
        assertThat(e.primaryName().fullName()).isEqualTo("Stay Real Enterprises Pty Ltd");
        assertThat(e.remarks()).contains("Administrative Review Tribunal review pending");
    }

    @Test
    void shouldFailOnEmptyAnswer() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "{\"d\":{\"data\":[]}}".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
