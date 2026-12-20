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
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class UsKsMedicaidTerminationsProviderTest {

    private static final UsKsMedicaidTerminationsProvider PROVIDER =
            new UsKsMedicaidTerminationsProvider(
                    URI.create("http://localhost/termination.xlsx"), HttpClient.newHttpClient());

    // The revision row, the header and eight of the 216 rows of KDHE's workbook as read on
    // 2026-12-20, copied into a small workbook with the termination dates as date cells.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UsKsMedicaidTerminationsProviderTest.class.getResourceAsStream(
                        "/us_ks_medicaid_sample.xlsx")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadPeopleBusinessesAndTheirDbaWhenWorkbookIsParsed() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Mary Holloway",
                        "Ability Resources",
                        "Center for Independent Living SWK",
                        "Dana M. Opfer",
                        "Southwest Hearing & Balance, Inc.",
                        "Otolaryngolocy of Joplin,Inc.",
                        "Julie-Renee Burris",
                        "ASAP Expert Counseling, LLC",
                        "Carepoint Medical",
                        "Kohlls Pharmacy and Homecare Inc",
                        "Seth David Patterson");
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all)
                .allSatisfy(
                        e -> {
                            assertThat(e.listSource())
                                    .isEqualTo(ListSource.US_KS_MEDICAID_TERMINATIONS);
                            assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
                            assertThat(e.id()).startsWith("us-ks-med-");
                        });
    }

    @Test
    void shouldMapPersonWithSeveralNumbersWhenListed() throws Exception {
        SanctionedEntity e = sample().get(0);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().givenName()).isEqualTo("Mary");
        assertThat(e.primaryName().familyName()).isEqualTo("Holloway");
        assertThat(e.identifiers())
                .extracting(Identifier::value)
                .containsExactly("200420880A", "200420880B", "1104034701", "1558536714");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2010-09-30T00:00:00Z"));
        assertThat(e.remarks())
                .isEqualTo(
                        "Terminated from Kansas Medicaid (KMAP) from 2010-09-30; reason:"
                                + " Non-compliance with provider agreement.; provider type: HCBS,"
                                + " TCM; doing business as: Ability Resources");
        SanctionedEntity business = sample().get(1);
        assertThat(business.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(business.remarks()).endsWith("; business of: Mary Holloway");
    }

    @Test
    void shouldTreatBusinessInNameColumnAsEntityWhenNamedSo() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all.get(2).entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(all.get(8).entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(all.get(8).aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Diamedix Healthcare");
    }

    @Test
    void shouldDropNotApplicableNumbersWhenListed() throws Exception {
        SanctionedEntity e = sample().get(10);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().familyName()).isEqualTo("Patterson");
        assertThat(e.identifiers()).isEmpty();
    }

    @Test
    void shouldFailWhenBytesAreNotAWorkbook() {
        assertThatThrownBy(() -> PROVIDER.parseResponse(new byte[] {1, 2, 3}))
                .isInstanceOf(ListIngestionException.class);
    }
}
