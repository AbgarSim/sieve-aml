package dev.sieve.store.monitoring;

import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.match.MatchEngine;
import dev.sieve.core.match.MatchResult;
import dev.sieve.core.match.ScreeningRequest;
import dev.sieve.ingest.IngestionOrchestrator;
import dev.sieve.ingest.dataset.DatasetVersion;
import dev.sieve.ingest.dataset.DatasetVersions;
import dev.sieve.ingest.dataset.EntityDigest;
import dev.sieve.store.audit.AuditRecorder;
import dev.sieve.store.audit.AuditRecorder.Caller;
import dev.sieve.store.audit.AuditRecorder.Screening;
import dev.sieve.store.decision.AlertDecision;
import dev.sieve.store.decision.AlertDecisions;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Ongoing monitoring of a customer portfolio (roadmap 4.3).
 *
 * <p>Customers are stored with the screening request they are monitored with. Whenever a refresh
 * records a new dataset version, every customer is re-screened in the background and the hits are
 * compared with the stored ones: a hit is {@code NEW}, {@code CHANGED} (the list changed the
 * record) or {@code REMOVED}. Each change is logged, each re-screen is stored in the audit trail as
 * a {@code MONITORING} screening, and the changes of a run go to the webhook when one is set.
 *
 * <p>Framework-free so both servers use it. Requests are kept as JSON fields; each server says how
 * they become a {@link ScreeningRequest}.
 */
public class PortfolioMonitor implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(PortfolioMonitor.class);

    /** Actor named in the audit trail for re-screens the server runs on its own. */
    public static final String MONITORING_ACTOR = "sieve-monitoring";

    private static final int PAGE = 200;

    private final MonitoringStore store;
    private final MatchEngine engine;
    private final EntityIndex index;
    private final Function<Map<String, Object>, ScreeningRequest> requests;
    private final int maxResults;
    private final boolean enabled;
    private final AuditRecorder recorder;
    private final Optional<DatasetVersions> versions;
    private final Consumer<Run> webhook;
    private final AlertDecisions decisions;
    private final ExecutorService worker =
            Executors.newSingleThreadExecutor(
                    r -> {
                        Thread t = new Thread(r, "sieve-monitoring");
                        t.setDaemon(true);
                        return t;
                    });
    private final AtomicBoolean queued = new AtomicBoolean();
    private volatile Run lastRun;

    /**
     * What one re-screen of the portfolio found.
     *
     * @param runId the run's id, shared by its audit records as their batch id
     * @param cause {@code DATASET} or {@code MANUAL}
     * @param datasetVersion the dataset version screened against, may be {@code null}
     * @param startedAt when it started
     * @param durationMs how long it took
     * @param screened customers screened
     * @param failed customers that could not be screened
     * @param changes the changes found
     */
    public record Run(
            UUID runId,
            String cause,
            String datasetVersion,
            Instant startedAt,
            long durationMs,
            int screened,
            int failed,
            List<MonitoringEvent> changes) {}

    /**
     * Creates the monitor.
     *
     * @param store the portfolio
     * @param engine scores the screenings
     * @param index the screening index
     * @param requests turns stored requests into screening requests, with the server's defaults
     * @param maxResults the most results a screening keeps
     * @param enabled whether customers are re-screened when a new dataset version is recorded
     * @param recorder stores every screening in the audit trail
     * @param orchestrator names the dataset version; may be {@code null}
     * @param webhook receives each run that found changes
     * @param decisions the decisions in force, so cleared hits are marked; may be {@code null}
     */
    public PortfolioMonitor(
            MonitoringStore store,
            MatchEngine engine,
            EntityIndex index,
            Function<Map<String, Object>, ScreeningRequest> requests,
            int maxResults,
            boolean enabled,
            AuditRecorder recorder,
            IngestionOrchestrator orchestrator,
            Consumer<Run> webhook,
            AlertDecisions decisions) {
        this.store = Objects.requireNonNull(store, "store must not be null");
        this.engine = Objects.requireNonNull(engine, "engine must not be null");
        this.index = Objects.requireNonNull(index, "index must not be null");
        this.requests = Objects.requireNonNull(requests, "requests must not be null");
        this.maxResults = maxResults;
        this.enabled = enabled;
        this.recorder = Objects.requireNonNull(recorder, "recorder must not be null");
        this.versions = orchestrator == null ? Optional.empty() : orchestrator.datasetVersions();
        this.webhook = webhook == null ? run -> {} : webhook;
        this.decisions = decisions;
    }

    /**
     * A customer's state after it was added or updated.
     *
     * @param cause {@code ADDED} for a new customer, {@code UPDATED} for one already monitored
     * @param customer the stored customer
     * @param hits the hits it has now
     * @param changes how the hits changed; every hit is {@code NEW} for a new customer
     */
    public record Added(
            String cause,
            MonitoredCustomer customer,
            List<MonitoringHit> hits,
            List<MonitoringEvent> changes) {}

    /**
     * Adds a customer to the portfolio, or replaces the request of one already in it, and screens
     * it now.
     *
     * @param reference the caller's customer id
     * @param request the screening request to monitor the customer with, as JSON fields
     * @param actor who asks, may be {@code null}
     * @return the customer, its hits and the changes
     */
    public Added monitor(String reference, Map<String, Object> request, String actor) {
        String cause = store.find(reference).isPresent() ? "UPDATED" : "ADDED";
        Screened s = screen(request);
        UUID auditId =
                recorder.record(
                                "MONITORING",
                                new Caller(actor, reference),
                                new Screening(
                                        name(request),
                                        request,
                                        s.threshold(),
                                        s.results(),
                                        s.durationMs()))
                        .orElse(null);
        List<HitChanges.Found> found = found(s.results());
        List<MonitoringEvent> changes =
                store.store(
                        new MonitoringStore.Screened(
                                reference,
                                request,
                                actor,
                                found,
                                Instant.now(),
                                cause,
                                null,
                                currentVersion(),
                                auditId,
                                cleared(reference, found)));
        MonitoredCustomer customer =
                store.find(reference)
                        .orElseThrow(() -> new IllegalStateException("customer not stored"));
        return new Added(cause, customer, store.hits(reference), changes);
    }

    /**
     * Re-screens the whole portfolio in the background after a new dataset version. Versions that
     * arrive while a run is waiting share that run.
     *
     * @param version the new version
     * @param ignored the index that holds it; the monitor screens its own index, which is the same
     */
    public void onDatasetVersion(DatasetVersion version, EntityIndex ignored) {
        if (!enabled) {
            return;
        }
        if (queued.compareAndSet(false, true)) {
            worker.submit(
                    () -> {
                        queued.set(false);
                        try {
                            rescreenAll("DATASET");
                        } catch (RuntimeException e) {
                            log.error("Monitoring run failed [version={}]", version.number(), e);
                        }
                    });
        }
    }

    /**
     * Whether customers are re-screened when a new dataset version is recorded.
     *
     * @return {@code true} when they are
     */
    public boolean enabled() {
        return enabled;
    }

    /**
     * Where monitoring stands, as {@code GET /api/v1/monitoring/status} answers it.
     *
     * @param webhook whether a webhook is set
     * @return {@code enabled}, {@code webhook}, {@code customers} and the {@code lastRun} summary
     */
    public Map<String, Object> status(boolean webhook) {
        Map<String, Object> status = new java.util.LinkedHashMap<>();
        status.put("enabled", enabled);
        status.put("webhook", webhook);
        status.put("customers", store.count());
        lastRun()
                .ifPresent(
                        r -> {
                            Map<String, Object> last = new java.util.LinkedHashMap<>();
                            last.put("runId", r.runId());
                            last.put("cause", r.cause());
                            last.put("datasetVersion", r.datasetVersion());
                            last.put("startedAt", r.startedAt());
                            last.put("durationMs", r.durationMs());
                            last.put("screened", r.screened());
                            last.put("failed", r.failed());
                            last.put("changes", r.changes().size());
                            status.put("lastRun", last);
                        });
        return status;
    }

    /**
     * The last run, if any.
     *
     * @return the run
     */
    public Optional<Run> lastRun() {
        return Optional.ofNullable(lastRun);
    }

    /**
     * Re-screens every customer now, on the calling thread.
     *
     * @param cause {@code DATASET} or {@code MANUAL}
     * @return what the run found
     */
    public synchronized Run rescreenAll(String cause) {
        UUID runId = UUID.randomUUID();
        Instant started = Instant.now();
        String version = currentVersion();
        List<MonitoringEvent> changes = new ArrayList<>();
        int screened = 0;
        int failed = 0;
        String after = null;
        while (true) {
            List<MonitoredCustomer> page = store.list(after, PAGE);
            if (page.isEmpty()) {
                break;
            }
            after = page.get(page.size() - 1).reference();
            List<MonitoredCustomer> done = new ArrayList<>(page.size());
            List<Screened> results = new ArrayList<>(page.size());
            for (MonitoredCustomer c : page) {
                try {
                    results.add(screen(c.request()));
                    done.add(c);
                } catch (RuntimeException e) {
                    failed++;
                    log.warn("Monitoring screen failed [reference={}]", c.reference(), e);
                }
            }
            List<Caller> callers = new ArrayList<>(done.size());
            List<Screening> screenings = new ArrayList<>(done.size());
            for (int i = 0; i < done.size(); i++) {
                MonitoredCustomer c = done.get(i);
                Screened s = results.get(i);
                callers.add(new Caller(MONITORING_ACTOR, c.reference()));
                screenings.add(
                        new Screening(
                                name(c.request()),
                                c.request(),
                                s.threshold(),
                                s.results(),
                                s.durationMs()));
            }
            List<UUID> auditIds = recorder.recordEach("MONITORING", runId, callers, screenings);
            for (int i = 0; i < done.size(); i++) {
                MonitoredCustomer c = done.get(i);
                try {
                    List<HitChanges.Found> found = found(results.get(i).results());
                    changes.addAll(
                            store.store(
                                    new MonitoringStore.Screened(
                                            c.reference(),
                                            c.request(),
                                            null,
                                            found,
                                            Instant.now(),
                                            cause,
                                            runId,
                                            version,
                                            auditIds.size() == done.size() ? auditIds.get(i) : null,
                                            cleared(c.reference(), found))));
                    screened++;
                } catch (RuntimeException e) {
                    failed++;
                    log.warn("Monitoring store failed [reference={}]", c.reference(), e);
                }
            }
        }
        Run run =
                new Run(
                        runId,
                        cause,
                        version,
                        started,
                        Duration.between(started, Instant.now()).toMillis(),
                        screened,
                        failed,
                        List.copyOf(changes));
        lastRun = run;
        log.info(
                "Monitoring run done [cause={}, version={}, screened={}, failed={}, changes={},"
                        + " duration={}ms]",
                cause,
                version,
                screened,
                failed,
                changes.size(),
                run.durationMs());
        if (changes.stream().anyMatch(e -> !e.cleared())) {
            try {
                webhook.accept(run);
            } catch (RuntimeException e) {
                log.warn("Monitoring webhook failed [runId={}]", runId, e);
            }
        }
        return run;
    }

    private record Screened(double threshold, List<MatchResult> results, long durationMs) {}

    private static String name(Map<String, Object> request) {
        Object name = request.get("name");
        return name == null ? null : String.valueOf(name);
    }

    private Screened screen(Map<String, Object> request) {
        long started = System.nanoTime();
        ScreeningRequest domain = requests.apply(request);
        List<MatchResult> results = engine.screen(domain, index);
        if (results.size() > maxResults) {
            results = List.copyOf(results.subList(0, maxResults));
        }
        return new Screened(domain.threshold(), results, (System.nanoTime() - started) / 1_000_000);
    }

    private static List<HitChanges.Found> found(List<MatchResult> results) {
        List<HitChanges.Found> found = new ArrayList<>(results.size());
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (MatchResult r : results) {
            var e = r.entity();
            if (seen.add(e.listSource().name() + "/" + e.id())) {
                found.add(
                        new HitChanges.Found(
                                e.listSource().name(),
                                e.id(),
                                e.primaryName().fullName(),
                                r.score(),
                                String.format("%016x", EntityDigest.of(e))));
            }
        }
        return found;
    }

    /** The hits the customer is cleared for by a decision in force on an unchanged record. */
    private java.util.Set<String> cleared(String reference, List<HitChanges.Found> found) {
        if (decisions == null || found.isEmpty()) {
            return java.util.Set.of();
        }
        var inForce = decisions.inForce(reference);
        java.util.Set<String> cleared = new java.util.HashSet<>();
        for (HitChanges.Found f : found) {
            AlertDecision d = inForce.get(f.key());
            if (d != null && d.clears(f.recordDigest())) {
                cleared.add(f.key());
            }
        }
        return cleared;
    }

    private String currentVersion() {
        return versions.flatMap(DatasetVersions::current).map(DatasetVersion::label).orElse(null);
    }

    @Override
    public void close() {
        worker.shutdownNow();
    }
}
