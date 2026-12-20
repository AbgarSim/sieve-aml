package dev.sieve.ingest.ltsoe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class LtSoeManagersProviderTest {

    // The real workbook (uploaded 2026-05, read 2026-12-20) cut to its header rows and two or three
    // rows of each of its four sheets.
    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                LtSoeManagersProviderTest.class.getResourceAsStream(
                        "/lt_soe_managers_sample.xlsx")) {
            return new LtSoeManagersProvider(
                            URI.create("http://localhost/"), HttpClient.newHttpClient())
                    .parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadOneRecordPerPersonAndCompanyWhenReadingEverySheet() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Egidijus Velička",
                        "Andrius Griškevičius",
                        "Darius Maikštėnas",
                        "Vygantas Sliesoraitis",
                        "Kęstutis Butkus",
                        "Regina Mininienė",
                        "Alfonso Maximiliano Faubel Frauendorff",
                        "Aušra Vičkačkienė",
                        "Ginataras Makšimas",
                        "Živilė Skibarkienė");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.id()).startsWith("lt-soe-"));
        assertThat(entities).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
    }

    @Test
    void shouldListEverySeatWhenThePersonSitsOnTwoBodiesOfTheCompany() throws IOException {
        SanctionedEntity m = sample().get(2);

        assertThat(m.remarks())
                .isEqualTo(
                        "State-owned enterprise AB „Ignitis grupė“ (company code 301844044),"
                                + " shareholder Finansų ministerija: Chief executive (vadovas),"
                                + " term 2022-03-01 to 2027-02-28; Executive board member"
                                + " (vykdančioji valdyba), position code IM, term 2026-03-26 to"
                                + " 2027-02-28");
        assertThat(m.gender()).isEqualTo(Gender.MALE);
    }

    @Test
    void shouldMapBoardPositionAndSexWhenTheRowHasThem() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(5).remarks())
                .isEqualTo(
                        "State-owned enterprise UAB „Genetiniai ištekliai“ (company code"
                                + " 304979983), shareholder Žemės ūkio ministerija: Board member"
                                + " (valdyba), position code VT, term 2023-09-21 to 2027-09-21");
        assertThat(entities.get(5).gender()).isEqualTo(Gender.FEMALE);
        assertThat(entities.get(8).remarks())
                .endsWith(
                        "Executive board member (vykdančioji valdyba), position code IM, term"
                                + " from 2026-05-29");
    }

    @Test
    void shouldPickTheManagersWorkbookWhenThePageLinksTwo() {
        String page =
                "<a class=\"download-shotcode-wrapper downloadexcel-shotcode-wrapper\""
                        + " href=\"https://governance.lt/wp-content/uploads/2026/07/"
                        + "Imoniu_sarasas_su_pokyciu_registru_2026.xlsx\" target=\"_blank\">"
                        + "Aktualus valstybės valdomų įmonių sąrašas</a>\n"
                        + "<a class=\"download-shotcode-wrapper downloadexcel-shotcode-wrapper\""
                        + " href=\"https://governance.lt/wp-content/uploads/2026/05/"
                        + "VVI-vadovu-ir-KO-nariu-sarasas.xlsx\" target=\"_blank\">"
                        + "VVĮ vadovų ir KO narių sąrašas</a>";

        assertThat(LtSoeManagersProvider.workbookLink(page))
                .isEqualTo(
                        "https://governance.lt/wp-content/uploads/2026/05/"
                                + "VVI-vadovu-ir-KO-nariu-sarasas.xlsx");
        assertThat(LtSoeManagersProvider.workbookLink("<html></html>")).isNull();
    }

    @Test
    void shouldFailWhenTheBodyIsNotAWorkbook() {
        LtSoeManagersProvider provider =
                new LtSoeManagersProvider(
                        URI.create("http://localhost/"), HttpClient.newHttpClient());

        assertThatThrownBy(
                        () ->
                                provider.parseResponse(
                                        "<html></html>".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
