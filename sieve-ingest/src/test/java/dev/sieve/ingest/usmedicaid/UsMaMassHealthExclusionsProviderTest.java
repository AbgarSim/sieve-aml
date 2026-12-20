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
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class UsMaMassHealthExclusionsProviderTest {

    private static final UsMaMassHealthExclusionsProvider PROVIDER =
            new UsMaMassHealthExclusionsProvider(
                    URI.create("http://localhost/info-details/page"), HttpClient.newHttpClient());

    // The title row, header and nine of the 300 rows of the first sheet of the November 2026
    // workbook, and the header and two rows of its reinstated-provider sheet, as read on
    // 2026-12-20 and copied into a small workbook with the dates as date cells.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UsMaMassHealthExclusionsProviderTest.class.getResourceAsStream(
                        "/us_ma_masshealth_sample.xlsx")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadFirstSheetOnlyWhenWorkbookIsParsed() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "SARAH H FULCO",
                        "HEALTH AND SPORTS REHAB, INC",
                        "SORAYA SAWICKI",
                        "QUALITY HOME CARE SERVICES INC",
                        "DISCOVERY DIAGNOSTIC LABORATORY INC",
                        "NANCY CORTES",
                        "MARIA DE FATIMA B FERNANDES",
                        "ANASTASIA KUCHARSKI",
                        "JOSEPH J MIGLIORE");
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all.stream().filter(e -> e.entityType() == EntityType.ENTITY)).hasSize(3);
        assertThat(all)
                .allSatisfy(
                        e -> {
                            assertThat(e.listSource())
                                    .isEqualTo(ListSource.US_MA_MASSHEALTH_EXCLUSIONS);
                            assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
                        });
    }

    @Test
    void shouldMapPersonWhenRowIsComplete() throws Exception {
        SanctionedEntity e = sample().get(0);
        assertThat(e.id()).startsWith("us-ma-med-");
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().givenName()).isEqualTo("SARAH H");
        assertThat(e.primaryName().familyName()).isEqualTo("FULCO");
        assertThat(e.identifiers()).extracting(Identifier::value).containsExactly("1720529142");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2026-11-19T00:00:00Z"));
        assertThat(e.remarks())
                .isEqualTo(
                        "Suspended or excluded from MassHealth from 2026-11-19; reason:"
                                + " DISCIPLINARY ACTION BY LICENSING BOARD; provider type:"
                                + " PHYSICIAN");
    }

    @Test
    void shouldKeepUniqueIdWhenAttendantHasNoNpi() throws Exception {
        SanctionedEntity e = sample().get(5);
        assertThat(e.identifiers())
                .singleElement()
                .satisfies(
                        i -> {
                            assertThat(i.value()).isEqualTo("89927");
                            assertThat(i.remarks()).isEqualTo("MassHealth unique id");
                        });
        assertThat(sample().get(7).primaryName().familyName()).isEqualTo("KUCHARSKI");
    }

    @Test
    void shouldFindXlsxLinkWhenPageListsPdfAndWorkbook() {
        String html =
                "<a class=\"ma__download-link__file-link\" href=\"https://www.mass.gov/doc/list-11302026-0/download\">"
                        + " List (11/30/2026)<span class=\"ma__visually-hidden\">, Open PDF file, 83.46 KB</span> </a>"
                        + "<a class=\"ma__download-link__file-link\" href=\"https://www.mass.gov/doc/list-11302026/download\">"
                        + " List (11/30/2026)<span class=\"ma__visually-hidden\">, Open XLSX file, 31.57 KB</span> </a>";
        assertThat(UsMaMassHealthExclusionsProvider.listLink(html))
                .isEqualTo("https://www.mass.gov/doc/list-11302026/download");
        assertThat(UsMaMassHealthExclusionsProvider.listLink("<html></html>")).isNull();
    }

    @Test
    void shouldFailWhenBytesAreNotAWorkbook() {
        assertThatThrownBy(() -> PROVIDER.parseResponse(new byte[] {1, 2, 3}))
                .isInstanceOf(ListIngestionException.class);
    }
}
