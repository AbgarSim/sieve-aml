package dev.sieve.ingest.dataset;

import com.fasterxml.jackson.annotation.JsonIgnore;
import dev.sieve.core.model.ListSource;
import java.time.Instant;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * One numbered version of the loaded data: what a refresh added, changed and removed.
 *
 * @param number the version number, counting from 1
 * @param createdAt when the refresh finished
 * @param totalEntities records loaded after the refresh
 * @param contentDigest a digest of every record's content after the refresh (16 hex digits); two
 *     versions with the same digest hold the same data
 * @param sources what changed per list; lists that did not change are left out
 */
public record DatasetVersion(
        long number,
        Instant createdAt,
        int totalEntities,
        String contentDigest,
        Map<ListSource, SourceChange> sources) {

    /**
     * What changed on one list.
     *
     * @param entities records of the list after the refresh
     * @param added ids of records new to the list
     * @param changed ids of records whose content changed
     * @param removed ids of records the list no longer holds
     */
    public record SourceChange(
            int entities, List<String> added, List<String> changed, List<String> removed) {

        /** Compact constructor with defensive copies. */
        public SourceChange {
            added = added == null ? List.of() : List.copyOf(added);
            changed = changed == null ? List.of() : List.copyOf(changed);
            removed = removed == null ? List.of() : List.copyOf(removed);
        }

        /**
         * Whether anything changed.
         *
         * @return {@code true} when a record was added, changed or removed
         */
        @JsonIgnore
        public boolean isEmpty() {
            return added.isEmpty() && changed.isEmpty() && removed.isEmpty();
        }
    }

    /**
     * Compact constructor with validation and defensive copies.
     *
     * @throws NullPointerException if a value is {@code null}
     */
    public DatasetVersion {
        Objects.requireNonNull(createdAt, "createdAt must not be null");
        Objects.requireNonNull(contentDigest, "contentDigest must not be null");
        sources =
                sources == null || sources.isEmpty()
                        ? Map.of()
                        : Collections.unmodifiableMap(new EnumMap<>(sources));
    }

    /**
     * Records added in this version, over all lists.
     *
     * @return the count
     */
    public int added() {
        return sources.values().stream().mapToInt(c -> c.added().size()).sum();
    }

    /**
     * Records changed in this version, over all lists.
     *
     * @return the count
     */
    public int changed() {
        return sources.values().stream().mapToInt(c -> c.changed().size()).sum();
    }

    /**
     * Records removed in this version, over all lists.
     *
     * @return the count
     */
    public int removed() {
        return sources.values().stream().mapToInt(c -> c.removed().size()).sum();
    }

    /**
     * The version label used in audit records, for example {@code v12:3f9c0a1b2c3d4e5f}.
     *
     * @return the label
     */
    public String label() {
        return "v" + number + ":" + contentDigest;
    }
}
