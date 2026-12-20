package dev.sieve.ingest.gasenat;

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
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;

class GaSenateProviderTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    // Seven posts of the real first page (read 2026-12-20), split into pages of five and two; the
    // career part of each profile, the guid, excerpt and _links blocks are left out.
    private static byte[] resource(String name) throws IOException {
        try (InputStream in = GaSenateProviderTest.class.getResourceAsStream(name)) {
            return in.readAllBytes();
        }
    }

    private static List<SanctionedEntity> sample() throws IOException {
        return GaSenateProvider.parse(
                List.of(
                        MAPPER.readTree(resource("/ga_senate_sample.json")),
                        MAPPER.readTree(resource("/ga_senate_sample_page2.json"))));
    }

    @Test
    void shouldReadEverySenatorWhenTwoPagesAreParsed() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "ga-sen-620",
                        "ga-sen-619",
                        "ga-sen-618",
                        "ga-sen-617",
                        "ga-sen-616",
                        "ga-sen-612",
                        "ga-sen-600");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.nationalities()).containsExactly("GA"));
    }

    @Test
    void shouldMapOfficeBirthPartyAndPhotoWhenTheProfileHasThem() throws IOException {
        SanctionedEntity m = sample().get(0);

        assertThat(m.primaryName().fullName()).isEqualTo("ZOMO YEBE Gabriel");
        assertThat(m.datesOfBirth()).containsExactly(LocalDate.of(1959, 11, 27));
        assertThat(m.placesOfBirth()).containsExactly("Oyem");
        assertThat(m.remarks())
                .isEqualTo(
                        "Senator of Gabon; legislature: sixieme-legislature; office: Président de"
                                + " la Commission des Affaires Economiques, de la Production et"
                                + " des Echanges; department: Ntem; province: woleu-ntem; party:"
                                + " Union Démocratique des Bâtisseurs (UDB); parliamentary group:"
                                + " Union Démocratique des Bâtisseurs (UDB)");
        assertThat(m.images())
                .singleElement()
                .satisfies(
                        i -> {
                            assertThat(i.url())
                                    .isEqualTo(
                                            "https://senat.ga/wp-content/uploads/2026/10/"
                                                    + "006ee2982a43-ZOMO_YEBE_Gabriel_portrait-"
                                                    + "removebg-preview-300x257-1.png");
                            assertThat(i.pageUrl())
                                    .isEqualTo("https://senat.ga/senateurs/zomo-yebe-gabriel/");
                        });
    }

    @Test
    void shouldLeaveOutNoneValuesWhenATransitionSenatorHasNoDepartment() throws IOException {
        SanctionedEntity m = sample().get(1);

        assertThat(m.remarks())
                .isEqualTo(
                        "Senator of Gabon; legislature: senat-de-la-transition; office: Premier"
                                + " Questeur du Sénat de la Transition; province: woleu-ntem;"
                                + " party: Union Nationale; parliamentary group: Partis"
                                + " Politiques");
    }

    @Test
    void shouldOmitTheOfficeWhenTheSenatorHoldsNone() throws IOException {
        SanctionedEntity m = sample().get(2);

        assertThat(m.remarks())
                .startsWith("Senator of Gabon; legislature: sixieme-legislature; department:");
        assertThat(sample().get(6).remarks()).doesNotContain("legislature:");
    }

    @Test
    void shouldRequestTheNextPageWhenAPageIsFull() throws Exception {
        byte[] first = resource("/ga_senate_sample.json");
        byte[] second = resource("/ga_senate_sample_page2.json");
        List<String> queries = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/wp-json/wp/v2/senateur",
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
                                    + "/wp-json/wp/v2/senateur?per_page=5");
            List<SanctionedEntity> entities =
                    new GaSenateProvider(uri, HttpClient.newHttpClient()).fetch();

            assertThat(entities).hasSize(7);
            assertThat(queries).contains("per_page=5&page=2").doesNotContain("per_page=5&page=3");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void shouldFailWhenTheAnswerHasNoSenators() throws IOException {
        JsonNode empty = MAPPER.readTree("[]".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> GaSenateProvider.parse(List.of(empty)))
                .isInstanceOf(ListIngestionException.class);
    }
}
