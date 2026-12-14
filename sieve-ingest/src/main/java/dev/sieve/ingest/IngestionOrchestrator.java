package dev.sieve.ingest;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.provenance.ProvenanceStamper;
import dev.sieve.ingest.dataset.DatasetVersion;
import dev.sieve.ingest.dataset.DatasetVersions;
import dev.sieve.ingest.privacy.Removals;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Orchestrates the ingestion of sanctions lists from all registered {@link ListProvider}s.
 *
 * <p>Runs each provider, merges results into the {@link EntityIndex}, and produces a detailed
 * {@link IngestionReport}. Supports both full and selective (source-filtered) ingestion runs.
 */
public final class IngestionOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(IngestionOrchestrator.class);

    private final List<ListProvider> providers;
    private final Map<ListSource, ListMetadata> metadataCache = new ConcurrentHashMap<>();
    private final Map<ListSource, ProviderResult> lastResults = new ConcurrentHashMap<>();
    private final java.util.Deque<IngestionAlert> recentAlerts =
            new java.util.concurrent.ConcurrentLinkedDeque<>();
    private final List<java.util.function.BiConsumer<DatasetVersion, EntityIndex>>
            versionListeners = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final List<java.util.function.Consumer<IngestionAlert>> alertListeners =
            new java.util.concurrent.CopyOnWriteArrayList<>();
    private volatile double maxDropShare = DEFAULT_MAX_DROP_SHARE;
    private volatile int dropGuardMinimum = DEFAULT_DROP_GUARD_MINIMUM;
    private volatile DatasetVersions datasetVersions;
    private volatile Removals removals = Removals.standard();

    /** A fetch with fewer than half the records the list had is not loaded, by default. */
    public static final double DEFAULT_MAX_DROP_SHARE = 0.5;

    /** Lists with fewer records than this are not drop-guarded, by default. */
    public static final int DEFAULT_DROP_GUARD_MINIMUM = 20;

    /** Alerts kept for {@link #recentAlerts()}. */
    private static final int KEPT_ALERTS = 200;

    /**
     * Creates an orchestrator with the given list of providers.
     *
     * @param providers the providers to orchestrate, must not be {@code null} or empty
     * @throws NullPointerException if {@code providers} is {@code null}
     * @throws IllegalArgumentException if {@code providers} is empty
     */
    public IngestionOrchestrator(List<ListProvider> providers) {
        Objects.requireNonNull(providers, "providers must not be null");
        if (providers.isEmpty()) {
            throw new IllegalArgumentException("At least one ListProvider is required");
        }
        this.providers = List.copyOf(providers);
    }

    /**
     * Refuses to load a fetch that drops a list's record count by more than {@code maxDropShare}
     * (for example 0.5 for half), keeping the previous records and raising a {@link
     * IngestionAlert.Kind#SHARP_DROP} alert instead. Lists holding fewer than {@code minimum}
     * records are not checked, since small lists change by large shares legitimately.
     *
     * @param maxDropShare the largest share of records a fetch may lose, from 0 to 1; 1 turns the
     *     check off
     * @param minimum the smallest list size that is checked
     * @return this orchestrator
     */
    public IngestionOrchestrator withDropGuard(double maxDropShare, int minimum) {
        if (maxDropShare < 0 || maxDropShare > 1) {
            throw new IllegalArgumentException("maxDropShare must be between 0 and 1");
        }
        this.maxDropShare = maxDropShare;
        this.dropGuardMinimum = Math.max(0, minimum);
        return this;
    }

    /**
     * Replaces the shipped removal list (roadmap 4.6), for example with one that also holds a
     * deployment's own removals.
     *
     * @param removals the records to leave out of every fetch
     * @return this orchestrator
     */
    public IngestionOrchestrator withRemovals(Removals removals) {
        this.removals = Objects.requireNonNull(removals, "removals must not be null");
        return this;
    }

    /**
     * Numbers every refresh that changes the data in the given log.
     *
     * @param versions the dataset version log
     * @return this orchestrator
     */
    public IngestionOrchestrator withDatasetVersions(DatasetVersions versions) {
        this.datasetVersions = versions;
        return this;
    }

    /**
     * Calls {@code listener} after each new dataset version is recorded, with the index that holds
     * the version's data, on the ingesting thread. A listener that throws is logged and does not
     * stop the others.
     *
     * @param listener the listener, for example one that stores record revisions
     * @return this orchestrator
     */
    public IngestionOrchestrator onDatasetVersion(
            java.util.function.BiConsumer<DatasetVersion, EntityIndex> listener) {
        versionListeners.add(Objects.requireNonNull(listener, "listener must not be null"));
        return this;
    }

    /**
     * Calls {@code listener} for every alert, on the fetching thread.
     *
     * @param listener the listener, for example one that posts to a webhook
     * @return this orchestrator
     */
    public IngestionOrchestrator onAlert(java.util.function.Consumer<IngestionAlert> listener) {
        alertListeners.add(Objects.requireNonNull(listener, "listener must not be null"));
        return this;
    }

    /**
     * The most recent alerts, newest first.
     *
     * @return up to 200 alerts
     */
    public List<IngestionAlert> recentAlerts() {
        return List.copyOf(recentAlerts);
    }

    /**
     * The dataset version log, when one is attached.
     *
     * @return the log
     */
    public Optional<DatasetVersions> datasetVersions() {
        return Optional.ofNullable(datasetVersions);
    }

    /**
     * The providers this orchestrator runs.
     *
     * @return the lists
     */
    public List<ListSource> sources() {
        return providers.stream().map(ListProvider::source).toList();
    }

    /**
     * Raises an alert found outside a fetch, such as a failed data quality check: it is kept with
     * the recent alerts and passed to every alert listener.
     *
     * @param alert the alert
     */
    public void raise(IngestionAlert alert) {
        alert(Objects.requireNonNull(alert, "alert must not be null"));
    }

    private void alert(IngestionAlert alert) {
        recentAlerts.addFirst(alert);
        while (recentAlerts.size() > KEPT_ALERTS) {
            recentAlerts.pollLast();
        }
        log.error(
                "List alert [source={}, kind={}, previous={}, fetched={}, message={}]",
                alert.source(),
                alert.kind(),
                alert.previousCount(),
                alert.fetchedCount(),
                alert.message());
        for (java.util.function.Consumer<IngestionAlert> listener : alertListeners) {
            try {
                listener.accept(alert);
            } catch (RuntimeException e) {
                log.warn("Alert listener failed [source={}]", alert.source(), e);
            }
        }
    }

    /**
     * Runs all registered providers and loads their entities into the given index.
     *
     * @param index the entity index to populate
     * @return an ingestion report summarizing the results
     */
    public IngestionReport ingest(EntityIndex index) {
        return ingest(index, null);
    }

    /**
     * Runs only the providers matching the given sources and loads their entities into the index.
     *
     * <p>Providers not in the {@code sources} set are reported as {@link
     * ProviderResult.Status#SKIPPED}.
     *
     * @param index the entity index to populate
     * @param sources the sources to include, or {@code null} to run all providers
     * @return an ingestion report summarizing the results
     */
    public IngestionReport ingest(EntityIndex index, Set<ListSource> sources) {
        Objects.requireNonNull(index, "index must not be null");
        Instant start = Instant.now();
        DatasetVersions versions = datasetVersions;
        if (versions != null) {
            versions.baseline(index);
        }
        Set<ListSource> replaced = ConcurrentHashMap.newKeySet();

        List<ListProvider> toFetch =
                providers.stream()
                        .filter(p -> sources == null || sources.contains(p.source()))
                        .toList();

        log.info(
                "Starting parallel ingestion cycle [providers={}, active={}, filter={}]",
                providers.size(),
                toFetch.size(),
                sources == null ? "ALL" : sources);

        Map<ListSource, ProviderResult> results = new ConcurrentHashMap<>();
        AtomicInteger totalEntities = new AtomicInteger();
        CountDownLatch latch = new CountDownLatch(toFetch.size());

        // Mark skipped providers
        for (ListProvider provider : providers) {
            if (sources != null && !sources.contains(provider.source())) {
                results.put(provider.source(), ProviderResult.skipped(provider.source()));
                log.debug("Skipping provider [source={}]", provider.source());
            }
        }

        // Fetch all active providers in parallel using virtual threads
        for (ListProvider provider : toFetch) {
            Thread.ofVirtual()
                    .name("ingest-" + provider.source().name().toLowerCase())
                    .start(
                            () -> {
                                ListSource source = provider.source();
                                Instant providerStart = Instant.now();
                                try {
                                    List<SanctionedEntity> entities =
                                            stamp(
                                                    index,
                                                    provider,
                                                    removals.apply(source, provider.fetch()),
                                                    Instant.now());
                                    int previous = index.findBySource(source).size();
                                    checkDrop(source, previous, entities.size());
                                    int removed = replaceSource(index, source, entities);
                                    replaced.add(source);
                                    Duration providerDuration =
                                            Duration.between(providerStart, Instant.now());

                                    ProviderResult success =
                                            ProviderResult.success(
                                                    source,
                                                    entities.size(),
                                                    removed,
                                                    providerDuration);
                                    results.put(source, success);
                                    lastResults.put(source, success);
                                    ListMetadata metadata = provider.metadata();
                                    if (metadata != null) {
                                        metadataCache.put(source, metadata);
                                    }
                                    totalEntities.addAndGet(entities.size());

                                    log.info(
                                            "Provider complete [source={}, entities={}, removed={}, duration={}ms]",
                                            source,
                                            entities.size(),
                                            removed,
                                            providerDuration.toMillis());

                                } catch (Exception e) {
                                    Duration providerDuration =
                                            Duration.between(providerStart, Instant.now());
                                    ProviderResult failure =
                                            ProviderResult.failed(
                                                    source,
                                                    providerDuration,
                                                    e.getMessage() != null
                                                            ? e.getMessage()
                                                            : e.getClass().getSimpleName());
                                    results.put(source, failure);
                                    lastResults.put(source, failure);
                                    int had = index.findBySource(source).size();
                                    alert(
                                            new IngestionAlert(
                                                    source,
                                                    e instanceof SharpDropException
                                                            ? IngestionAlert.Kind.SHARP_DROP
                                                            : IngestionAlert.Kind.FETCH_FAILED,
                                                    failure.error().orElse(""),
                                                    had,
                                                    e instanceof SharpDropException drop
                                                            ? drop.fetched
                                                            : 0,
                                                    Instant.now()));
                                    log.error(
                                            "Provider failed [source={}, duration={}ms]",
                                            source,
                                            providerDuration.toMillis(),
                                            e);
                                } finally {
                                    latch.countDown();
                                }
                            });
        }

        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("Ingestion interrupted while waiting for providers");
        }

        if (versions != null && !replaced.isEmpty()) {
            versions.record(index, replaced)
                    .ifPresent(
                            version -> {
                                for (var listener : versionListeners) {
                                    try {
                                        listener.accept(version, index);
                                    } catch (RuntimeException e) {
                                        log.error(
                                                "Dataset version listener failed [version={}]",
                                                version.number(),
                                                e);
                                    }
                                }
                            });
        }

        Duration totalDuration = Duration.between(start, Instant.now());
        IngestionReport report =
                new IngestionReport(new EnumMap<>(results), totalEntities.get(), totalDuration);

        log.info(
                "Ingestion cycle complete [totalEntities={}, duration={}ms, indexSize={}]",
                totalEntities.get(),
                totalDuration.toMillis(),
                index.size());

        return report;
    }

    /**
     * Returns cached metadata for the given source from the last successful fetch.
     *
     * @param source the list source
     * @return the metadata, or {@code null} if the source has not been fetched
     */
    public ListMetadata getMetadata(ListSource source) {
        return metadataCache.get(source);
    }

    /**
     * Returns the outcome of the most recent fetch attempt for a list.
     *
     * @param source the list
     * @return the last success or failure, or empty if the list was never fetched
     */
    public Optional<ProviderResult> lastResult(ListSource source) {
        return Optional.ofNullable(lastResults.get(source));
    }

    /**
     * Returns the status of a list for status endpoints: {@code FAILED} when the most recent fetch
     * failed (entities from an earlier load may still be served), otherwise {@code LOADED} or
     * {@code EMPTY} by entity count.
     *
     * @param source the list
     * @param entityCount entities of the list currently in the index
     * @return {@code LOADED}, {@code EMPTY} or {@code FAILED}
     */
    public String status(ListSource source, int entityCount) {
        boolean failed =
                lastResult(source)
                        .map(r -> r.status() == ProviderResult.Status.FAILED)
                        .orElse(false);
        if (failed) {
            return "FAILED";
        }
        return entityCount > 0 ? "LOADED" : "EMPTY";
    }

    /**
     * Records the provenance of every fetched value, carrying first seen times over from the
     * entities the index holds now.
     */
    private static List<SanctionedEntity> stamp(
            EntityIndex index,
            ListProvider provider,
            List<SanctionedEntity> fetched,
            Instant seenAt) {
        ListMetadata metadata = provider.metadata();
        String sourceUrl =
                metadata == null || metadata.sourceUri() == null
                        ? null
                        : metadata.sourceUri().toString();
        Map<String, SanctionedEntity> previous = new java.util.HashMap<>();
        for (SanctionedEntity entity : index.findBySource(provider.source())) {
            previous.put(entity.id(), entity);
        }
        List<SanctionedEntity> stamped = new java.util.ArrayList<>(fetched.size());
        for (SanctionedEntity entity : fetched) {
            stamped.add(
                    ProvenanceStamper.stamp(
                            entity,
                            Optional.ofNullable(previous.get(entity.id())),
                            sourceUrl,
                            seenAt));
        }
        return stamped;
    }

    /** A fetch that lost too many records; the previous records stay loaded. */
    private static final class SharpDropException extends ListIngestionException {
        private final int fetched;

        SharpDropException(String message, ListSource source, int fetched) {
            super(message, source);
            this.fetched = fetched;
        }
    }

    private void checkDrop(ListSource source, int previous, int fetched)
            throws ListIngestionException {
        if (fetched == 0 && previous > 0) {
            throw new SharpDropException(
                    source.displayName() + " returned no entities; keeping the previous list",
                    source,
                    0);
        }
        if (previous < dropGuardMinimum || maxDropShare >= 1.0) {
            return;
        }
        if (fetched < previous * (1.0 - maxDropShare)) {
            throw new SharpDropException(
                    String.format(
                            java.util.Locale.ROOT,
                            "%s dropped from %d to %d records (more than %.0f%%); keeping the"
                                    + " previous list",
                            source.displayName(),
                            previous,
                            fetched,
                            maxDropShare * 100),
                    source,
                    fetched);
        }
    }

    /**
     * Replaces a source's entities in the index, keeping the old set if the fetch came back empty.
     *
     * @return the number of entities removed because the source no longer lists them
     * @throws ListIngestionException if the fetch was empty while the index still holds entities
     */
    private static int replaceSource(
            EntityIndex index, ListSource source, List<SanctionedEntity> entities)
            throws ListIngestionException {
        if (entities.isEmpty() && !index.findBySource(source).isEmpty()) {
            throw new ListIngestionException(
                    source.displayName() + " returned no entities; keeping the previous list",
                    source);
        }
        Set<String> removed = index.replaceSource(source, entities);
        if (!removed.isEmpty()) {
            log.debug("Delisted entities removed [source={}, ids={}]", source, removed);
        }
        return removed.size();
    }
}
