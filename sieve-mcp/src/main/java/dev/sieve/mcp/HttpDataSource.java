package dev.sieve.mcp;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.zip.GZIPInputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Reads a snapshot published over HTTP, by default the one behind sieveaml.org, and keeps a copy of
 * every file it reads on disk.
 *
 * <p>A cached file younger than {@code maxAge} is used as it is. An older one is checked with its
 * ETag, so an unchanged file is not downloaded again. When the site cannot be reached, the cached
 * copy is used however old it is, so the server keeps working offline with the last data it saw.
 */
final class HttpDataSource implements DataSource {

    private static final Logger log = LoggerFactory.getLogger(HttpDataSource.class);

    private final URI base;
    private final Path cacheDir;
    private final Duration maxAge;
    private final HttpClient client;
    private final Clock clock;

    HttpDataSource(URI base, Path cacheDir, Duration maxAge, Clock clock) {
        Objects.requireNonNull(base, "base must not be null");
        String text = base.toString();
        this.base = URI.create(text.endsWith("/") ? text : text + "/");
        this.cacheDir =
                Objects.requireNonNull(cacheDir, "cacheDir must not be null")
                        .toAbsolutePath()
                        .normalize();
        this.maxAge = Objects.requireNonNull(maxAge, "maxAge must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.client =
                HttpClient.newBuilder()
                        .followRedirects(HttpClient.Redirect.NORMAL)
                        .connectTimeout(Duration.ofSeconds(20))
                        .build();
    }

    @Override
    public byte[] read(String path) throws IOException {
        Path cached = cacheDir.resolve(path).normalize();
        if (!cached.startsWith(cacheDir)) {
            throw new IOException("Path outside the data root: " + path);
        }
        Path etagFile = cached.resolveSibling(cached.getFileName() + ".etag");
        if (Files.exists(cached) && age(cached).compareTo(maxAge) < 0) {
            return Files.readAllBytes(cached);
        }
        try {
            return download(path, cached, etagFile);
        } catch (IOException e) {
            if (Files.exists(cached)) {
                log.warn(
                        "Download failed, using cached copy [path={}, error={}]",
                        path,
                        e.toString());
                return Files.readAllBytes(cached);
            }
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while downloading " + path, e);
        }
    }

    private byte[] download(String path, Path cached, Path etagFile)
            throws IOException, InterruptedException {
        HttpRequest.Builder request =
                HttpRequest.newBuilder(base.resolve(path))
                        .timeout(Duration.ofMinutes(5))
                        .header("Accept-Encoding", "gzip")
                        .header("User-Agent", "sieve-mcp");
        if (Files.exists(cached) && Files.exists(etagFile)) {
            request.header(
                    "If-None-Match", Files.readString(etagFile, StandardCharsets.UTF_8).trim());
        }
        long start = System.nanoTime();
        HttpResponse<byte[]> response =
                client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() == 304) {
            Files.setLastModifiedTime(cached, FileTime.from(clock.instant()));
            return Files.readAllBytes(cached);
        }
        if (response.statusCode() != 200) {
            throw new IOException("HTTP " + response.statusCode() + " for " + base.resolve(path));
        }
        byte[] body = response.body();
        if (response.headers()
                .firstValue("Content-Encoding")
                .filter(v -> v.equalsIgnoreCase("gzip"))
                .isPresent()) {
            try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(body))) {
                body = in.readAllBytes();
            }
        }
        Files.createDirectories(cached.getParent());
        Path tmp = Files.createTempFile(cached.getParent(), ".download", ".tmp");
        Files.write(tmp, body);
        Files.move(
                tmp, cached, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        var etag = response.headers().firstValue("ETag");
        if (etag.isPresent()) {
            Files.writeString(etagFile, etag.get(), StandardCharsets.UTF_8);
        } else {
            Files.deleteIfExists(etagFile);
        }
        log.info(
                "Downloaded [path={}, bytes={}, ms={}]",
                path,
                body.length,
                (System.nanoTime() - start) / 1_000_000);
        return body;
    }

    private Duration age(Path file) throws IOException {
        Instant modified = Files.getLastModifiedTime(file).toInstant();
        return Duration.between(modified, clock.instant());
    }

    @Override
    public String location() {
        return base.toString();
    }

    @Override
    public String siteUrl() {
        String text = base.toString();
        return text.endsWith("/data/") ? text.substring(0, text.length() - "data/".length()) : "";
    }
}
