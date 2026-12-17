package dev.sieve.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Keeps the Vert.x server's routes in step with {@code docs/api/routes.tsv}, the table both servers
 * are checked against, so a gap between the two servers is always written down.
 */
class ApiRoutesTest {

    private static final Pattern ROUTE =
            Pattern.compile("router\\.(get|post|put|delete)\\(\"([^\"]+)\"\\)");

    @Test
    void shouldServeExactlyTheRoutesTheTableListsForVertx() throws IOException {
        String source =
                Files.readString(
                        Path.of(
                                "src",
                                "main",
                                "java",
                                "dev",
                                "sieve",
                                "server",
                                "SieveServer.java"));
        Set<String> served = new TreeSet<>();
        Matcher matcher = ROUTE.matcher(source);
        while (matcher.find()) {
            served.add(
                    matcher.group(1).toUpperCase()
                            + " "
                            + matcher.group(2).replaceAll(":(\\w+)", "{$1}"));
        }

        Set<String> documented = new TreeSet<>();
        for (String line : Files.readAllLines(Path.of("..", "docs", "api", "routes.tsv"))) {
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            String[] cells = line.split("\t");
            if ("yes".equals(cells[3].strip())) {
                documented.add(cells[0].strip() + " " + cells[1].strip());
            }
        }

        assertThat(served).isNotEmpty().containsExactlyElementsOf(documented);
    }
}
