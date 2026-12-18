package dev.sieve.ingest.tn;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class TnCnlctProviderTest {

    private static final TnCnlctProvider PROVIDER =
            new TnCnlctProvider(URI.create("http://localhost/list"), HttpClient.newHttpClient());

    private static byte[] resource(String name) throws Exception {
        try (InputStream in = TnCnlctProviderTest.class.getResourceAsStream("/tn/" + name)) {
            return in.readAllBytes();
        }
    }

    // Five rows of the real workbook of 5 Nov 2026 (read 2026-12-17).
    private static List<SanctionedEntity> sample() throws Exception {
        return PROVIDER.parseResponse(resource("cnlct_sample.xlsx"));
    }

    @Test
    void shouldTakeNewestExcelLink() throws Exception {
        String page = new String(resource("cnlct_page.html"), StandardCharsets.UTF_8);
        String link = TnCnlctProvider.latestExcel(page);
        assertThat(link).endsWith("/2026/11/05__11_2026_ar-1.xlsx");
        assertThat(TnCnlctProvider.encodePath(link))
                .isEqualTo("https://www.cnlct.tn/wp-content/uploads/2026/11/05__11_2026_ar-1.xlsx");
        assertThat(TnCnlctProvider.encodePath("https://www.cnlct.tn/a/تحيين.xlsx"))
                .isEqualTo("https://www.cnlct.tn/a/%D8%AA%D8%AD%D9%8A%D9%8A%D9%86.xlsx");
    }

    @Test
    void shouldReadEveryRow() throws Exception {
        assertThat(sample()).hasSize(5).allSatisfy(e -> assertThat(e.id()).startsWith("tn-cnlct-"));
    }

    @Test
    void shouldMapPerson() throws Exception {
        SanctionedEntity e = sample().get(0);
        assertThat(e.listSource()).isEqualTo(ListSource.TN_CNLCT);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().fullName()).isEqualTo("رضا بن محمد صالح بن عمار بن ناجم");
        assertThat(e.primaryName().familyName()).isEqualTo("بن ناجم");
        assertThat(e.primaryName().script()).isEqualTo(ScriptType.ARABIC);
        assertThat(e.datesOfBirth()).containsExactly(LocalDate.of(1972, 4, 16));
        assertThat(e.placesOfBirth()).containsExactly("تونس");
        assertThat(e.nationalities()).containsExactly("تونسية");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2018-11-09T00:00:00Z"));
        assertThat(e.remarks())
                .contains("Grounds: قيادي")
                .contains("Renewal:")
                .contains("التنظيم: انصار الشريعة")
                .doesNotContain("***");
        assertThat(e.topics()).containsExactly(RiskTopic.SANCTION);
    }

    @Test
    void shouldReadRowsWithExcelDatesAndNoFamilyName() throws Exception {
        SanctionedEntity e = sample().get(3);
        assertThat(e.primaryName().fullName()).isEqualTo("سفيان بن فرج بلحاج");
        assertThat(e.datesOfBirth()).containsExactly(LocalDate.of(1998, 7, 3));
        assertThat(e.remarks()).doesNotContain("*****");
    }

    @Test
    void shouldKeepIdsStable() throws Exception {
        assertThat(sample())
                .extracting(SanctionedEntity::id)
                .containsExactlyElementsOf(sample().stream().map(SanctionedEntity::id).toList());
    }

    @Test
    void shouldFailOnOtherFiles() {
        assertThatThrownBy(() -> PROVIDER.parseResponse(new byte[] {1, 2}))
                .isInstanceOf(ListIngestionException.class);
    }
}
