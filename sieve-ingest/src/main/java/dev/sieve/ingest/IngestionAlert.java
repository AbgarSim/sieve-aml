package dev.sieve.ingest;

import dev.sieve.core.model.ListSource;
import java.time.Instant;
import java.util.Objects;

/**
 * Something about a list fetch that an operator should look at. The list's previous records stay
 * loaded when a fetch fails or drops sharply; a quality alert is raised on records that were
 * loaded.
 *
 * @param source the list
 * @param kind what happened
 * @param message what happened, in words
 * @param previousCount records the list had before this fetch
 * @param fetchedCount records this fetch returned; 0 when the fetch failed
 * @param at when it happened
 */
public record IngestionAlert(
        ListSource source,
        Kind kind,
        String message,
        int previousCount,
        int fetchedCount,
        Instant at) {

    /** What happened. */
    public enum Kind {
        /** The fetch or the parse failed. */
        FETCH_FAILED,
        /** The fetch returned far fewer records than the list had, or none. */
        SHARP_DROP,
        /** The list's records failed a data quality check (roadmap 4.5); they are loaded. */
        QUALITY_FAILED
    }

    /**
     * Compact constructor with validation.
     *
     * @throws NullPointerException if a value is {@code null}
     */
    public IngestionAlert {
        Objects.requireNonNull(source, "source must not be null");
        Objects.requireNonNull(kind, "kind must not be null");
        Objects.requireNonNull(message, "message must not be null");
        Objects.requireNonNull(at, "at must not be null");
    }
}
