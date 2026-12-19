package dev.sieve.ingest.eg;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

class EgTerroristsProviderTest {

    private static final EgTerroristsProvider PROVIDER =
            new EgTerroristsProvider(
                    URI.create("https://mlcu.org.eg/ar/3125/"), HttpClient.newHttpClient());

    private static byte[] resource(String name) throws Exception {
        try (InputStream in = EgTerroristsProviderTest.class.getResourceAsStream("/" + name)) {
            return in.readAllBytes();
        }
    }

    // Rows copied from the real workbook of 10 Nov 2026 (read 2026-12-19) into a workbook of the
    // same three-sheet layout: nine rows of terrorists (one person on two rows), four terrorist
    // entities and two legal persons plus an empty numbered row.
    private static List<SanctionedEntity> sample() throws Exception {
        return PROVIDER.parseResponse(resource("eg_terrorists_sample.xlsx"));
    }

    private static SanctionedEntity named(String name) throws Exception {
        return sample().stream()
                .filter(e -> e.primaryName().fullName().equals(name))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void shouldFindExcelLinkWhenReadingPage() throws Exception {
        String page = new String(resource("eg_terrorists_page.html"), StandardCharsets.UTF_8);
        String link = EgTerroristsProvider.excelLink(page);
        assertThat(link).startsWith("/upload/uploadeditor/files/").endsWith("%20.xlsx");
        assertThat(
                        URI.create("https://mlcu.org.eg/ar/3125/")
                                .resolve(EgTerroristsProvider.encodePath(link))
                                .getHost())
                .isEqualTo("mlcu.org.eg");
        assertThat(EgTerroristsProvider.encodePath("/files/قائمة 1.xlsx"))
                .isEqualTo("/files/%D9%82%D8%A7%D8%A6%D9%85%D8%A9%201.xlsx");
    }

    @Test
    void shouldMergeRowsOfSamePersonWhenParsingSample() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all).hasSize(14).allSatisfy(e -> assertThat(e.id()).startsWith("eg-mlcu-"));
        assertThat(all.stream().filter(e -> e.entityType() == EntityType.INDIVIDUAL)).hasSize(8);
        assertThat(all.stream().filter(e -> e.entityType() == EntityType.ENTITY)).hasSize(6);
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
    }

    @Test
    void shouldMapPersonWithAllDecisions() throws Exception {
        SanctionedEntity e = named("Ibrahim Ibrahim Mostafa Haggag");
        assertThat(e.listSource()).isEqualTo(ListSource.EG_TERRORISTS);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().script()).isEqualTo(ScriptType.LATIN);
        assertThat(e.aliases())
                .extracting(NameInfo::fullName, NameInfo::script)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(
                                "ابراهيم ابراهيم مصطفى حجاج", ScriptType.ARABIC),
                        org.assertj.core.groups.Tuple.tuple(
                                "Ibrahim Ibrahim Mustafa Hajjaj", ScriptType.LATIN),
                        org.assertj.core.groups.Tuple.tuple(
                                "Ebrahim Ebrahim Moustafa Haggag", ScriptType.LATIN));
        assertThat(e.identifiers()).isEmpty();
        assertThat(e.datesOfBirth()).isEmpty();
        assertThat(e.remarks())
                .contains("Listing decision 8/2022; published 2022-08-14")
                .contains(
                        "Listing decision 4/2024; published 2024-07-31; Official Gazette issue 164");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2022-08-14T00:00:00Z"));
        assertThat(e.topics()).containsExactly(RiskTopic.SANCTION);
    }

    @Test
    void shouldReadBirthDatePassportAndNomDeGuerreOfForeigner() throws Exception {
        SanctionedEntity e = named("Ahmed Karim Kazem Sadek");
        assertThat(e.datesOfBirth()).containsExactly(LocalDate.of(2001, 10, 15));
        assertThat(e.nationalities()).containsExactly("عراقي");
        assertThat(e.identifiers())
                .extracting(Identifier::type, Identifier::value)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(IdentifierType.PASSPORT, "A18084241"));
        assertThat(e.aliases()).extracting(NameInfo::fullName).contains("عز الدين");
    }

    @Test
    void shouldTakeFirstDateWhenPublicationIsExtended() throws Exception {
        SanctionedEntity e = named("Ibrahim Ibrahim Abou Ouf Youssef");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2018-04-26T00:00:00Z"));
        assertThat(e.remarks()).contains("published 26/4/2018 مد القرار 16/4/2023");
        assertThat(named("Ibrahim Ahmed Eid Ismail El Kahlout").datesOfBirth())
                .containsExactly(LocalDate.of(1979, 12, 31));
    }

    @Test
    void shouldMapTerroristEntitiesWithAndWithoutEnglishName() throws Exception {
        SanctionedEntity gamaa = named("الجماعة الإسلامية");
        assertThat(gamaa.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(gamaa.primaryName().script()).isEqualTo(ScriptType.ARABIC);
        assertThat(gamaa.aliases()).isEmpty();
        assertThat(gamaa.listedDate()).isEqualTo(Instant.parse("2018-11-11T00:00:00Z"));
        assertThat(gamaa.remarks()).contains("Case: قضية رقم 1367 لسنة 2018").contains("Updates:");

        SanctionedEntity alraid =
                named("All-Ukrainian Association of Public Organisations \"Alraid\"");
        assertThat(alraid.aliases())
                .extracting(NameInfo::fullName, NameInfo::script)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(
                                "مجلس مسلمي أوكرانيا", ScriptType.ARABIC),
                        org.assertj.core.groups.Tuple.tuple(
                                "Всеукраїнська асоціація громадських організацій «Альраїд» (ВАГО «Альраїд»)",
                                ScriptType.CYRILLIC));
        assertThat(alraid.remarks()).startsWith("Country: أوكرانيا");
        assertThat(alraid.listedDate()).isEqualTo(Instant.parse("2026-11-10T00:00:00Z"));
    }

    @Test
    void shouldMapLegalPersonsWithOwnersAndRegistration() throws Exception {
        SanctionedEntity aspire = named("شركة أسباير برودكشن هاوس");
        assertThat(aspire.remarks())
                .startsWith("المملوكة للإرهابي / شريف عبد السلام عماد الدين مدكور");
        assertThat(aspire.addresses())
                .singleElement()
                .satisfies(a -> assertThat(a.country()).isEqualTo("EG"));
        assertThat(aspire.listedDate()).isEqualTo(Instant.parse("2022-04-24T00:00:00Z"));

        SanctionedEntity misrNet = named("شركة مصر نت للانترنت");
        assertThat(misrNet.identifiers())
                .extracting(Identifier::type)
                .containsExactly(IdentifierType.REGISTRATION_NUMBER);
        assertThat(misrNet.listedDate()).isEqualTo(Instant.parse("2023-05-03T00:00:00Z"));
    }

    @Test
    void shouldReadArabicDates() {
        assertThat(EgTerroristsProvider.arabicDate("29 اكتوبر 2002"))
                .isEqualTo(LocalDate.of(2002, 10, 29));
        assertThat(EgTerroristsProvider.arabicDate("بتاريخ ٢٤ ابريل ٢٠٢٢"))
                .isEqualTo(LocalDate.of(2022, 4, 24));
        assertThat(EgTerroristsProvider.arabicDate("**********0655")).isNull();
    }

    @Test
    void shouldFailWhenWorkbookLayoutChanged() throws Exception {
        byte[] bytes;
        try (XSSFWorkbook wb = new XSSFWorkbook();
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            wb.createSheet("x").createRow(0).createCell(0).setCellValue("Name");
            wb.write(out);
            bytes = out.toByteArray();
        }
        assertThatThrownBy(() -> PROVIDER.parseResponse(bytes))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("layout changed");
    }
}
