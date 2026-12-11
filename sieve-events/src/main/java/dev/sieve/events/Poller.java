package dev.sieve.events;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Reads each source on its own interval and offers what it finds to the store. */
final class Poller implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(Poller.class);

    /**
     * How a source is doing.
     *
     * @param name the source
     * @param intervalSeconds time between reads
     * @param lastOk the last read that worked
     * @param lastError the last failure, if the last read failed
     * @param items what the source held at its last good read
     */
    record Status(
            String name,
            long intervalSeconds,
            Optional<Instant> lastOk,
            Optional<String> lastError,
            int items) {}

    private final List<Tracked> tracked = new ArrayList<>();
    private final EventStore store;
    private final Clock clock;
    private final ScheduledExecutorService executor;

    Poller(List<Sources.Source> sources, EventStore store, Clock clock) {
        this.store = Objects.requireNonNull(store, "store must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        sources.forEach(s -> tracked.add(new Tracked(s)));
        this.executor = Executors.newScheduledThreadPool(Math.max(1, sources.size()));
    }

    /** Starts reading every source now, then on its interval. */
    void start() {
        for (Tracked t : tracked) {
            executor.scheduleWithFixedDelay(
                    () -> poll(t), 0, t.source.interval().toSeconds(), TimeUnit.SECONDS);
        }
    }

    /** Reads one source once; failures are recorded, never thrown. */
    void poll(Tracked t) {
        try {
            List<LiveEvent> events = t.source.read(!t.everOk);
            List<LiveEvent> added = store.offer(events);
            synchronized (t) {
                t.everOk = true;
                t.lastOk = clock.instant();
                t.lastError = null;
                t.items = events.size();
            }
            if (!added.isEmpty()) {
                log.info("New live items [source={}, new={}]", t.source.name(), added.size());
            }
        } catch (Exception e) {
            synchronized (t) {
                t.lastError = String.valueOf(e.getMessage());
            }
            log.warn("Live source failed [source={}, reason={}]", t.source.name(), e.toString());
        }
    }

    /** Polls every source once, in order: for tests and a first fill. */
    void pollAll() {
        tracked.forEach(this::poll);
    }

    /** Each source's state. */
    List<Status> status() {
        List<Status> out = new ArrayList<>();
        for (Tracked t : tracked) {
            synchronized (t) {
                out.add(
                        new Status(
                                t.source.name(),
                                t.source.interval().toSeconds(),
                                Optional.ofNullable(t.lastOk),
                                Optional.ofNullable(t.lastError),
                                t.items));
            }
        }
        return out;
    }

    @Override
    public void close() {
        executor.shutdownNow();
    }

    static final class Tracked {
        final Sources.Source source;
        boolean everOk;
        Instant lastOk;
        String lastError;
        int items;

        Tracked(Sources.Source source) {
            this.source = source;
        }
    }
}
