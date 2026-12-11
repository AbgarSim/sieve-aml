package dev.sieve.events;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.ingest.enforcement.EnforcementFeed;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class SourcesTest {

    static final Instant NOW = Instant.parse("2026-12-11T21:00:00Z");

    @Test
    void shouldKeepOnlyRecentDojReleasesWhenReadingTheNewestPage() throws Exception {
        long today = Instant.parse("2026-12-11T15:00:00Z").getEpochSecond();
        long lastMonth = Instant.parse("2026-11-02T15:00:00Z").getEpochSecond();
        String json =
                """
                {"results": [
                  {"title": "Businessman Charged with Evading Russia Sanctions", "url": "https://www.justice.gov/a", "date": "%d"},
                  {"title": "Exporter Pleads Guilty to Violating Iran Sanctions", "url": "https://www.justice.gov/b", "date": "%d"},
                  {"title": "Sanctions conference held", "url": "https://www.justice.gov/c", "date": "%d"}
                ]}
                """
                        .formatted(today, lastMonth, today);
        EnforcementFeed.Fetcher fetcher = uri -> json.getBytes(StandardCharsets.UTF_8);

        List<LiveEvent> events =
                Sources.doj(fetcher, Duration.ofMinutes(1), Clock.fixed(NOW, ZoneOffset.UTC))
                        .read(true);

        assertThat(events).hasSize(1);
        LiveEvent e = events.get(0);
        assertThat(e.type()).isEqualTo(LiveEvent.Type.ENFORCEMENT);
        assertThat(e.source()).isEqualTo("DOJ");
        assertThat(e.url()).isEqualTo("https://www.justice.gov/a");
        assertThat(e.seeded()).isTrue();
        assertThat(e.verified()).isTrue();
        assertThat(e.targets()).contains("RU");
    }
}
