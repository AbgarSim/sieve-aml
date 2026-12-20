package dev.sieve.ingest.usmedicaid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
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

class UsCoMedicaidTerminationsProviderTest {

    private static final UsCoMedicaidTerminationsProvider PROVIDER =
            new UsCoMedicaidTerminationsProvider(
                    URI.create("http://localhost/provider-termination"),
                    HttpClient.newHttpClient());

    // The header and eleven of the 322 rows of HCPF's workbook as read on 2026-12-20, copied into
    // a small workbook with the effective dates as date cells.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UsCoMedicaidTerminationsProviderTest.class.getResourceAsStream(
                        "/us_co_medicaid_sample.xlsx")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadEveryRowWhenWorkbookIsParsed() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "MARDEN BROWN",
                        "INNOVATIVE SEATING LLC",
                        "SARAH A BERKE",
                        "DAVID J SCHAUT",
                        "MICHAEL T PARRA MD PC",
                        "LEON STOLYAR",
                        "N & M INC",
                        "Personalized Genetics LLC",
                        "Care Foundation Services, LLC",
                        "Shanon Brown",
                        "Charity Cares Home Care Agency, LLC");
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all)
                .allSatisfy(
                        e -> {
                            assertThat(e.listSource())
                                    .isEqualTo(ListSource.US_CO_MEDICAID_TERMINATIONS);
                            assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
                            assertThat(e.id()).startsWith("us-co-med-");
                        });
        assertThat(all.stream().filter(e -> e.entityType() == EntityType.INDIVIDUAL)).hasSize(5);
    }

    @Test
    void shouldMapPersonAndDropCredentialWhenWrittenAfterSurname() throws Exception {
        SanctionedEntity e = sample().get(2);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().givenName()).isEqualTo("SARAH A");
        assertThat(e.primaryName().familyName()).isEqualTo("BERKE");
        assertThat(e.identifiers())
                .singleElement()
                .satisfies(i -> assertThat(i.value()).isEqualTo("1154340917"));
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2011-05-10T00:00:00Z"));
        assertThat(e.remarks())
                .isEqualTo(
                        "Terminated for cause from Health First Colorado (Medicaid) from 2011-05-10;"
                                + " authority: 10 CCR 2505-10, Section 8.076.5.A");
    }

    @Test
    void shouldKeepDoingBusinessAsNameAsAliasWhenGiven() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all.get(4).entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(all.get(4).aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("COLORADO HEMATOLOGY ONCOLOGY");
        assertThat(all.get(5).entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(all.get(5).aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("ORTHOMED SUPPLY");
        assertThat(all.get(1).aliases()).isEmpty();
    }

    @Test
    void shouldDropNotApplicableNpiAndKeepBracketedPersonInRemarks() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all.get(0).identifiers()).isEmpty();
        assertThat(all.get(7).remarks()).endsWith("; listed with: Reddy, Ravitej");
    }

    @Test
    void shouldFindTerminationsLinkWhenPageListsBothWorkbooks() {
        String html =
                "<a href=\"/sites/g/files/lrnvjt4251/files/Terminations%20for%20cause%20ef.%2012.2.26.xlsx\">"
                        + "Terminated Provider List</a> <a href=\"/sites/g/files/lrnvjt4251/files/"
                        + "Reinstated%20Providers%20ef.%2012.2.26.xlsx\">Reinstated Provider List</a>";
        assertThat(UsCoMedicaidTerminationsProvider.listLink(html))
                .isEqualTo(
                        "/sites/g/files/lrnvjt4251/files/Terminations%20for%20cause%20ef.%2012.2.26.xlsx");
        assertThat(UsCoMedicaidTerminationsProvider.listLink("<html></html>")).isNull();
    }

    @Test
    void shouldFailWhenBytesAreNotAWorkbook() {
        assertThatThrownBy(() -> PROVIDER.parseResponse(new byte[] {1, 2, 3}))
                .isInstanceOf(ListIngestionException.class);
    }
}
