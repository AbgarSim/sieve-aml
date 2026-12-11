package dev.sieve.events;

import dev.sieve.ingest.enforcement.EnforcementFeed;
import dev.sieve.ingest.media.GdeltBreachNews;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;

/**
 * Starts the live events service. Settings come from the environment:
 *
 * <ul>
 *   <li>{@code PORT} (default 8080)
 *   <li>{@code SIEVE_EVENTS_ORIGINS}: comma-separated sites allowed to read it from a browser
 *       (default {@code https://sieveaml.org,https://www.sieveaml.org,http://localhost:5173})
 *   <li>{@code SIEVE_EVENTS_NOTICES_SECONDS} (default 60), {@code SIEVE_EVENTS_DOJ_SECONDS} (60),
 *       {@code SIEVE_EVENTS_BIS_SECONDS} (300), {@code SIEVE_EVENTS_NEWS_SECONDS} (60): time
 *       between reads of each source; 0 turns a source off
 *   <li>{@code SIEVE_EVENTS_FEEDS_SECONDS} (default 120): official feeds (EU Council, UN, FCDO,
 *       OTSI); {@code SIEVE_EVENTS_NEWS_FEEDS_SECONDS} (default 120): news searches, unverified
 *   <li>{@code SIEVE_EVENTS_WINDOW_HOURS} (default 48): how long an item is kept
 * </ul>
 */
public final class EventsServer {

    static final String DEFAULT_ORIGINS =
            "https://sieveaml.org,https://www.sieveaml.org,http://localhost:5173";

    private EventsServer() {}

    /**
     * Runs until the process is stopped.
     *
     * @param args unused
     * @throws IOException if the port cannot be opened
     * @throws InterruptedException when stopped
     */
    public static void main(String[] args) throws IOException, InterruptedException {
        Map<String, String> env = System.getenv();
        Clock clock = Clock.systemUTC();
        Duration window = Duration.ofHours(number(env, "SIEVE_EVENTS_WINDOW_HOURS", 48));
        EventStore store = new EventStore(window, clock);
        EnforcementFeed.Fetcher fetcher = EnforcementFeed.http();

        List<Sources.Source> sources = new ArrayList<>();
        long notices = number(env, "SIEVE_EVENTS_NOTICES_SECONDS", 60);
        long doj = number(env, "SIEVE_EVENTS_DOJ_SECONDS", 60);
        long bis = number(env, "SIEVE_EVENTS_BIS_SECONDS", 300);
        long news = number(env, "SIEVE_EVENTS_NEWS_SECONDS", 60);
        if (notices > 0) {
            sources.add(Sources.notices(fetcher, Duration.ofSeconds(notices), clock));
        }
        if (doj > 0) {
            sources.add(Sources.doj(fetcher, Duration.ofSeconds(doj), clock));
        }
        if (bis > 0) {
            sources.add(Sources.bis(fetcher, Duration.ofSeconds(bis), clock));
        }
        if (news > 0) {
            sources.add(
                    Sources.gdelt(
                            new GdeltBreachNews(), Duration.ofSeconds(news), Duration.ofHours(24)));
        }

        long feeds = number(env, "SIEVE_EVENTS_FEEDS_SECONDS", 120);
        long newsFeeds = number(env, "SIEVE_EVENTS_NEWS_FEEDS_SECONDS", 120);
        for (Feeds.Spec spec :
                Feeds.defaults(
                        Duration.ofSeconds(Math.max(feeds, 1)),
                        Duration.ofSeconds(Math.max(newsFeeds, 1)))) {
            boolean isNews = spec.type() == LiveEvent.Type.NEWS;
            if ((isNews ? newsFeeds : feeds) > 0) {
                sources.add(Feeds.source(spec, fetcher, clock));
            }
        }

        Poller poller = new Poller(sources, store, clock);
        EventsHttp http =
                new EventsHttp(
                        (int) number(env, "PORT", 8080),
                        store,
                        poller,
                        origins(env.getOrDefault("SIEVE_EVENTS_ORIGINS", DEFAULT_ORIGINS)),
                        Duration.ofSeconds(20),
                        clock);
        CountDownLatch stopped = new CountDownLatch(1);
        Runtime.getRuntime()
                .addShutdownHook(
                        new Thread(
                                () -> {
                                    poller.close();
                                    http.close();
                                    stopped.countDown();
                                }));
        http.start();
        poller.start();
        stopped.await();
    }

    static Set<String> origins(String value) {
        Set<String> out = new LinkedHashSet<>();
        Arrays.stream(value.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .forEach(out::add);
        return out;
    }

    private static long number(Map<String, String> env, String name, long fallback) {
        String v = env.get(name);
        if (v == null || v.isBlank()) {
            return fallback;
        }
        try {
            return Long.parseLong(v.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(name + " must be a number, got " + v, e);
        }
    }
}
