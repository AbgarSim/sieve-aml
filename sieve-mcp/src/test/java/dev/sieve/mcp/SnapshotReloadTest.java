package dev.sieve.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** How a long-running server reloads the data. */
class SnapshotReloadTest {

    private final ObjectMapper mapper = SieveMcpServer.mapper();

    @Test
    void shouldKeepTheLoadedSnapshotWhenTheSearchIndexIsUnchanged() throws IOException {
        DataSource source = new DirectoryDataSource(SieveToolsTest.SAMPLE);
        Snapshot first = Snapshot.load(source, mapper);

        assertThat(Snapshot.load(source, mapper, first)).isSameAs(first);
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void shouldSwapInNewDataOnlyOnceItIsIndexedWhenTheSearchIndexChanges(@TempDir Path dir)
            throws Exception {
        copySample(dir);
        SieveData data =
                new SieveData(
                        new DirectoryDataSource(dir), mapper, Duration.ZERO, Clock.systemUTC());
        Snapshot first = data.current();
        first.awaitReady(30_000);

        Path index = dir.resolve("search-index.json");
        Files.writeString(
                index,
                Files.readString(index)
                        .replaceFirst(
                                "\"generatedAt\"\\s*:\\s*\"[^\"]*\"", "\"generatedAt\":\"x\""));
        // The stale snapshot answers while the new one loads in the background
        assertThat(data.current()).isSameAs(first);
        Snapshot next = first;
        for (int i = 0; i < 300 && next == first; i++) {
            Thread.sleep(100);
            next = data.loaded().orElseThrow();
        }

        assertThat(next).isNotSameAs(first);
        assertThat(next.generatedAt()).isEqualTo("x");
        assertThat(next.isReady()).isTrue();
    }

    private static void copySample(Path target) throws IOException {
        try (var paths = Files.walk(SieveToolsTest.SAMPLE)) {
            for (Path p : paths.toList()) {
                Path to = target.resolve(SieveToolsTest.SAMPLE.relativize(p).toString());
                if (Files.isDirectory(p)) {
                    Files.createDirectories(to);
                } else {
                    Files.copy(p, to);
                }
            }
        }
    }
}
