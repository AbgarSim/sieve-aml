package dev.sieve.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Holds the current snapshot and reloads it in the background once it is older than the refresh
 * interval, so a long-running server picks up each night's lists without a restart. Questions keep
 * being answered from the old snapshot until the new one is loaded and its matching indexes are
 * built, so a reload never makes screening wait.
 */
final class SieveData {

    private static final Logger log = LoggerFactory.getLogger(SieveData.class);

    /** How long a reload waits for the new snapshot's matching indexes before giving up. */
    private static final Duration INDEX_WAIT = Duration.ofMinutes(10);

    private final DataSource source;
    private final ObjectMapper mapper;
    private final Duration refresh;
    private final Clock clock;
    private final AtomicBoolean reloading = new AtomicBoolean();
    private volatile Snapshot snapshot;
    private volatile Instant loadedAt;

    SieveData(DataSource source, ObjectMapper mapper, Duration refresh, Clock clock) {
        this.source = Objects.requireNonNull(source, "source must not be null");
        this.mapper = Objects.requireNonNull(mapper, "mapper must not be null");
        this.refresh = Objects.requireNonNull(refresh, "refresh must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * The current snapshot, loading it on first use.
     *
     * @return the snapshot
     * @throws UncheckedIOException if no snapshot has loaded yet and loading fails
     */
    Snapshot current() {
        Snapshot loaded = snapshot;
        if (loaded == null) {
            synchronized (this) {
                if (snapshot == null) {
                    load(false);
                }
                return snapshot;
            }
        }
        if (Duration.between(loadedAt, clock.instant()).compareTo(refresh) > 0
                && reloading.compareAndSet(false, true)) {
            Thread.ofVirtual()
                    .name("sieve-mcp-reload")
                    .start(
                            () -> {
                                try {
                                    load(true);
                                } catch (RuntimeException e) {
                                    // Covers a failed download and indexes that never finished
                                    log.warn(
                                            "Reload failed, keeping the loaded data [error={}]",
                                            e.toString());
                                    loadedAt = clock.instant();
                                } finally {
                                    reloading.set(false);
                                }
                            });
        }
        return loaded;
    }

    /**
     * The snapshot answering now, without loading one or starting a reload.
     *
     * @return the snapshot, empty before the first load
     */
    Optional<Snapshot> loaded() {
        return Optional.ofNullable(snapshot);
    }

    /** Whether a snapshot is loaded and its matching indexes are built. */
    boolean isReady() {
        Snapshot loaded = snapshot;
        return loaded != null && loaded.isReady();
    }

    private void load(boolean waitForIndexes) {
        try {
            Snapshot fresh = Snapshot.load(source, mapper, snapshot);
            if (waitForIndexes && fresh != snapshot) {
                fresh.awaitReady(INDEX_WAIT.toMillis());
            }
            snapshot = fresh;
            loadedAt = clock.instant();
        } catch (IOException e) {
            throw new UncheckedIOException(
                    "Could not load Sieve data from " + source.location() + ": " + e.getMessage(),
                    e);
        }
    }
}
