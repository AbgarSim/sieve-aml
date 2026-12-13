package dev.sieve.server.controller;

import dev.sieve.ingest.IngestionAlert;
import dev.sieve.ingest.IngestionOrchestrator;
import dev.sieve.ingest.dataset.DatasetVersion;
import dev.sieve.ingest.dataset.DatasetVersions;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Dataset versions and changes (roadmap 3.1) and list health alerts (roadmap 3.2). */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Datasets", description = "Numbered dataset versions, changes and list alerts")
public class DatasetController {

    private final IngestionOrchestrator orchestrator;

    /**
     * Creates the controller.
     *
     * @param orchestrator the ingestion orchestrator and its dataset version log
     */
    public DatasetController(IngestionOrchestrator orchestrator) {
        this.orchestrator = orchestrator;
    }

    /**
     * One version in a list: its counts, without record ids.
     *
     * @param number the version number
     * @param createdAt when the refresh finished
     * @param totalEntities records loaded after it
     * @param contentDigest digest of every record's content
     * @param added records added
     * @param changed records changed
     * @param removed records removed
     * @param lists lists that changed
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
     * One changed record.
     *
     * @param version the version it changed in
     * @param listSource its list
     * @param id the record id
     * @param change {@code ADDED}, {@code CHANGED} or {@code REMOVED}
     */
    public record Change(long version, String listSource, String id, String change) {}

    /**
     * Dataset versions, newest first.
     *
     * @return the versions kept in memory, with counts
     */
    @GetMapping("/datasets")
    @Operation(
            summary = "List dataset versions",
            description =
                    "Every refresh that changed the data, numbered, newest first: when, how many"
                            + " records were added, changed and removed, and on which lists. A"
                            + " record counts as changed only when its listed content changed,"
                            + " not when it was merely fetched again.")
    public List<VersionSummary> datasets() {
        List<VersionSummary> list =
                new ArrayList<>(
                        log().map(DatasetVersions::all).orElse(List.of()).stream()
                                .map(VersionSummary::of)
                                .toList());
        java.util.Collections.reverse(list);
        return list;
    }

    /**
     * One dataset version with the ids of every record it added, changed and removed per list.
     *
     * @param number the version number
     * @return the version, or 404
     */
    @GetMapping("/datasets/{number}")
    @Operation(summary = "Get a dataset version with its changed record ids")
    @ApiResponse(responseCode = "404", description = "Unknown version")
    public ResponseEntity<DatasetVersion> dataset(@PathVariable("number") long number) {
        return log().flatMap(v -> v.get(number))
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /**
     * Every record change after a version, oldest first.
     *
     * @param since the last version the caller has; 0 for every version kept
     * @param limit the most changes returned
     * @return the changes
     */
    @GetMapping("/changes")
    @Operation(
            summary = "List record changes since a dataset version",
            description =
                    "Each record added, changed or removed in the versions after `since`, oldest"
                            + " first. Poll with the last version you processed.")
    public List<Change> changes(
            @RequestParam(value = "since", defaultValue = "0") long since,
            @RequestParam(value = "limit", defaultValue = "10000") int limit) {
        int max = Math.max(1, Math.min(limit, 100_000));
        List<Change> changes = new ArrayList<>();
        for (DatasetVersion v : log().map(l -> l.since(since)).orElse(List.of())) {
            v.sources()
                    .forEach(
                            (source, c) -> {
                                c.added()
                                        .forEach(id -> changes.add(change(v, source, id, "ADDED")));
                                c.changed()
                                        .forEach(
                                                id ->
                                                        changes.add(
                                                                change(v, source, id, "CHANGED")));
                                c.removed()
                                        .forEach(
                                                id ->
                                                        changes.add(
                                                                change(v, source, id, "REMOVED")));
                            });
            if (changes.size() >= max) {
                break;
            }
        }
        return changes.size() > max ? changes.subList(0, max) : changes;
    }

    /**
     * Recent list alerts: failed fetches and sharp drops, newest first.
     *
     * @return up to 200 alerts since the server started
     */
    @GetMapping("/alerts")
    @Operation(
            summary = "List recent list alerts",
            description =
                    "Failed fetches and fetches that lost more than the allowed share of a list's"
                            + " records. In both cases the previous records stay loaded.")
    public List<IngestionAlert> alerts() {
        return orchestrator.recentAlerts();
    }

    private java.util.Optional<DatasetVersions> log() {
        return orchestrator.datasetVersions();
    }

    private static Change change(
            DatasetVersion v, dev.sieve.core.model.ListSource source, String id, String kind) {
        return new Change(v.number(), source.name(), id, kind);
    }
}
