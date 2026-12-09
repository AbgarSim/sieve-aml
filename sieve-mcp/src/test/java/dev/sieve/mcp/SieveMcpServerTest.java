package dev.sieve.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.modelcontextprotocol.server.McpSyncServer;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** The server end to end over its standard input and output, as an MCP client drives it. */
class SieveMcpServerTest {

    private final ObjectMapper mapper = SieveMcpServer.mapper();

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void shouldListToolsAndAnswerCallsOverStdio() throws Exception {
        PipedOutputStream clientOut = new PipedOutputStream();
        PipedInputStream serverIn = new PipedInputStream(clientOut, 1 << 16);
        PipedOutputStream serverOut = new PipedOutputStream();
        PipedInputStream clientIn = new PipedInputStream(serverOut, 1 << 20);
        SieveData data =
                new SieveData(
                        new DirectoryDataSource(SieveToolsTest.SAMPLE),
                        mapper,
                        Duration.ofHours(6),
                        Clock.systemUTC());
        McpSyncServer server = SieveMcpServer.start(data, mapper, serverIn, serverOut);
        BufferedReader reader =
                new BufferedReader(new InputStreamReader(clientIn, StandardCharsets.UTF_8));
        try {
            send(
                    clientOut,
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
            JsonNode init = response(reader, 1);
            assertThat(init.path("result").path("serverInfo").path("name").asText())
                    .isEqualTo("sieve");
            assertThat(init.path("result").path("instructions").asText()).contains("candidates");
            send(clientOut, Map.of("jsonrpc", "2.0", "method", "notifications/initialized"));

            send(clientOut, Map.of("jsonrpc", "2.0", "id", 2, "method", "tools/list"));
            JsonNode list = response(reader, 2);
            List<String> names = new ArrayList<>();
            list.path("result").path("tools").forEach(t -> names.add(t.path("name").asText()));
            assertThat(names)
                    .containsExactly(
                            "screen_name",
                            "screen_names",
                            "screen_wallet",
                            "get_entity",
                            "get_associations",
                            "list_sources",
                            "recent_changes",
                            "search_enforcement");
            assertThat(
                            list.path("result")
                                    .path("tools")
                                    .get(0)
                                    .path("annotations")
                                    .path("readOnlyHint")
                                    .asBoolean())
                    .isTrue();

            Map<String, Object> params = new HashMap<>();
            params.put("name", "screen_name");
            params.put("arguments", Map.of("name", "Viktor Dubrovin", "dateOfBirth", "1968"));
            send(
                    clientOut,
                    Map.of("jsonrpc", "2.0", "id", 3, "method", "tools/call", "params", params));
            JsonNode call = response(reader, 3);
            assertThat(call.path("result").path("isError").asBoolean()).isFalse();
            assertThat(call.path("result").path("structuredContent").path("candidates"))
                    .isNotEmpty();

            params.put("arguments", Map.of());
            send(
                    clientOut,
                    Map.of("jsonrpc", "2.0", "id", 4, "method", "tools/call", "params", params));
            JsonNode bad = response(reader, 4);
            assertThat(bad.path("result").path("isError").asBoolean()).isTrue();
            assertThat(bad.path("result").path("content").get(0).path("text").asText())
                    .contains("required property 'name'");

            send(
                    clientOut,
                    Map.of(
                            "jsonrpc",
                            "2.0",
                            "id",
                            5,
                            "method",
                            "resources/read",
                            "params",
                            Map.of("uri", SieveMcpServer.GUIDE_URI)));
            JsonNode guide = response(reader, 5);
            assertThat(guide.path("result").path("contents").get(0).path("text").asText())
                    .contains("name-only");
        } finally {
            server.closeGracefully();
        }
    }

    private void send(OutputStream out, Map<String, Object> message) throws Exception {
        out.write(mapper.writeValueAsBytes(message));
        out.write('\n');
        out.flush();
    }

    private JsonNode response(BufferedReader reader, int id) throws Exception {
        String line;
        while ((line = reader.readLine()) != null) {
            JsonNode node = mapper.readTree(line);
            if (node.path("id").asInt(-1) == id) {
                return node;
            }
        }
        throw new AssertionError("No response with id " + id);
    }
}
