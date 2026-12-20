package dev.sieve.ingest.machambre;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.util.List;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

class MaHouseOfRepresentativesProviderTest {

    private static final MaHouseOfRepresentativesProvider PROVIDER =
            new MaHouseOfRepresentativesProvider(
                    URI.create("http://localhost/list.xlsx"), HttpClient.newHttpClient());

    // The header and seven rows of the French sheet and the header and three rows of the Arabic
    // sheet of the real workbook (read 2026-12-19), copied into a small workbook.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                MaHouseOfRepresentativesProviderTest.class.getResourceAsStream(
                        "/ma_representatives_sample.xlsx")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadEveryDeputyOfTheFrenchSheetWhenTheWorkbookIsParsed() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Adil Dfouf",
                        "Mohamed Hmami",
                        "Houssain Ben Taieb",
                        "Elhouçain Rahouia",
                        "Latifa Aaboute",
                        "Koloub Fatih",
                        "Malika Lhyane");
        assertThat(entities).allSatisfy(e -> assertThat(e.id()).matches("ma-hor-[0-9a-f]{12}"));
        assertThat(entities).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.nationalities()).containsExactly("MA"));
    }

    @Test
    void shouldMapALocalDeputyWhenAllColumnsAreFilled() throws Exception {
        SanctionedEntity m = sample().get(0);

        assertThat(m.gender()).isEqualTo(Gender.MALE);
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the House of Representatives (Morocco); constituency:"
                                + " Tanger-Assilah; party: Parti Authenticité et Modernité; Groupe"
                                + " Authenticité et Modernité");
    }

    @Test
    void shouldNameTheRegionalListWhenTheDeputyIsElectedOnOne() throws Exception {
        SanctionedEntity m = sample().get(4);

        assertThat(m.gender()).isEqualTo(Gender.FEMALE);
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the House of Representatives (Morocco); regional list: Tanger"
                                + " Tétouan Hoceima; party: Parti du Mouvement Populaire; Groupe"
                                + " Haraki");
    }

    @Test
    void shouldKeepTheSameIdsWhenTheWorkbookIsReadTwice() throws Exception {
        assertThat(sample())
                .extracting(SanctionedEntity::id)
                .containsExactlyElementsOf(sample().stream().map(SanctionedEntity::id).toList());
    }

    @Test
    void shouldFailWhenTheFrenchSheetIsMissing() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            workbook.createSheet("ar").createRow(0).createCell(0).setCellValue("x");
            workbook.write(out);
        }

        assertThatThrownBy(() -> PROVIDER.parseResponse(out.toByteArray()))
                .isInstanceOf(ListIngestionException.class);
    }
}
