package dev.sieve.ingest.auvicparl;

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
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;

class AuVicParliamentProviderTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    // Six members of the real answer (read 2026-12-19), split into two pages of four with
    // totalMatching and pageSize set to match; the filter lists are left out.
    private static byte[] resource(String name) throws IOException {
        try (InputStream in = AuVicParliamentProviderTest.class.getResourceAsStream(name)) {
            return in.readAllBytes();
        }
    }

    private static List<SanctionedEntity> sample() throws IOException {
        List<JsonNode> pages =
                List.of(
                        MAPPER.readTree(resource("/au_vic_parliament_sample.json")),
                        MAPPER.readTree(resource("/au_vic_parliament_sample_page2.json")));
        return AuVicParliamentProvider.parse(pages);
    }

    @Test
    void shouldReadEveryMemberWhenTwoPagesAreParsed() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "au-vic-1309e9a3-c74d-44bb-a1e2-704a5ba87b1e",
                        "au-vic-3254c473-0104-4fe0-aff7-1e6f921d8f3e",
                        "au-vic-f5f71b4f-50f7-448c-9035-abeb144aacb5",
                        "au-vic-143aea25-25e9-46f3-b4c9-429f02564ef0",
                        "au-vic-252145b4-5ad9-4d64-a7cd-1e8697c1f646",
                        "au-vic-c49366df-f510-407a-9975-acfa98ea2dbe");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.nationalities()).containsExactly("AU"));
    }

    @Test
    void shouldListMinistriesWhenTheMemberHoldsThem() throws IOException {
        SanctionedEntity m = sample().get(1);

        assertThat(m.primaryName().fullName()).isEqualTo("Matthew Guy");
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the Legislative Assembly (Victoria, Australia) for Bulleen;"
                                + " party: Liberal Party; Minister for Transport; Minister for"
                                + " Ports and Freight; Minister for Local Government");
        assertThat(m.images())
                .singleElement()
                .satisfies(
                        i -> {
                            assertThat(i.url())
                                    .startsWith(
                                            "https://www.parliament.vic.gov.au/4af825/"
                                                    + "contentassets/");
                            assertThat(i.pageUrl())
                                    .isEqualTo(
                                            "https://www.parliament.vic.gov.au/members/"
                                                    + "matthew-guy/");
                        });
    }

    @Test
    void shouldReadACouncilMemberWithoutPhotoWhenNoneIsGiven() throws IOException {
        SanctionedEntity m = sample().get(3);

        assertThat(m.remarks())
                .startsWith(
                        "Member of the Legislative Council (Victoria, Australia) for South-Eastern"
                                + " Metropolitan; party: The Australian Greens - Victoria;");
        assertThat(m.images()).isEmpty();
    }

    @Test
    void shouldRequestTheFollowingPagesWhenTotalExceedsThePageSize() throws Exception {
        byte[] first = resource("/au_vic_parliament_sample.json");
        byte[] second = resource("/au_vic_parliament_sample_page2.json");
        List<String> queries = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/api/search/members",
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
                                    + "/api/search/members?member-status=current&pageSize=4");
            List<SanctionedEntity> entities =
                    new AuVicParliamentProvider(uri, HttpClient.newHttpClient()).fetch();

            assertThat(entities).hasSize(6);
            assertThat(queries).contains("member-status=current&pageSize=4&page=2");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void shouldFailWhenTheAnswerHasNoMembers() {
        assertThatThrownBy(
                        () ->
                                AuVicParliamentProvider.parse(
                                        List.of(MAPPER.readTree("{\"result\":{\"hits\":[]}}"))))
                .isInstanceOf(ListIngestionException.class);
    }
}
