package dev.sieve.server.controller;

import dev.sieve.ingest.dataset.QualityReport;
import dev.sieve.server.quality.QualityStore;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Data quality reports per list and dataset version (roadmap 4.5). */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Datasets", description = "Dataset versions, changes and data quality")
public class QualityController {

    private final QualityStore store;

    /**
     * Creates the controller.
     *
     * @param store the reports
     */
    public QualityController(QualityStore store) {
        this.store = store;
    }

    /**
     * The quality of the data as loaded now.
     *
     * @param passed whether every list passed every check
     * @param failing the lists that failed a check
     * @param lists each list's latest report
     */
    public record QualitySummary(boolean passed, List<String> failing, List<QualityReport> lists) {}

    /**
     * Each list's latest quality report.
     *
     * @return the summary
     */
    @GetMapping("/quality")
    @Operation(
            summary = "Data quality of the loaded lists",
            description =
                    "Each list's latest report: records, completeness and the checks (unusable"
                            + " names, duplicate ids, impossible dates of birth, unresolved"
                            + " countries), each with its count, limit and pass or fail.")
    public QualitySummary quality() {
        List<QualityReport> latest = store.latest();
        List<String> failing =
                latest.stream().filter(r -> !r.passed()).map(r -> r.source().name()).toList();
        return new QualitySummary(failing.isEmpty(), failing, latest);
    }

    /**
     * The quality reports published with one dataset version: one per list it changed.
     *
     * @param number the version number
     * @return the reports, empty when the version changed no list or is unknown
     */
    @GetMapping("/datasets/{number}/quality")
    @Operation(summary = "Data quality reports of one dataset version")
    public List<QualityReport> forVersion(@PathVariable("number") long number) {
        return store.forVersion(number);
    }
}
