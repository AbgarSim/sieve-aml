package dev.sieve.server.quality;

import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.model.ListSource;
import dev.sieve.ingest.IngestionAlert;
import dev.sieve.ingest.IngestionOrchestrator;
import dev.sieve.ingest.dataset.DataQuality;
import dev.sieve.ingest.dataset.DatasetVersion;
import dev.sieve.ingest.dataset.QualityReport;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs the data quality checks (roadmap 4.5) on every list a new dataset version changed, stores
 * the reports and raises a {@code QUALITY_FAILED} list alert for each list that fails a check. The
 * records are loaded either way: the alert asks an operator to look.
 */
public class QualityChecker {

    private static final Logger log = LoggerFactory.getLogger(QualityChecker.class);

    private final DataQuality quality;
    private final QualityStore store;
    private final IngestionOrchestrator orchestrator;

    /**
     * Creates the checker.
     *
     * @param quality the checks and their limits
     * @param store where reports are kept
     * @param orchestrator raises alerts; may be {@code null} in tests
     */
    public QualityChecker(
            DataQuality quality, QualityStore store, IngestionOrchestrator orchestrator) {
        this.quality = Objects.requireNonNull(quality, "quality must not be null");
        this.store = Objects.requireNonNull(store, "store must not be null");
        this.orchestrator = orchestrator;
    }

    /**
     * Checks the lists a new version changed.
     *
     * @param version the version
     * @param index the index holding its records
     */
    public void onDatasetVersion(DatasetVersion version, EntityIndex index) {
        check(version.number(), version.sources().keySet(), index);
    }

    /**
     * Checks every loaded list when no report is stored yet, so a server that already holds data
     * has reports from its first start.
     *
     * @param version the current dataset version, 0 if none
     * @param index the loaded records
     * @return the reports made, empty when reports already existed
     */
    public List<QualityReport> checkAllIfEmpty(long version, EntityIndex index) {
        if (!store.isEmpty()) {
            return List.of();
        }
        Set<ListSource> sources =
                index.all().stream()
                        .map(e -> e.listSource())
                        .collect(Collectors.toCollection(TreeSet::new));
        return check(version, sources, index);
    }

    /**
     * Checks the given lists.
     *
     * @param version the dataset version
     * @param sources the lists
     * @param index the records
     * @return the reports
     */
    public List<QualityReport> check(
            long version, Collection<ListSource> sources, EntityIndex index) {
        List<QualityReport> reports = new ArrayList<>(sources.size());
        for (ListSource source : sources) {
            try {
                QualityReport report = quality.check(source, version, index.findBySource(source));
                store.save(report);
                reports.add(report);
                if (report.passed()) {
                    log.info(
                            "Quality checks passed [source={}, version={}, records={}]",
                            source,
                            version,
                            report.records());
                } else {
                    alert(report);
                }
            } catch (RuntimeException e) {
                log.error(
                        "Quality check failed to run [source={}, version={}]", source, version, e);
            }
        }
        return reports;
    }

    private void alert(QualityReport report) {
        String failed =
                report.failed().stream()
                        .map(
                                c ->
                                        c.name()
                                                + " "
                                                + c.count()
                                                + "/"
                                                + c.total()
                                                + (c.examples().isEmpty()
                                                        ? ""
                                                        : " (e.g. " + c.examples().get(0) + ")"))
                        .collect(Collectors.joining(", "));
        String message =
                "Data quality checks failed for "
                        + report.source()
                        + " in v"
                        + report.version()
                        + ": "
                        + failed;
        if (orchestrator == null) {
            log.warn(message);
            return;
        }
        orchestrator.raise(
                new IngestionAlert(
                        report.source(),
                        IngestionAlert.Kind.QUALITY_FAILED,
                        message,
                        report.records(),
                        report.records(),
                        report.checkedAt()));
    }
}
