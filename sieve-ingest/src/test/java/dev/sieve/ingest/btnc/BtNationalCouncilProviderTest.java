package dev.sieve.ingest.btnc;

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

class BtNationalCouncilProviderTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    // Twelve terms of the real first page (read 2026-12-19), split into two pages with the
    // pagination block set to match; a contact e-mail in one description is removed.
    private static byte[] resource(String name) throws IOException {
        try (InputStream in = BtNationalCouncilProviderTest.class.getResourceAsStream(name)) {
            return in.readAllBytes();
        }
    }

    private static List<SanctionedEntity> sample() throws IOException {
        return BtNationalCouncilProvider.parse(
                List.of(
                        MAPPER.readTree(resource("/bt_parliament_sample.json")),
                        MAPPER.readTree(resource("/bt_parliament_sample_page2.json"))));
    }

    @Test
    void shouldKeepMembersOfTheLatestTwoParliamentsWhenOlderTermsAreListed() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Tashi Wangyel",
                        "Sangay Dorji",
                        "Tashi Dorji",
                        "Anand Rai",
                        "Jigme Wangchuk");
        assertThat(entities).allSatisfy(e -> assertThat(e.id()).matches("bt-nc-[0-9a-f]{12}"));
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.nationalities()).containsExactly("BT"));
    }

    @Test
    void shouldDescribeTheSittingChairpersonWhenTheTermIsInTheLatestParliament()
            throws IOException {
        assertThat(sample().get(1).remarks())
                .isEqualTo(
                        "Chairperson of the National Council (Bhutan); dzongkhag: Chhukha; terms:"
                                + " 2023-2028 (chairperson)");
    }

    @Test
    void shouldMergeTermsIntoOneRecordWhenAMemberServedSeveral() throws IOException {
        assertThat(sample().get(4).remarks())
                .isEqualTo(
                        "Former deputy chairperson of the National Council (Bhutan); dzongkhag:"
                                + " Samdrup Jongkhar; terms: 2018-2023 (deputy chairperson),"
                                + " 2013-2018 (member), 2008-2013 (member)");
        assertThat(sample().get(0).remarks())
                .isEqualTo(
                        "Former eminent member of the National Council (Bhutan); terms: 2018-2023"
                                + " (eminent member), 2013-2018 (eminent member), 2008-2013"
                                + " (eminent member)");
    }

    @Test
    void shouldRequestTheFollowingPagesWhenThePageCountIsAboveOne() throws Exception {
        byte[] first = resource("/bt_parliament_sample.json");
        byte[] second = resource("/bt_parliament_sample_page2.json");
        List<String> queries = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/api/nc-members",
                exchange -> {
                    String query = exchange.getRequestURI().getRawQuery();
                    queries.add(String.valueOf(query));
                    byte[] body = "pagination%5Bpage%5D=2".equals(query) ? second : first;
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
                                    + "/api/nc-members");
            List<SanctionedEntity> entities =
                    new BtNationalCouncilProvider(uri, HttpClient.newHttpClient()).fetch();

            assertThat(entities).hasSize(5);
            assertThat(queries).contains("pagination%5Bpage%5D=2");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void shouldFailWhenTheAnswerHasNoMembers() throws IOException {
        JsonNode empty = MAPPER.readTree("{\"data\":[]}");

        assertThatThrownBy(() -> BtNationalCouncilProvider.parse(List.of(empty)))
                .isInstanceOf(ListIngestionException.class);
    }
}
