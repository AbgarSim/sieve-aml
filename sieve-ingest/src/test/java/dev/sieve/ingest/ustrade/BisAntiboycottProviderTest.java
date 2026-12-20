package dev.sieve.ingest.ustrade;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityLink;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class BisAntiboycottProviderTest {

    private static final BisAntiboycottProvider PROVIDER =
            new BisAntiboycottProvider(
                    URI.create("http://localhost/alleged-antiboycott-violations"),
                    HttpClient.newHttpClient());

    // The case table of the real BIS page (read 2026-12-19): its header and nine of its 101 rows.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                BisAntiboycottProviderTest.class.getResourceAsStream(
                        "/us_bis_antiboycott_sample.html")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadEveryCaseWhenTableIsComplete() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "us-bis-ab-a782",
                        "us-bis-ab-a781",
                        "us-bis-ab-a780",
                        "us-bis-ab-a779",
                        "us-bis-ab-a733",
                        "us-bis-ab-a732",
                        "us-bis-ab-a684",
                        "us-bis-ab-a683",
                        "us-bis-ab-a682");
        assertThat(all.get(3).primaryName().fullName())
                .isEqualTo("Colt's Manufacturing Company LLC");
        assertThat(all.get(8).primaryName().fullName())
                .isEqualTo("National Bank of Egypt (New York)");
        assertThat(all).allSatisfy(e -> assertThat(e.entityType()).isEqualTo(EntityType.ENTITY));
    }

    @Test
    void shouldMapCaseWithOrderLink() throws Exception {
        SanctionedEntity e = sample().get(0);
        assertThat(e.listSource()).isEqualTo(ListSource.US_BIS_ANTIBOYCOTT);
        assertThat(e.primaryName().fullName()).isEqualTo("BAE Systems Controls");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2026-10-21T00:00:00Z"));
        assertThat(e.remarks()).isEqualTo("Order in BIS antiboycott case A782 dated 2026-10-21");
        assertThat(e.links())
                .extracting(EntityLink::url)
                .containsExactly(
                        "https://www.bis.gov/media/documents/a782-bae-system-controls.pdf");
        assertThat(e.topics()).containsExactly(RiskTopic.REGULATORY);
    }

    @Test
    void shouldSplitAliasWhenNameHasAka() throws Exception {
        SanctionedEntity e = sample().get(4);
        assertThat(e.primaryName().fullName()).isEqualTo("Laptop Plaza Inc");
        assertThat(e.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("IWEBMASTER.NET INC");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2013-09-07T00:00:00Z"));
    }

    @Test
    void shouldReadTwoDigitYearsAsThisCentury() {
        assertThat(BisAntiboycottProvider.date("01/12/07")).isEqualTo(LocalDate.of(2007, 1, 12));
        assertThat(BisAntiboycottProvider.date("n/a")).isNull();
    }

    @Test
    void shouldFailWhenPageHasNoCaseTable() {
        byte[] page = "<html><body><p>Moved</p></body></html>".getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> PROVIDER.parseResponse(page))
                .isInstanceOf(ListIngestionException.class);
    }
}
