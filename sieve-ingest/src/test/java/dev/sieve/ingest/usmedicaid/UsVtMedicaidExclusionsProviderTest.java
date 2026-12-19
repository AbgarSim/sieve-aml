package dev.sieve.ingest.usmedicaid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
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
import java.time.LocalDate;
import java.util.List;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

class UsVtMedicaidExclusionsProviderTest {

    private static final UsVtMedicaidExclusionsProvider PROVIDER =
            new UsVtMedicaidExclusionsProvider(
                    URI.create("http://localhost/list.xlsx"), HttpClient.newHttpClient());

    // The title row, the header, nine rows and three note rows of the real workbook (read
    // 2026-12-19), copied into a small workbook with the same date cells.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UsVtMedicaidExclusionsProviderTest.class.getResourceAsStream(
                        "/us_vt_medicaid_sample.xlsx")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadProvidersAndSkipNotes() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "WILLIAM J MCDONALD",
                        "EDWIN R BOLTON JR",
                        "DERBY LINE AMBULANCE",
                        "DONALD E SANBORN III",
                        "MCGIRR NURSING HOME",
                        "ANNETTE LYNCH",
                        "BRIDGE DIAGNOSTICS,LLC",
                        "NATHAN L KOKERNOT");
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all.stream().filter(e -> e.entityType() == EntityType.ENTITY))
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "DERBY LINE AMBULANCE", "MCGIRR NURSING HOME", "BRIDGE DIAGNOSTICS,LLC");
    }

    @Test
    void shouldMapPerson() throws Exception {
        SanctionedEntity e = sample().get(0);
        assertThat(e.id()).startsWith("us-vt-med-");
        assertThat(e.listSource()).isEqualTo(ListSource.US_VT_MEDICAID_EXCLUSIONS);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().givenName()).isEqualTo("WILLIAM J");
        assertThat(e.primaryName().familyName()).isEqualTo("MCDONALD");
        assertThat(e.identifiers())
                .extracting(Identifier::value)
                .containsExactly("0001926", "1578671855");
        assertThat(e.addresses()).extracting(Address::fullAddress).containsExactly("RUTLAND, VT");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2020-02-12T00:00:00Z"));
        assertThat(e.remarks())
                .isEqualTo(
                        "Excluded for cause by Vermont Medicaid from 2020-02-12; reason:"
                                + " TERMINATED DUE TO SANCTIONS; provider type: DENTIST");
        assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
    }

    @Test
    void shouldMoveSuffixToTheEnd() {
        NameInfo bolton = UsVtMedicaidExclusionsProvider.person("BOLTON,EDWIN R JR MD");
        assertThat(bolton.fullName()).isEqualTo("EDWIN R BOLTON JR");
        assertThat(bolton.title()).isEqualTo("JR");
        NameInfo sanborn = UsVtMedicaidExclusionsProvider.person("SANBORN III,DONALD E PSY D");
        assertThat(sanborn.familyName()).isEqualTo("SANBORN");
        assertThat(sanborn.fullName()).isEqualTo("DONALD E SANBORN III");
    }

    @Test
    void shouldJoinProviderTypesOfOneProviderId() throws Exception {
        SanctionedEntity e = sample().get(4);
        assertThat(e.remarks())
                .endsWith(
                        "provider type: NURSING HOME - MEDICARE PARTICIPATI, NURSING HOME -"
                                + " NON-MEDICARE PARTICI");
    }

    @Test
    void shouldSkipReinstatedProvider() throws Exception {
        XSSFWorkbook wb = new XSSFWorkbook();
        CellStyle dates = wb.createCellStyle();
        dates.setDataFormat(wb.getCreationHelper().createDataFormat().getFormat("m/d/yyyy"));
        Sheet sheet = wb.createSheet();
        Row header = sheet.createRow(0);
        String[] names = {
            "VT Medicaid Provider ID",
            "Provider Full Name",
            "Provider Exclusion Status Effective Date",
            "Reinstatement Date with Vermont Medicaid if Applicable"
        };
        for (int i = 0; i < names.length; i++) {
            header.createCell(i).setCellValue(names[i]);
        }
        for (int r = 1; r <= 2; r++) {
            Row row = sheet.createRow(r);
            row.createCell(0).setCellValue("X00000" + r);
            row.createCell(1).setCellValue(r == 1 ? "EXAMPLE,JANE" : "SAMPLE,JOHN");
            row.createCell(2).setCellValue(LocalDate.of(2020, 1, 1));
            row.getCell(2).setCellStyle(dates);
            if (r == 2) {
                row.createCell(3).setCellValue(LocalDate.of(2024, 1, 1));
                row.getCell(3).setCellStyle(dates);
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        wb.write(out);
        wb.close();
        assertThat(PROVIDER.parseResponse(out.toByteArray()))
                .extracting(e -> e.primaryName().fullName())
                .containsExactly("JANE EXAMPLE");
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
