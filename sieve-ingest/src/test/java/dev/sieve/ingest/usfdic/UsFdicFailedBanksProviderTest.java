package dev.sieve.ingest.usfdic;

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

class UsFdicFailedBanksProviderTest {

    private static final UsFdicFailedBanksProvider PROVIDER =
            new UsFdicFailedBanksProvider(
                    URI.create("http://localhost/download-data.csv"), HttpClient.newHttpClient());

    // The header and ten of the 579 rows of the FDIC file as read on 2026-12-20, in its
    // Windows-1252 encoding (non-breaking spaces in the header, an en dash in one acquirer).
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UsFdicFailedBanksProviderTest.class.getResourceAsStream(
                        "/us_fdic_failed_banks_sample.csv")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadEveryBankWhenFileIsParsed() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all).hasSize(10);
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all)
                .allSatisfy(
                        e -> {
                            assertThat(e.entityType()).isEqualTo(EntityType.ENTITY);
                            assertThat(e.listSource()).isEqualTo(ListSource.US_FDIC_FAILED_BANKS);
                            assertThat(e.topics()).containsExactly(RiskTopic.REGULATORY);
                        });
    }

    @Test
    void shouldMapBankWhenRowIsComplete() throws Exception {
        SanctionedEntity e = sample().get(0);
        assertThat(e.id()).isEqualTo("us-fdic-failed-29566");
        assertThat(e.primaryName().fullName()).isEqualTo("United Fidelity Bank, fsb");
        assertThat(e.aliases()).isEmpty();
        assertThat(e.addresses().get(0).fullAddress()).isEqualTo("Evansville, IN");
        assertThat(e.identifiers().get(0).type()).isEqualTo(IdentifierType.REGISTRATION_NUMBER);
        assertThat(e.identifiers().get(0).value()).isEqualTo("29566");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2026-11-27T00:00:00Z"));
        assertThat(e.remarks())
                .isEqualTo(
                        "Failed bank, closed 2026-11-27; acquiring institution: First-Citizens Bank"
                                + " & Trust Company; FDIC fund 10556");
    }

    @Test
    void shouldDecodeWindows1252WhenAcquirerHasEnDash() throws Exception {
        SanctionedEntity e = sample().get(3);
        assertThat(e.primaryName().fullName()).isEqualTo("Silicon Valley Bank");
        assertThat(e.remarks()).contains("First-Citizens Bank & Trust Company");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2023-03-10T00:00:00Z"));
    }

    @Test
    void shouldSplitTradeNamesIntoAliasesWhenWrittenDba() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all.get(2).primaryName().fullName()).isEqualTo("Republic First Bank");
        assertThat(all.get(2).aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Republic Bank");
        assertThat(all.get(4).primaryName().fullName()).isEqualTo("Guaranty Bank");
        assertThat(all.get(4).aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("BestBank in Georgia & Michigan");
        assertThat(all.get(5).primaryName().fullName()).isEqualTo("Frontier Bank, FSB");
        assertThat(all.get(5).aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("El Paseo Bank");
        assertThat(all.get(6).aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Community Bank of Cape Coral");
        assertThat(all.get(7).aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Bank of Kenosha");
    }

    @Test
    void shouldReadClosingDatesFromYear2000WhenTwoDigitYear() throws Exception {
        assertThat(sample().get(9).listedDate()).isEqualTo(Instant.parse("2000-10-13T00:00:00Z"));
        assertThat(UsFdicFailedBanksProvider.date("not a date")).isNull();
    }

    @Test
    void shouldFailWhenCertificateColumnIsMissing() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "Bank Name,City\nX,Y\n".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
