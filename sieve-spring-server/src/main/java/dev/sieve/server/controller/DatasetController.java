package dev.sieve.server.controller;

import dev.sieve.ingest.IngestionAlert;
import dev.sieve.ingest.IngestionOrchestrator;
import dev.sieve.ingest.dataset.DatasetApi;
import dev.sieve.ingest.dataset.DatasetVersion;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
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

    private final DatasetApi api;

    /**
     * Creates the controller.
     *
     * @param orchestrator the ingestion orchestrator and its dataset version log
     */
    public DatasetController(IngestionOrchestrator orchestrator) {
        this.api = new DatasetApi(orchestrator);
    }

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
    public List<DatasetApi.VersionSummary> datasets() {
        return api.datasets();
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
        return api.dataset(number)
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
    public List<DatasetApi.Change> changes(
            @RequestParam(value = "since", defaultValue = "0") long since,
            @RequestParam(value = "limit", defaultValue = "10000") int limit) {
        return api.changes(since, limit);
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
        return api.alerts();
    }
}
