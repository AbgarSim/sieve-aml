package dev.sieve.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** The hosted server end to end over HTTP, as a remote MCP client drives it. */
class SieveHttpServerTest {

    private final ObjectMapper mapper = SieveMcpServer.mapper();
    private final HttpClient http =
            HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build();
    private SieveHttpServer server;

    @AfterEach
    void stop() throws Exception {
        if (server != null) {
            server.stop();
        }
    }

    private String start(int perMinute, int burst) throws Exception {
        SieveData data =
                new SieveData(
                        new DirectoryDataSource(SieveToolsTest.SAMPLE),
                        mapper,
                        Duration.ofHours(6),
                        Clock.systemUTC());
        server =
                SieveHttpServer.start(
                        data,
                        mapper,
                        new SieveHttpServer.Settings(0, perMinute, burst, 4, "Fly-Client-IP"));
        return "http://127.0.0.1:" + server.port();
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void shouldAnswerToolCallsOverStreamableHttp() throws Exception {
        String base = start(600, 100);
        awaitHealthy(base);

        HttpResponse<String> init =
                post(
                        base,
                        "1.2.3.4",
                        Map.of(
                                "jsonrpc",
                                "2.0",
                                "id",
                                1,
                                "method",
                                "initialize",
                                "params",
                                Map.of(
                                        "protocolVersion", "2025-11-25",
                                        "capabilities", Map.of(),
                                        "clientInfo", Map.of("name", "test", "version", "1"))));
        assertThat(init.statusCode()).isEqualTo(200);
        JsonNode initBody = mapper.readTree(init.body());
        assertThat(initBody.at("/result/serverInfo/name").asText()).isEqualTo("sieve");
        assertThat(initBody.at("/result/instructions").asText()).contains("never a verdict");

        JsonNode tools =
                mapper.readTree(
                        post(
                                        base,
                                        "1.2.3.4",
                                        Map.of("jsonrpc", "2.0", "id", 2, "method", "tools/list"))
                                .body());
        assertThat(tools.at("/result/tools").size()).isEqualTo(8);

        JsonNode screen =
                mapper.readTree(
                        post(
                                        base,
                                        "1.2.3.4",
                                        Map.of(
                                                "jsonrpc",
                                                "2.0",
                                                "id",
                                                3,
                                                "method",
                                                "tools/call",
                                                "params",
                                                Map.of(
                                                        "name",
                                                        "screen_name",
                                                        "arguments",
                                                        Map.of("name", "Viktor Dubrovin"))))
                                .body());
        assertThat(screen.at("/result/isError").asBoolean()).isFalse();
        assertThat(screen.at("/result/structuredContent/candidates/0/name").asText())
                .isEqualTo("Viktor Anatolyevich Dubrovin");

        JsonNode prompt =
                mapper.readTree(
                        post(
                                        base,
                                        "1.2.3.4",
                                        Map.of(
                                                "jsonrpc",
                                                "2.0",
                                                "id",
                                                4,
                                                "method",
                                                "prompts/get",
                                                "params",
                                                Map.of(
                                                        "name",
                                                        "screen_counterparty",
                                                        "arguments",
                                                        Map.of("name", "ACME Ltd"))))
                                .body());
        assertThat(prompt.at("/result/messages/0/content/text").asText()).contains("ACME Ltd");
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void shouldLimitEachClientsRateWhenItSendsTooMany() throws Exception {
        String base = start(1, 2);
        Map<String, Object> ping = Map.of("jsonrpc", "2.0", "id", 1, "method", "ping");

        assertThat(post(base, "5.5.5.5", ping).statusCode()).isEqualTo(200);
        assertThat(post(base, "5.5.5.5", ping).statusCode()).isEqualTo(200);
        HttpResponse<String> limited = post(base, "5.5.5.5", ping);
        assertThat(limited.statusCode()).isEqualTo(429);
        assertThat(limited.headers().firstValue("Retry-After")).isPresent();
        assertThat(mapper.readTree(limited.body()).at("/error/message").asText())
                .contains("Too many requests");
        // Another client is not held back
        assertThat(post(base, "6.6.6.6", ping).statusCode()).isEqualTo(200);
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void shouldAnswerBrowserPreflightWhenAskedFromAnotherOrigin() throws Exception {
        String base = start(60, 20);
        HttpResponse<String> preflight =
                http.send(
                        HttpRequest.newBuilder(URI.create(base + "/mcp"))
                                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                                .header("Origin", "https://inspector.example")
                                .header("Access-Control-Request-Method", "POST")
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        assertThat(preflight.statusCode()).isEqualTo(204);
        assertThat(preflight.headers().firstValue("Access-Control-Allow-Origin")).contains("*");
    }

    private void awaitHealthy(String base) throws Exception {
        for (int i = 0; i < 200; i++) {
            HttpResponse<String> health =
                    http.send(
                            HttpRequest.newBuilder(URI.create(base + "/health")).build(),
                            HttpResponse.BodyHandlers.ofString());
            if (health.statusCode() == 200) {
                JsonNode body = mapper.readTree(health.body());
                assertThat(body.path("status").asText()).isEqualTo("ok");
                assertThat(body.path("records").asInt()).isPositive();
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("The server never became healthy");
    }

    private HttpResponse<String> post(String base, String client, Map<String, Object> body)
            throws Exception {
        return http.send(
                HttpRequest.newBuilder(URI.create(base + "/mcp"))
                        .header("Content-Type", "application/json")
                        .header("Accept", "application/json, text/event-stream")
                        .header("Fly-Client-IP", client)
                        .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }
}
