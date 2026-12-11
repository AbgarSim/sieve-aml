package dev.sieve.events;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;

class EventsHttpTest {

    static final Instant NOW = Instant.parse("2026-12-11T21:00:00Z");

    /** A source that returns whatever the test puts in it. */
    static final class Fake implements Sources.Source {
        final List<LiveEvent> items = new CopyOnWriteArrayList<>();

        @Override
        public String name() {
            return "fake";
        }

        @Override
        public Duration interval() {
            return Duration.ofHours(1);
        }

        @Override
        public List<LiveEvent> read(boolean first) {
            return List.copyOf(items);
        }
    }

    @Test
    void shouldSendSnapshotThenNewItemsWhenStreaming() throws Exception {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        EventStore store = new EventStore(Duration.ofHours(48), clock);
        Fake fake = new Fake();
        fake.items.add(EventStoreTest.event("first", NOW));
        try (Poller poller = new Poller(List.of(fake), store, clock);
                EventsHttp http =
                        new EventsHttp(
                                0,
                                store,
                                poller,
                                Set.of("https://sieveaml.org"),
                                Duration.ofMillis(200),
                                clock)) {
            poller.pollAll();
            http.start();
            HttpClient client = HttpClient.newHttpClient();
            HttpResponse<InputStream> r =
                    client.send(
                            HttpRequest.newBuilder(
                                            URI.create(
                                                    "http://localhost:"
                                                            + http.port()
                                                            + "/events/stream"))
                                    .header("Origin", "https://sieveaml.org")
                                    .build(),
                            HttpResponse.BodyHandlers.ofInputStream());

            assertThat(r.statusCode()).isEqualTo(200);
            assertThat(r.headers().firstValue("Access-Control-Allow-Origin"))
                    .hasValue("https://sieveaml.org");
            List<String> lines = new ArrayList<>();
            try (BufferedReader in =
                    new BufferedReader(new InputStreamReader(r.body(), StandardCharsets.UTF_8))) {
                lines.addAll(readEvent(in));
                fake.items.add(EventStoreTest.event("second", NOW));
                poller.pollAll();
                List<String> next = readEvent(in);
                while (next.stream().allMatch(l -> l.startsWith(":"))) {
                    next = readEvent(in);
                }
                lines.addAll(next);
            }

            assertThat(lines).contains("event: snapshot", "event: item", "id: second");
            assertThat(String.join("\n", lines)).contains("\"id\":\"first\"");
        }
    }

    @Test
    void shouldAnswerJsonWithSourceStateWhenAsked() throws Exception {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        EventStore store = new EventStore(Duration.ofHours(48), clock);
        Fake fake = new Fake();
        fake.items.add(EventStoreTest.event("one", NOW));
        try (Poller poller = new Poller(List.of(fake), store, clock);
                EventsHttp http =
                        new EventsHttp(
                                0, store, poller, Set.of("*"), Duration.ofSeconds(1), clock)) {
            poller.pollAll();
            http.start();
            HttpResponse<String> r =
                    HttpClient.newHttpClient()
                            .send(
                                    HttpRequest.newBuilder(
                                                    URI.create(
                                                            "http://localhost:"
                                                                    + http.port()
                                                                    + "/events"))
                                            .build(),
                                    HttpResponse.BodyHandlers.ofString());

            assertThat(r.statusCode()).isEqualTo(200);
            assertThat(r.body())
                    .contains("\"items\":[{\"id\":\"one\"")
                    .contains("\"id\":\"fake\"")
                    .contains("\"lastOk\":\"2026-12-11T21:00:00Z\"");
        }
    }

    private static List<String> readEvent(BufferedReader in) throws Exception {
        List<String> lines = new ArrayList<>();
        String line;
        while ((line = in.readLine()) != null && !line.isEmpty()) {
            lines.add(line);
        }
        return lines;
    }
}
