package dev.sieve.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HttpDataSourceTest {

    @TempDir Path cache;

    private HttpServer server;
    private final AtomicInteger downloads = new AtomicInteger();
    private final AtomicInteger notModified = new AtomicInteger();
    private volatile String body = "{\"v\":1}";

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/data/",
                exchange -> {
                    String etag = "\"" + body.hashCode() + "\"";
                    if (!exchange.getRequestURI().getPath().endsWith("/sources.json")) {
                        exchange.sendResponseHeaders(404, -1);
                        exchange.close();
                        return;
                    }
                    if (etag.equals(exchange.getRequestHeaders().getFirst("If-None-Match"))) {
                        notModified.incrementAndGet();
                        exchange.sendResponseHeaders(304, -1);
                        exchange.close();
                        return;
                    }
                    downloads.incrementAndGet();
                    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("ETag", etag);
                    exchange.sendResponseHeaders(200, bytes.length);
                    try (OutputStream out = exchange.getResponseBody()) {
                        out.write(bytes);
                    }
                });
        server.start();
    }

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    private URI base() {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/data/");
    }

    @Test
    void shouldUseCachedCopyWhileFresh() throws IOException {
        HttpDataSource source =
                new HttpDataSource(base(), cache, Duration.ofHours(1), Clock.systemUTC());

        source.read("sources.json");
        byte[] again = source.read("sources.json");

        assertThat(new String(again, StandardCharsets.UTF_8)).isEqualTo("{\"v\":1}");
        assertThat(downloads.get()).isEqualTo(1);
    }

    @Test
    void shouldRevalidateWithEtagWhenStale() throws IOException {
        Clock later = Clock.fixed(Instant.now().plus(Duration.ofHours(2)), ZoneOffset.UTC);
        new HttpDataSource(base(), cache, Duration.ofHours(1), Clock.systemUTC())
                .read("sources.json");

        new HttpDataSource(base(), cache, Duration.ofHours(1), later).read("sources.json");
        assertThat(notModified.get()).isEqualTo(1);

        body = "{\"v\":2}";
        Clock evenLater = Clock.fixed(Instant.now().plus(Duration.ofHours(5)), ZoneOffset.UTC);
        byte[] fresh =
                new HttpDataSource(base(), cache, Duration.ofHours(1), evenLater)
                        .read("sources.json");
        assertThat(new String(fresh, StandardCharsets.UTF_8)).isEqualTo("{\"v\":2}");
        assertThat(downloads.get()).isEqualTo(2);
    }

    @Test
    void shouldFallBackToCachedCopyWhenSiteIsDown() throws IOException {
        URI base = base();
        new HttpDataSource(base, cache, Duration.ofHours(1), Clock.systemUTC())
                .read("sources.json");
        server.stop(0);
        server = null;

        Clock later = Clock.fixed(Instant.now().plus(Duration.ofHours(2)), ZoneOffset.UTC);
        byte[] cached =
                new HttpDataSource(base, cache, Duration.ofHours(1), later).read("sources.json");

        assertThat(new String(cached, StandardCharsets.UTF_8)).isEqualTo("{\"v\":1}");
    }

    @Test
    void shouldFailWhenFileMissingAndNothingCached() {
        HttpDataSource source =
                new HttpDataSource(base(), cache, Duration.ofHours(1), Clock.systemUTC());

        assertThatThrownBy(() -> source.read("news.json"))
                .isInstanceOf(IOException.class)
                .hasMessageStartingWith("HTTP 404");
    }

    @Test
    void shouldRefusePathsOutsideTheRoot() {
        HttpDataSource source =
                new HttpDataSource(base(), cache, Duration.ofHours(1), Clock.systemUTC());

        assertThatThrownBy(() -> source.read("../../etc/passwd")).isInstanceOf(IOException.class);
    }

    @Test
    void shouldLinkToSiteWhenDataUnderDataFolder() {
        HttpDataSource source =
                new HttpDataSource(
                        URI.create("https://sieveaml.org/data/"),
                        cache,
                        Duration.ofHours(1),
                        Clock.systemUTC());

        assertThat(source.siteUrl()).isEqualTo("https://sieveaml.org/");
    }
}
