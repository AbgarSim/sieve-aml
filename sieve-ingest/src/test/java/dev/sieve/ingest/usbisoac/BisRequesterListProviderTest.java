package dev.sieve.ingest.usbisoac;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.Test;

class BisRequesterListProviderTest {

    private static final BisRequesterListProvider PROVIDER =
            new BisRequesterListProvider(
                    URI.create("http://localhost/about-bis/bis-leadership-and-offices/OAC"),
                    HttpClient.newHttpClient());

    private static byte[] resource(String name) throws Exception {
        try (InputStream in = BisRequesterListProviderTest.class.getResourceAsStream("/" + name)) {
            return in.readAllBytes();
        }
    }

    // Nine of the 211 rows of the real CSV (updated July 31, 2026, fetched 2026-12-20), with its
    // title block and closing note; the file is Windows-1252.
    private static List<SanctionedEntity> sample() throws Exception {
        return PROVIDER.parseResponse(resource("us_bis_oac_sample.csv"));
    }

    @Test
    void shouldFindCsvLinkOnPage() throws Exception {
        String page = new String(resource("us_bis_oac_page.html"), StandardCharsets.UTF_8);
        assertThat(BisRequesterListProvider.csvLink(page))
                .isEqualTo("/media/documents/june-2026-requester-list-final.csv");
    }

    @Test
    void shouldReadEveryRequesterAndSkipTitleAndNote() throws Exception {
        assertThat(sample())
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "A.M.S TRADING",
                        "AL JOMAIH CAN MAKING PLANTS",
                        "AL JOMAIH CAN MAKING PLANTS",
                        "AL TAHALUF FOOD STUFF AND TRADING WLL",
                        "BOARD ELEKTRONIK",
                        "ELECTROLUX PROFESSIONAL GROUP",
                        "WAN HAI LINES LTD",
                        "WATER & ENVIRONMENTAL TECHNOLOGY COMPANY, LLC",
                        "ZOOMIC ELECTRONICS");
        assertThat(sample()).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(sample()).allSatisfy(e -> assertThat(e.id()).startsWith("us-bis-oac-"));
    }

    @Test
    void shouldKeepIdsWhenReadTwice() throws Exception {
        assertThat(sample())
                .extracting(SanctionedEntity::id)
                .containsExactlyElementsOf(sample().stream().map(SanctionedEntity::id).toList());
    }

    @Test
    void shouldReadCountryAndMonthListed() throws Exception {
        SanctionedEntity e = sample().get(0);
        assertThat(e.listSource()).isEqualTo(ListSource.US_BIS_REQUESTERS);
        assertThat(e.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(e.addresses()).extracting(Address::country).containsExactly("BANGLADESH");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2024-09-01T00:00:00Z"));
        assertThat(e.remarks()).endsWith("listed September 2024");
        assertThat(e.topics()).containsExactly(RiskTopic.REGULATORY);
    }

    @Test
    void shouldDecodeWindows1252WhenFileIsNotUtf8() throws Exception {
        assertThat(sample().get(4).addresses())
                .extracting(Address::country)
                .containsExactly("TÜRKIYE");
    }

    @Test
    void shouldKeepSameNameInTwoCountriesAsTwoRecords() throws Exception {
        assertThat(sample().subList(1, 3))
                .extracting(e -> e.addresses().get(0).country())
                .containsExactly("MALAYSIA", "SAUDI ARABIA");
    }

    @Test
    void shouldReadMonthWithTrailingSpace() {
        assertThat(BisRequesterListProvider.month("September 2024 "))
                .isEqualTo(YearMonth.of(2024, 9));
        assertThat(BisRequesterListProvider.month("soon")).isNull();
    }

    @Test
    void shouldFailWhenHeaderIsMissing() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "NAME,COUNTRY\nX,Y\n".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
