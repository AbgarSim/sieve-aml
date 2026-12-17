package dev.sieve.ingest.jp;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.SanctionedEntity;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.util.List;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

class JpMofProviderTest {

    @Test
    void shouldSkipRowsWhoseNameHasNoLetter() throws Exception {
        List<SanctionedEntity> entities = parse();

        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly("Tanaka Taro", "Yamada Hanako", "山田花子");
    }

    @Test
    void shouldSkipAliasesWithNoLetter() throws Exception {
        SanctionedEntity entity = parse().get(0);

        assertThat(entity.aliases()).extracting(NameInfo::fullName).containsExactly("T. Tanaka");
    }

    private static List<SanctionedEntity> parse() throws Exception {
        return new JpMofProvider(URI.create("http://localhost"), HttpClient.newHttpClient())
                .parseXlsx(workbook());
    }

    private static byte[] workbook() throws Exception {
        try (XSSFWorkbook workbook = new XSSFWorkbook();
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet named = workbook.createSheet("named");
            row(named, 0, "name", "aliases");
            row(named, 1, "Tanaka Taro", "123; T. Tanaka");
            // A number in the name column is a row number, not a name.
            Row numbered = named.createRow(2);
            numbered.createCell(0).setCellValue(18);

            Sheet unnamed = workbook.createSheet("unnamed");
            row(unnamed, 0, "No.", "note");
            // No name column, so the first cell is the fallback name: a row number
            // there must not load as a record named "1".
            Row fallbackNumber = unnamed.createRow(1);
            fallbackNumber.createCell(0).setCellValue(1);
            fallbackNumber.createCell(1).setCellValue("someone");
            row(unnamed, 2, "Yamada Hanako", "");
            row(unnamed, 3, "山田花子", "");

            workbook.write(out);
            return out.toByteArray();
        }
    }

    private static void row(Sheet sheet, int index, String... values) {
        Row row = sheet.createRow(index);
        for (int i = 0; i < values.length; i++) {
            row.createCell(i).setCellValue(values[i]);
        }
    }
}
