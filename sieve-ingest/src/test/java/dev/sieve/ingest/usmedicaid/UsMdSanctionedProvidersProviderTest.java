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
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class UsMdSanctionedProvidersProviderTest {

    private static final UsMdSanctionedProvidersProvider PROVIDER =
            new UsMdSanctionedProvidersProvider(
                    URI.create("http://localhost/list.xlsx"), HttpClient.newHttpClient());

    // Nine rows of the real workbook (read 2026-12-19), copied into a small workbook with the
    // same header and date cells.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UsMdSanctionedProvidersProviderTest.class.getResourceAsStream(
                        "/us_md_sanctioned_sample.xlsx")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadEveryRow() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all).hasSize(9);
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all.stream().filter(e -> e.entityType() == EntityType.ENTITY))
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "A & A Medical Supply Company",
                        "A&E Home Care I, II",
                        "Able Hands Health Care Services");
    }

    @Test
    void shouldMapPerson() throws Exception {
        SanctionedEntity e = sample().get(2);
        assertThat(e.id()).startsWith("us-md-med-");
        assertThat(e.listSource()).isEqualTo(ListSource.US_MD_SANCTIONED_PROVIDERS);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().fullName()).isEqualTo("Shastine Abate");
        assertThat(e.primaryName().familyName()).isEqualTo("Abate");
        assertThat(e.identifiers())
                .extracting(i -> i.value())
                .containsExactly("1922199405", "D50296");
        assertThat(e.addresses())
                .singleElement()
                .satisfies(
                        a ->
                                assertThat(a.fullAddress())
                                        .isEqualTo(
                                                "7004 Security Blvd, 101, Windsor Mill, MD 21209"));
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2019-12-31T00:00:00Z"));
        assertThat(e.remarks())
                .isEqualTo(
                        "Sanctioned by Maryland Medicaid on 2019-12-31; sanction type: LB; entity"
                                + " type or profession: MD");
        assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
    }

    @Test
    void shouldLeaveOutEmptyAddress() throws Exception {
        SanctionedEntity e = sample().get(5);
        assertThat(e.primaryName().fullName()).isEqualTo("Abeyinka Daniel Abegunde");
        assertThat(e.addresses()).isEmpty();
    }

    @Test
    void shouldFailOnOtherFile() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "not a workbook".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
