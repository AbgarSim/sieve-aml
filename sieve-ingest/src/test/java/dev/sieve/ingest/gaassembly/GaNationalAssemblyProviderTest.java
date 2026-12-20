package dev.sieve.ingest.gaassembly;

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

class GaNationalAssemblyProviderTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    // Seven posts of the real first page (read 2026-12-20), split into pages of five and two; the
    // guid, meta, uagb author and _links blocks and all photo sizes but two are left out.
    private static byte[] resource(String name) throws IOException {
        try (InputStream in = GaNationalAssemblyProviderTest.class.getResourceAsStream(name)) {
            return in.readAllBytes();
        }
    }

    private static List<SanctionedEntity> sample() throws IOException {
        return GaNationalAssemblyProvider.parse(
                List.of(
                        MAPPER.readTree(resource("/ga_national_assembly_sample.json")),
                        MAPPER.readTree(resource("/ga_national_assembly_sample_page2.json"))));
    }

    @Test
    void shouldReadEveryDeputyWhenTwoPagesAreParsed() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "ga-an-2460",
                        "ga-an-2452",
                        "ga-an-2438",
                        "ga-an-2424",
                        "ga-an-2417",
                        "ga-an-2356",
                        "ga-an-2445");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.nationalities()).containsExactly("GA"));
        assertThat(entities)
                .allSatisfy(
                        e ->
                                assertThat(e.remarks())
                                        .isEqualTo(
                                                "Deputy of the National Assembly of Gabon;"
                                                        + " legislature: 14eme-legislature"));
    }

    @Test
    void shouldKeepThePhotoOnHttpsWhenTheApiGivesAnHttpLink() throws IOException {
        SanctionedEntity m = sample().get(0);

        assertThat(m.primaryName().fullName()).isEqualTo("KASSA MOUSSAVOU Fychou Chanelle");
        assertThat(m.images())
                .singleElement()
                .satisfies(
                        i -> {
                            assertThat(i.url())
                                    .isEqualTo(
                                            "https://www.assemblee-nationale.ga/wp-content/"
                                                    + "uploads/2026/02/IMG_4715-scaled.jpg");
                            assertThat(i.pageUrl())
                                    .isEqualTo(
                                            "https://www.assemblee-nationale.ga/depute/"
                                                    + "kassa-moussavou-fychou-chanelle/");
                        });
    }

    @Test
    void shouldDecodeTheNameAndSkipThePhotoWhenThePostHasNone() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(1).primaryName().fullName()).isEqualTo("N’NANG NTSEME Alexis");
        assertThat(entities.get(2).primaryName().fullName()).isEqualTo("POLO ép. PANDZOU Odette");
        assertThat(entities.get(3).primaryName().fullName()).isEqualTo("NGOUSSI MAYANGAH Fernand");
        assertThat(entities.get(3).images()).isEmpty();
    }

    @Test
    void shouldRequestTheNextPageWhenAPageIsFull() throws Exception {
        byte[] first = resource("/ga_national_assembly_sample.json");
        byte[] second = resource("/ga_national_assembly_sample_page2.json");
        List<String> queries = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/wp-json/wp/v2/depute",
                exchange -> {
                    String query = exchange.getRequestURI().getQuery();
                    queries.add(query);
                    byte[] body = query.endsWith("&page=2") ? second : first;
                    exchange.sendResponseHeaders(200, body.length);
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
                                    + "/wp-json/wp/v2/depute?per_page=5");
            List<SanctionedEntity> entities =
                    new GaNationalAssemblyProvider(uri, HttpClient.newHttpClient()).fetch();

            assertThat(entities).hasSize(7);
            assertThat(queries).contains("per_page=5&page=2").doesNotContain("per_page=5&page=3");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void shouldFailWhenTheAnswerHasNoDeputies() throws IOException {
        JsonNode empty = MAPPER.readTree("[]".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> GaNationalAssemblyProvider.parse(List.of(empty)))
                .isInstanceOf(ListIngestionException.class);
    }
}
