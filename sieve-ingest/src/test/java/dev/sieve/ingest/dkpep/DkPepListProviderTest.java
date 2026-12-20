package dev.sieve.ingest.dkpep;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;

class DkPepListProviderTest {

    // The links as the PEP list page of 2026-12-19 gives them.
    private static final String PAGE =
            "<a href=\"/Media/639112535278321035/pep_listen.xlsx\">PEP-liste</a>"
                    + "<a href=\"/Media/639112535890131424/pep_listen-faeroeerne.xlsx\">PEP-liste"
                    + " for Færøerne</a>"
                    + "<a href=\"/Media/639112535618952647/pep_listen-groenland.xlsx\">PEP-liste"
                    + " for Grønland</a>";

    // The real workbook of 16 December 2026 cut to fifteen rows of the current PEPs (headings
    // included) and three rows of the former PEPs.
    private static byte[] workbook() throws IOException {
        try (InputStream in =
                DkPepListProviderTest.class.getResourceAsStream("/dk_pep_list_sample.xlsx")) {
            return in.readAllBytes();
        }
    }

    private static List<SanctionedEntity> sample() throws IOException {
        return new DkPepListProvider(URI.create("http://localhost/"), HttpClient.newHttpClient())
                .parseResponse(workbook());
    }

    @Test
    void shouldReadCurrentAndFormerPepsWhenParsingTheWorkbook() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Mette Frederiksen",
                        "Jeppe Bruus Christensen",
                        "Sophie Hæstorp Andersen",
                        "Inge Kjær Andersen",
                        "Christine Antorini",
                        "Niels Gotfredsen",
                        "Torben Thyregod",
                        "Jens Christiansen");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.id()).startsWith("dk-pep-"));
        assertThat(entities).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
    }

    @Test
    void shouldMergeListingsUnderTheirHeadingsWhenThePersonIsListedSeveralTimes()
            throws IOException {
        SanctionedEntity m = sample().get(0);

        assertThat(m.primaryName().givenName()).isEqualTo("Mette");
        assertThat(m.primaryName().familyName()).isEqualTo("Frederiksen");
        assertThat(m.datesOfBirth()).containsExactly(LocalDate.of(1977, 11, 19));
        assertThat(m.listedDate()).isEqualTo(Instant.parse("2017-12-29T00:00:00Z"));
        assertThat(m.remarks())
                .isEqualTo(
                        "Politically exposed person on Finanstilsynet's PEP list (Denmark):"
                                + " Statschef, regeringschef, minister, viceminister eller"
                                + " assisterende minister og særlig rådgiver for en minister:"
                                + " Statsminister; Medlemmer af Folketinget: Socialdemokratiet;"
                                + " Medlemmer af partiernes styrelsesorganer: Socialdemokratiet");
    }

    @Test
    void shouldUseTheSubheadingAndSkipPlaceholderRowsWhenTheSectionHasOne() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(4).remarks())
                .endsWith("(Denmark): Statsejede virksomheder: DR, bestyrelse");
        assertThat(entities)
                .noneSatisfy(e -> assertThat(e.primaryName().fullName()).contains("Ingen"));
    }

    @Test
    void shouldKeepTheRemovalDateWhenThePersonIsAFormerPep() throws IOException {
        SanctionedEntity m = sample().get(6);

        assertThat(m.datesOfBirth()).containsExactly(LocalDate.of(1963, 10, 1));
        assertThat(m.listedDate()).isNull();
        assertThat(m.remarks())
                .isEqualTo(
                        "Politically exposed person on Finanstilsynet's PEP list (Denmark): former"
                                + " PEP: Energinet, direktion (removed from the list on"
                                + " 2026-01-02)");
    }

    @Test
    void shouldFindTheWorkbookOfEachTerritoryWhenThePageLinksThree() {
        Map<String, String> links = DkPepListProvider.links(PAGE);

        assertThat(links)
                .containsExactly(
                        Map.entry("Denmark", "/Media/639112535278321035/pep_listen.xlsx"),
                        Map.entry(
                                "Faroe Islands",
                                "/Media/639112535890131424/pep_listen-faeroeerne.xlsx"),
                        Map.entry(
                                "Greenland",
                                "/Media/639112535618952647/pep_listen-groenland.xlsx"));
        assertThat(DkPepListProvider.links("<html></html>")).isEmpty();
    }

    @Test
    void shouldReadTheDanishListAndSkipOtherListsWhenTheyCannotBeRead() throws Exception {
        byte[] page = PAGE.getBytes(StandardCharsets.UTF_8);
        byte[] main = workbook();
        List<String> paths = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/",
                exchange -> {
                    String path = exchange.getRequestURI().getPath();
                    paths.add(path);
                    int status = path.endsWith("groenland.xlsx") ? 404 : 200;
                    byte[] body =
                            path.equals("/lovgivning/pep-listen")
                                    ? page
                                    : path.endsWith("/pep_listen.xlsx")
                                            ? main
                                            : "not a workbook".getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(status, body.length);
                    try (OutputStream out = exchange.getResponseBody()) {
                        out.write(body);
                    }
                });
        server.start();
        try {
            URI uri =
                    URI.create(
                            "http://127.0.0.1:"
                                    + server.getAddress().getPort()
                                    + "/lovgivning/pep-listen");
            List<SanctionedEntity> entities =
                    new DkPepListProvider(uri, HttpClient.newHttpClient()).fetch();

            assertThat(entities).hasSize(8);
            assertThat(paths)
                    .contains(
                            "/Media/639112535278321035/pep_listen.xlsx",
                            "/Media/639112535890131424/pep_listen-faeroeerne.xlsx",
                            "/Media/639112535618952647/pep_listen-groenland.xlsx");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void shouldFailWhenTheBodyIsNotAWorkbook() {
        DkPepListProvider provider =
                new DkPepListProvider(URI.create("http://localhost/"), HttpClient.newHttpClient());

        assertThatThrownBy(
                        () ->
                                provider.parseResponse(
                                        "<html></html>".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
