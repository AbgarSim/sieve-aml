package dev.sieve.ingest.usmedicaid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class UsNyOmigExclusionsProviderTest {

    private static final UsNyOmigExclusionsProvider PROVIDER =
            new UsNyOmigExclusionsProvider(
                    URI.create("http://localhost/export"), HttpClient.newHttpClient());

    // Twelve rows of the real export (read 2026-12-19), copied into a small workbook with the same
    // header and text cells.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UsNyOmigExclusionsProviderTest.class.getResourceAsStream(
                        "/us_ny_omig_sample.xlsx")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    private static SanctionedEntity named(String name) throws Exception {
        return sample().stream()
                .filter(e -> e.primaryName().fullName().equals(name))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void shouldReadEveryRow() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all).hasSize(12);
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all.stream().filter(e -> e.entityType() == EntityType.INDIVIDUAL))
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "ABDINA VALENTINA SCHTEINFAS",
                        "ADAMS ROBERTA",
                        "BOEHM FRANK H JR",
                        "SENAPE SAVERIO JOSEPH",
                        "LAGACE JOSHUA",
                        "LAGDIWALA DIMPLE P");
    }

    @Test
    void shouldMapPerson() throws Exception {
        SanctionedEntity e = named("LAGDIWALA DIMPLE P");
        assertThat(e.id()).startsWith("us-ny-omig-");
        assertThat(e.listSource()).isEqualTo(ListSource.US_NY_OMIG_EXCLUSIONS);
        assertThat(e.primaryName().familyName()).isEqualTo("LAGDIWALA");
        assertThat(e.primaryName().givenName()).isEqualTo("DIMPLE P");
        assertThat(e.aliases())
                .singleElement()
                .satisfies(a -> assertThat(a.fullName()).isEqualTo("DIMPLE P LAGDIWALA"));
        assertThat(e.identifiers()).extracting(i -> i.value()).containsExactly("00047293");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2010-02-22T00:00:00Z"));
        assertThat(e.remarks())
                .isEqualTo(
                        "Excluded from New York Medicaid from 2010-02-22; provider type: Pharmacist");
        assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
    }

    @Test
    void shouldMapBusiness() throws Exception {
        SanctionedEntity e = named("1 STOP PHARMACY AND FOOD MART INC");
        assertThat(e.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(e.aliases()).isEmpty();
        assertThat(e.identifiers())
                .extracting(i -> i.value())
                .containsExactly("1275716979", "00028701");
        assertThat(named("149 EAST PHARMACY INC").entityType()).isEqualTo(EntityType.ENTITY);
    }

    @Test
    void shouldSplitAkaNamesFromRealRows() throws Exception {
        assertThat(named("101 FIRST CARE PHARMACY INC").aliases())
                .extracting(a -> a.fullName())
                .containsExactly("MI CASA RX");
        assertThat(named("AAA MEDICAL PC").entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(named("ADAMS ROBERTA").aliases())
                .extracting(a -> a.fullName())
                .containsExactly("ROBERTA ADAMS", "ROBERTA JOMONA NADINE ADAMS");
    }

    @Test
    void shouldDropCredentialAndKeepSuffix() throws Exception {
        SanctionedEntity e = named("BOEHM FRANK H JR");
        assertThat(e.primaryName().givenName()).isEqualTo("FRANK H");
        assertThat(e.aliases()).extracting(a -> a.fullName()).containsExactly("FRANK H BOEHM JR");
    }

    @Test
    void shouldKeepOwnersAsPeople() throws Exception {
        assertThat(named("ABDINA VALENTINA SCHTEINFAS").entityType())
                .isEqualTo(EntityType.INDIVIDUAL);
    }

    @Test
    void shouldSplitAkaNames() throws Exception {
        byte[] xlsx;
        try (var wb = new org.apache.poi.xssf.usermodel.XSSFWorkbook();
                var out = new java.io.ByteArrayOutputStream()) {
            var sheet = wb.createSheet("Exclusions");
            var header = sheet.createRow(0);
            header.createCell(0).setCellValue("provider_name");
            header.createCell(1).setCellValue("exclusion_effective_date");
            var row = sheet.createRow(1);
            row.createCell(0).setCellValue("EXAMPLE CARE PHARMACY INC AKA/DBA EXAMPLE DRUGS");
            row.createCell(1).setCellValue("01/02/2020");
            wb.write(out);
            xlsx = out.toByteArray();
        }
        SanctionedEntity e = PROVIDER.parseResponse(xlsx).get(0);
        assertThat(e.primaryName().fullName()).isEqualTo("EXAMPLE CARE PHARMACY INC");
        assertThat(e.aliases()).extracting(a -> a.fullName()).containsExactly("EXAMPLE DRUGS");
    }

    @Test
    void shouldFailOnOtherFile() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "not a workbook".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
