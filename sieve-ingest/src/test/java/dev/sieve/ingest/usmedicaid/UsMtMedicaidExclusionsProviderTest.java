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
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

class UsMtMedicaidExclusionsProviderTest {

    private static final UsMtMedicaidExclusionsProvider PROVIDER =
            new UsMtMedicaidExclusionsProvider(
                    URI.create("http://localhost/list.xlsx"), HttpClient.newHttpClient());

    // The header and eleven rows of the real workbook (read 2026-12-19), copied into a small
    // workbook with the same date cells.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UsMtMedicaidExclusionsProviderTest.class.getResourceAsStream(
                        "/us_mt_medicaid_sample.xlsx")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadEveryProviderAndFoldAkaRows() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all).hasSize(8);
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all.stream().filter(e -> e.entityType() == EntityType.ENTITY))
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Global Medical Direct",
                        "Rocky Mountain Center for Oral and Facial Surgery");
    }

    @Test
    void shouldMapPerson() throws Exception {
        SanctionedEntity e = sample().get(0);
        assertThat(e.id()).startsWith("us-mt-med-");
        assertThat(e.listSource()).isEqualTo(ListSource.US_MT_MEDICAID_EXCLUSIONS);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().fullName()).isEqualTo("Timothy Adams");
        assertThat(e.primaryName().familyName()).isEqualTo("Adams");
        assertThat(e.identifiers()).extracting(Identifier::value).containsExactly("1891706537");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2024-07-23T00:00:00Z"));
        assertThat(e.remarks())
                .isEqualTo(
                        "Excluded or terminated by Montana Medicaid from 2024-07-23; basis: State"
                                + " Termination; profession: Physician");
        assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
    }

    @Test
    void shouldTurnFormerSurnameIntoAlias() throws Exception {
        SanctionedEntity e = sample().get(1);
        assertThat(e.primaryName().fullName()).isEqualTo("Lori Amann");
        assertThat(e.aliases()).extracting(NameInfo::fullName).containsExactly("Lori Hampton");
    }

    @Test
    void shouldAttachAkaRowsToTheRowAbove() throws Exception {
        SanctionedEntity e = sample().get(2);
        assertThat(e.primaryName().fullName()).isEqualTo("Ty Clement");
        assertThat(e.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Taylor Clement", "Saul Clement", "Taylor Woods Clement");
    }

    @Test
    void shouldKeepNameWithoutCommaAsWritten() throws Exception {
        SanctionedEntity e = sample().get(4);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().fullName()).isEqualTo("O'Dell Troy D.");
    }

    @Test
    void shouldTurnRoundCommaAka() throws Exception {
        XSSFWorkbook wb = new XSSFWorkbook();
        Sheet sheet = wb.createSheet();
        Row header = sheet.createRow(0);
        header.createCell(0).setCellValue("Terminated/Excluded Provider(s)");
        header.createCell(1).setCellValue("Healthcare Profession");
        sheet.createRow(1).createCell(0).setCellValue("Example, Jane Q");
        sheet.createRow(2).createCell(0).setCellValue("a.k.a. Sample, Jane Q");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        wb.write(out);
        wb.close();
        SanctionedEntity e = PROVIDER.parseResponse(out.toByteArray()).get(0);
        assertThat(e.aliases()).extracting(NameInfo::fullName).containsExactly("Jane Q Sample");
        assertThat(e.listedDate()).isNull();
    }

    @Test
    void shouldFailWhenNotAWorkbook() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "not a workbook".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
