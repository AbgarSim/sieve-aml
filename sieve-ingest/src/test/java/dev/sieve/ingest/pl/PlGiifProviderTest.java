package dev.sieve.ingest.pl;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class PlGiifProviderTest {

    private static final URI PAGE = URI.create("https://www.gov.pl/web/finanse/lista");

    @Test
    void shouldFollowTheXlsxLinkNotThePdf() throws Exception {
        String html = new String(resource("pl_giif_page.html"), StandardCharsets.UTF_8);

        assertThat(PlGiifProvider.xlsxLink(html, PAGE))
                .contains(
                        URI.create(
                                "https://www.gov.pl/attachment/56238b34-8a26-4431-a05a-e1d039f0defa"));
    }

    @Test
    void shouldFindNoLinkOnAnUnrelatedPage() {
        assertThat(PlGiifProvider.xlsxLink("<html><a href=\"/x\">x</a></html>", PAGE)).isEmpty();
    }

    @Test
    void shouldReadThePeopleOnTheList() throws Exception {
        List<SanctionedEntity> entities = parse();

        assertThat(entities).hasSize(2);
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.listSource()).isEqualTo(ListSource.PL_GIIF);
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.id()).startsWith("pl-giif-");
                        });
    }

    @Test
    void shouldReadNamesAliasesAndDates() throws Exception {
        SanctionedEntity first = parse().get(0);

        assertThat(first.primaryName().fullName()).isEqualTo("Abdallah Makki Muslih al-Rufay’i");
        assertThat(first.primaryName().familyName()).isEqualTo("al-Rufay’i");
        assertThat(first.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly(
                        "‘Abdallah Makki Muslih Mahdi al-Rafi’i", "Abu Khadijah", "Abu Musab");
        assertThat(first.datesOfBirth()).containsExactly(LocalDate.of(1991, 1, 1));
        assertThat(first.placesOfBirth())
                .containsExactly("Balad District, Salah ad Din Province, Republika Iraku");
        assertThat(first.listedDate()).isEqualTo(Instant.parse("2023-09-26T00:00:00Z"));
        assertThat(first.remarks())
                .contains("narodowość: iracka", "Listing basis: GIIF decision IF9.720.13.2023");
        assertThat(first.programs().get(0).code()).isEqualTo("PL GIIF art. 118(1)(2)");
    }

    @Test
    void shouldReadDatesInBothForms() {
        assertThat(PlGiifProvider.date("26.09.2023 r.")).isEqualTo(LocalDate.of(2023, 9, 26));
        assertThat(PlGiifProvider.date("1982 r.")).isEqualTo(LocalDate.of(1982, 1, 1));
        assertThat(PlGiifProvider.date("brak")).isNull();
    }

    @Test
    void shouldSplitLetteredItems() {
        assertThat(
                        PlGiifProvider.items(
                                "a) Abu Bilal al-Minuki\nb) Abubakar Mainok\nc) Abor Mainok"))
                .containsExactly("Abu Bilal al-Minuki", "Abubakar Mainok", "Abor Mainok");
        assertThat(PlGiifProvider.items("Jan Kowalski")).containsExactly("Jan Kowalski");
        assertThat(PlGiifProvider.items(null)).isEmpty();
    }

    private static List<SanctionedEntity> parse() throws Exception {
        PlGiifProvider provider = new PlGiifProvider(PAGE, HttpClient.newHttpClient());
        return provider.parseResponse(resource("pl_giif_sample.xlsx"));
    }

    private static byte[] resource(String name) throws Exception {
        try (InputStream in = PlGiifProviderTest.class.getResourceAsStream("/" + name)) {
            return in.readAllBytes();
        }
    }
}
