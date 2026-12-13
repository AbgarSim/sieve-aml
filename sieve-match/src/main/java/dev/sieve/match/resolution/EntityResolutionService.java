package dev.sieve.match.resolution;

import dev.sieve.core.dedup.DeduplicationIndex;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.resolution.ResolutionDecision;
import dev.sieve.core.resolution.ResolutionDecisionStore;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Keeps a {@link DeduplicationIndex} resolved against an {@link EntityIndex}: whenever the index
 * changes (a refresh loaded or removed records) or a reviewer records a decision, the records are
 * resolved again on a background thread and the result replaces the previous one. Screening goes on
 * against the previous resolution meanwhile.
 */
public final class EntityResolutionService implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(EntityResolutionService.class);

    private final EntityIndex index;
    private final EntityResolver resolver;
    private final ResolutionDecisionStore decisions;
    private final DeduplicationIndex resolution;
    private final ScheduledExecutorService executor;
    private final AtomicLong resolvedVersion = new AtomicLong(-1);
    private final AtomicBoolean dirty = new AtomicBoolean(true);

    /**
     * Creates the service; call {@link #start} to begin watching the index.
     *
     * @param index the records
     * @param resolver the resolver
     * @param decisions reviewers' decisions
     * @param resolution where the resolved entities are published for screening
     */
    public EntityResolutionService(
            EntityIndex index,
            EntityResolver resolver,
            ResolutionDecisionStore decisions,
            DeduplicationIndex resolution) {
        this.index = Objects.requireNonNull(index, "index must not be null");
        this.resolver = Objects.requireNonNull(resolver, "resolver must not be null");
        this.decisions = Objects.requireNonNull(decisions, "decisions must not be null");
        this.resolution = Objects.requireNonNull(resolution, "resolution must not be null");
        this.executor =
                Executors.newSingleThreadScheduledExecutor(
                        r -> {
                            Thread t = new Thread(r, "sieve-entity-resolution");
                            t.setDaemon(true);
                            return t;
                        });
    }

    /**
     * Checks the index for changes every {@code pollSeconds} and resolves again when it changed.
     *
     * @param pollSeconds seconds between checks
     */
    public void start(long pollSeconds) {
        executor.scheduleWithFixedDelay(this::resolveIfChanged, 1, pollSeconds, TimeUnit.SECONDS);
    }

    /**
     * Resolves now, on the calling thread.
     *
     * @return the number of resolved entities
     */
    public synchronized int resolveNow() {
        long version = index.version();
        dirty.set(false);
        resolution.apply(resolver.resolve(index.all(), decisions.all()));
        resolvedVersion.set(version);
        return resolution.size();
    }

    /**
     * Records a reviewer's decision and resolves again in the background.
     *
     * @param kind merge or split
     * @param entityId one record id
     * @param otherEntityId the other record id
     * @param decidedBy who decided, may be {@code null}
     * @param note why, may be {@code null}
     * @return the stored decision
     */
    public ResolutionDecision decide(
            ResolutionDecision.Kind kind,
            String entityId,
            String otherEntityId,
            String decidedBy,
            String note) {
        ResolutionDecision decision =
                new ResolutionDecision(
                        UUID.randomUUID().toString(),
                        kind,
                        entityId,
                        otherEntityId,
                        Instant.now(),
                        decidedBy,
                        note);
        decisions.add(decision);
        markDirty();
        return decision;
    }

    /**
     * Withdraws a decision and resolves again in the background.
     *
     * @param id the decision id
     * @return the withdrawn decision, empty when there was none
     */
    public Optional<ResolutionDecision> withdraw(String id) {
        Optional<ResolutionDecision> removed = decisions.remove(id);
        removed.ifPresent(d -> markDirty());
        return removed;
    }

    /**
     * Every recorded decision, oldest first.
     *
     * @return the decisions
     */
    public List<ResolutionDecision> decisions() {
        return decisions.all();
    }

    /**
     * The published resolution.
     *
     * @return the resolution index
     */
    public DeduplicationIndex resolution() {
        return resolution;
    }

    private void markDirty() {
        dirty.set(true);
        executor.execute(this::resolveIfChanged);
    }

    private void resolveIfChanged() {
        try {
            if (index.size() == 0) {
                return;
            }
            if (!dirty.get() && resolvedVersion.get() == index.version()) {
                return;
            }
            resolveNow();
        } catch (RuntimeException e) {
            log.error("Entity resolution failed", e);
        }
    }

    @Override
    public void close() {
        executor.shutdownNow();
    }
}
