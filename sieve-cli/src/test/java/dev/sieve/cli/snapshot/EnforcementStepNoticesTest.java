package dev.sieve.cli.snapshot;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.sieve.ingest.enforcement.EnforcementFeed;
import dev.sieve.ingest.enforcement.RegulatorNotices;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EnforcementStepNoticesTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void shouldKeepEarlierNoticesWhenAPublisherFailsAndDropOldOnes(@TempDir Path dir)
            throws Exception {
        Path file = dir.resolve(EnforcementStep.FILE);
        Files.writeString(
                file,
                """
                {"notices":[
                 {"source":"FINCEN","date":"2026-11-20","title":"FIN-2026-A004","url":"https://f/1",
                  "kind":"advisory","programs":["North Korea"],"targets":["KP"]},
                 {"source":"OFAC","date":"2026-12-09","title":"Russia-related Designations","url":"https://o/1",
                  "programs":["Russia"],"targets":["RU"]},
                 {"source":"OFAC","date":"2025-11-01","title":"Too old","url":"https://o/old",
                  "programs":[],"targets":[]}
                ]}
                """);
        RegulatorNotices.Notice tonight =
                new RegulatorNotices.Notice(
                        "OFAC",
                        LocalDate.of(2026, 12, 10),
                        "Iran-related Designations",
                        "https://o/2",
                        "recent_action",
                        List.of("Iran"),
                        List.of("IR"));
        EnforcementFeed.Fetcher none =
                uri -> {
                    throw new java.io.IOException("offline");
                };
        EnforcementStep step =
                new EnforcementStep(
                        new EnforcementFeed(none, 2026),
                        List::of,
                        () ->
                                List.of(
                                        new RegulatorNotices.SourceResult(
                                                "OFAC", List.of(tonight), Optional.empty()),
                                        new RegulatorNotices.SourceResult(
                                                "FINCEN", List.of(), Optional.of("HTTP 403"))),
                        Clock.fixed(Instant.parse("2026-12-11T03:00:00Z"), ZoneOffset.UTC));
        ObjectNode root = MAPPER.createObjectNode();

        step.writeNotices(root, file);

        JsonNode notices = root.path("notices");
        assertThat(notices).hasSize(3);
        assertThat(notices.get(0).path("url").asText()).isEqualTo("https://o/2");
        assertThat(notices.get(1).path("url").asText()).isEqualTo("https://o/1");
        assertThat(notices.get(2).path("source").asText()).isEqualTo("FINCEN");
        assertThat(notices.get(2).path("targets").get(0).asText()).isEqualTo("KP");
        assertThat(root.path("noticeSources").get(1).path("status").asText()).isEqualTo("FAILED");
        assertThat(step.noticeCount()).isEqualTo(3);
    }
}
