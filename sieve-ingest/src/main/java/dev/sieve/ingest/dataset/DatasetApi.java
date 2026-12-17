package dev.sieve.ingest.dataset;

import dev.sieve.core.model.ListSource;
import dev.sieve.ingest.IngestionAlert;
import dev.sieve.ingest.IngestionOrchestrator;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The {@code /api/v1/datasets}, {@code /api/v1/changes} and {@code /api/v1/alerts} answers, shared
 * by the Spring Boot and Vert.x servers so both return the same data.
 */
public final class DatasetApi {

    /** The most changes one {@link #changes(long, int)} call returns. */
    public static final int MAX_CHANGES = 100_000;

    private final IngestionOrchestrator orchestrator;

    /**
     * Creates the endpoint logic.
     *
     * @param orchestrator the orchestrator holding the dataset version log and recent alerts
     */
    public DatasetApi(IngestionOrchestrator orchestrator) {
        this.orchestrator = Objects.requireNonNull(orchestrator, "orchestrator must not be null");
    }

    /**
     * One dataset version without its record ids.
     *
     * @param number the version number
     * @param createdAt when the version was recorded
     * @param totalEntities records loaded after the refresh
     * @param contentDigest digest of all records' content
     * @param added records added
     * @param changed records changed
     * @param removed records removed
     * @param lists the lists that changed
     */
    public record VersionSummary(
            long number,
            Instant createdAt,
            int totalEntities,
            String contentDigest,
            int added,
            int changed,
            int removed,
            List<String> lists) {

        static VersionSummary of(DatasetVersion v) {
            return new VersionSummary(
                    v.number(),
                    v.createdAt(),
                    v.totalEntities(),
                    v.contentDigest(),
                    v.added(),
                    v.changed(),
                    v.removed(),
                    v.sources().keySet().stream().map(Enum::name).sorted().toList());
        }
    }

    /**
     * One record change.
     *
     * @param version the dataset version it belongs to
     * @param listSource the list
     * @param id the record id
     * @param change ADDED, CHANGED or REMOVED
     */
    public record Change(long version, String listSource, String id, String change) {}

    /**
     * Every dataset version, newest first.
     *
     * @return the versions
     */
    public List<VersionSummary> datasets() {
        List<VersionSummary> list =
                new ArrayList<>(
                        log().map(DatasetVersions::all).orElse(List.of()).stream()
                                .map(VersionSummary::of)
                                .toList());
        Collections.reverse(list);
        return list;
    }

    /**
     * One dataset version with its changed record ids.
     *
     * @param number the version number
     * @return the version, or empty when unknown
     */
    public Optional<DatasetVersion> dataset(long number) {
        return log().flatMap(v -> v.get(number));
    }

    /**
     * Record changes in the versions after {@code since}, oldest first.
     *
     * @param since the last version the caller processed
     * @param limit the most changes to return, capped at {@link #MAX_CHANGES}
     * @return the changes
     */
    public List<Change> changes(long since, int limit) {
        int max = Math.max(1, Math.min(limit, MAX_CHANGES));
        List<Change> changes = new ArrayList<>();
        for (DatasetVersion v : log().map(l -> l.since(since)).orElse(List.of())) {
            v.sources()
                    .forEach(
                            (source, c) -> {
                                add(changes, v, source, c.added(), "ADDED");
                                add(changes, v, source, c.changed(), "CHANGED");
                                add(changes, v, source, c.removed(), "REMOVED");
                            });
            if (changes.size() >= max) {
                break;
            }
        }
        return changes.size() > max ? List.copyOf(changes.subList(0, max)) : changes;
    }

    /**
     * Recent failed fetches and fetches that lost too many records.
     *
     * @return the alerts
     */
    public List<IngestionAlert> alerts() {
        return orchestrator.recentAlerts();
    }

    private static void add(
            List<Change> changes,
            DatasetVersion v,
            ListSource source,
            List<String> ids,
            String kind) {
        for (String id : ids) {
            changes.add(new Change(v.number(), source.name(), id, kind));
        }
    }

    private Optional<DatasetVersions> log() {
        return orchestrator.datasetVersions();
    }
}
