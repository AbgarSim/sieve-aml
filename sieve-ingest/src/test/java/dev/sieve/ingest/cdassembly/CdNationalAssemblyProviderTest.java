package dev.sieve.ingest.cdassembly;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;

class CdNationalAssemblyProviderTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    // The ten posts of the real first page (read 2026-12-19), split into two pages of five; the
    // yoast_head HTML, the schema graph and the _links block of each post are left out.
    private static byte[] resource(String name) throws IOException {
        try (InputStream in = CdNationalAssemblyProviderTest.class.getResourceAsStream(name)) {
            return in.readAllBytes();
        }
    }

    private static List<SanctionedEntity> sample() throws IOException {
        return CdNationalAssemblyProvider.parse(
                List.of(
                        MAPPER.readTree(resource("/cd_national_assembly_sample.json")),
                        MAPPER.readTree(resource("/cd_national_assembly_sample_page2.json"))));
    }

    @Test
    void shouldReadEveryDeputyWhenTwoPagesAreParsed() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "cd-an-14603",
                        "cd-an-14564",
                        "cd-an-14561",
                        "cd-an-14558",
                        "cd-an-14546",
                        "cd-an-13889",
                        "cd-an-13870",
                        "cd-an-13833",
                        "cd-an-13831",
                        "cd-an-13830");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.nationalities()).containsExactly("CD"));
    }

    @Test
    void shouldMapADeputyWithPhotoWhenThePostHasOne() throws IOException {
        SanctionedEntity m = sample().get(0);

        assertThat(m.primaryName().fullName()).isEqualTo("Muzito Khenza Randall");
        assertThat(m.remarks())
                .isEqualTo(
                        "Deputy of the National Assembly (DR Congo); legislature 2024-2028;"
                                + " mandate: en-cours; constituency: kikwit-ville (kwilu)");
        assertThat(m.images())
                .singleElement()
                .satisfies(
                        i -> {
                            assertThat(i.url())
                                    .isEqualTo(
                                            "https://assembleenationale.cd/wp-content/uploads/"
                                                    + "2026/03/97378.jpg");
                            assertThat(i.pageUrl())
                                    .isEqualTo(
                                            "https://assembleenationale.cd/deputes/"
                                                    + "muzito-khenza-randall/");
                        });
    }

    @Test
    void shouldDecodeEntitiesAndMarkSubstitutesWhenTheFunctionSaysSo() throws IOException {
        SanctionedEntity m = sample().get(2);

        assertThat(m.primaryName().fullName()).isEqualTo("N’Sele Zinga Julhy");
        assertThat(m.remarks())
                .startsWith("Substitute deputy (suppléant) of the National Assembly (DR Congo);");
        assertThat(m.images()).isEmpty();
        assertThat(sample().get(6).remarks()).endsWith("; parliamentary group: president");
        assertThat(sample().get(3).remarks())
                .isEqualTo(
                        "Substitute deputy (suppléant) of the National Assembly (DR Congo);"
                                + " constituency: lukunga (kinshasa)");
    }

    @Test
    void shouldRequestTheNextPageWhenAPageIsFull() throws Exception {
        byte[] first = resource("/cd_national_assembly_sample.json");
        byte[] second = resource("/cd_national_assembly_sample_page2.json");
        byte[] invalid =
                "{\"code\":\"rest_post_invalid_page_number\"}".getBytes(StandardCharsets.UTF_8);
        List<String> queries = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/wp-json/wp/v2/deputes",
                exchange -> {
                    String query = exchange.getRequestURI().getQuery();
                    queries.add(query);
                    int status = query.endsWith("&page=3") ? 400 : 200;
                    byte[] body =
                            status == 400 ? invalid : query.endsWith("&page=2") ? second : first;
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
                                    + "/wp-json/wp/v2/deputes?per_page=5");
            List<SanctionedEntity> entities =
                    new CdNationalAssemblyProvider(uri, HttpClient.newHttpClient()).fetch();

            assertThat(entities).hasSize(10);
            assertThat(queries).contains("per_page=5&page=2", "per_page=5&page=3");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void shouldFailWhenTheAnswerHasNoDeputies() throws IOException {
        JsonNode empty = MAPPER.readTree("[]");

        assertThatThrownBy(() -> CdNationalAssemblyProvider.parse(List.of(empty)))
                .isInstanceOf(ListIngestionException.class);
    }
}
