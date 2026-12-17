package dev.sieve.ingest.md;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class MdTerrorProviderTest {

    private final MdTerrorProvider provider =
            new MdTerrorProvider(URI.create("https://example.invalid/"), HttpClient.newHttpClient());

    private static String row(String name) {
        return "<tr><td>" + name + "</td><td></td><td></td><td></td></tr>";
    }

    @Test
    void rowNumberIsNotLoadedAsName() throws Exception {
        String html = "<table>" + row("42") + row("Doe John") + "</table>";
        assertEquals(1, provider.parseResponse(html.getBytes(StandardCharsets.UTF_8)).size());
    }

    @Test
    void numericOnlyRowsYieldNoEntities() throws Exception {
        String html = "<table>" + row("1.") + row("2") + "</table>";
        assertEquals(0, provider.parseResponse(html.getBytes(StandardCharsets.UTF_8)).size());
    }
}
