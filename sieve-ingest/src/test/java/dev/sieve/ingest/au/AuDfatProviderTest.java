package dev.sieve.ingest.au;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.SanctionedEntity;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.List;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

class AuDfatProviderTest {

    @Test
    void shouldReturnAuDfatSource() {
        AuDfatProvider provider = new AuDfatProvider(URI.create("https://localhost/test"));
        assertThat(provider.source()).isEqualTo(ListSource.AU_DFAT);
    }

    @Test
    void shouldParsePersonAndCompanyFromWorkbook() throws Exception {
        List<SanctionedEntity> entities = providerServing(sampleWorkbook()).fetch();

        assertThat(entities).hasSize(2);

        SanctionedEntity person = entities.get(0);
        assertThat(person.id()).isEqualTo("au-101");
        assertThat(person.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(person.listSource()).isEqualTo(ListSource.AU_DFAT);
        assertThat(person.primaryName().fullName()).isEqualTo("Ivan Petrov");
        assertThat(person.aliases()).hasSize(1);
        assertThat(person.aliases().get(0).fullName()).isEqualTo("Vanya Petrov");
        assertThat(person.datesOfBirth()).containsExactly(LocalDate.of(1975, 3, 4));
        assertThat(person.nationalities()).containsExactly("Russia");
        assertThat(person.programs().stream().map(p -> p.code()).toList())
                .containsExactly("Russia");

        SanctionedEntity company = entities.get(1);
        assertThat(company.id()).isEqualTo("au-102");
        assertThat(company.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(company.primaryName().fullName()).isEqualTo("Example Trading Ltd");
    }

    // a tiny workbook in the same layout as the DFAT file
    private static byte[] sampleWorkbook() throws Exception {
        try (XSSFWorkbook book = new XSSFWorkbook();
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = book.createSheet("Consolidated List");
            String[] headers = {
                "Reference", "Name of Individual or Entity", "Name Type", "Type",
                "Date of Birth", "Place of Birth", "Citizenship", "Committees"
            };
            Row header = sheet.createRow(0);
            for (int i = 0; i < headers.length; i++) {
                header.createCell(i).setCellValue(headers[i]);
            }
            addRow(sheet, 1, "101a", "Ivan Petrov", "Primary Name", "Individual",
                    "04/03/1975", "Moscow", "Russia", "Russia");
            addRow(sheet, 2, "101b", "Vanya Petrov", "Alias", "Individual",
                    "", "", "", "Russia");
            addRow(sheet, 3, "102", "Example Trading Ltd", "Primary Name", "Entity",
                    "", "", "", "Russia");
            book.write(out);
            return out.toByteArray();
        }
    }

    private static void addRow(Sheet sheet, int index, String... values) {
        Row row = sheet.createRow(index);
        for (int i = 0; i < values.length; i++) {
            row.createCell(i).setCellValue(values[i]);
        }
    }

    @SuppressWarnings("unchecked")
    private static AuDfatProvider providerServing(byte[] body) throws Exception {
        HttpClient client = mock(HttpClient.class);
        HttpResponse<byte[]> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn(body);
        when(response.headers()).thenReturn(java.net.http.HttpHeaders.of(
                java.util.Map.of(), (a, b) -> true));
        when(client.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(response);
        return new AuDfatProvider(URI.create("https://localhost/test.xlsx"), client);
    }
}
