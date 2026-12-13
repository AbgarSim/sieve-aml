package dev.sieve.match.resolution;

import dev.sieve.core.dedup.CanonicalEntity;
import dev.sieve.core.dedup.DeduplicationResult;
import dev.sieve.core.dedup.EntityDeduplicator;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.resolution.ResolutionDecision;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Entity resolution (roadmap 2.7): groups the records of one party across lists into one entity,
 * then applies reviewers' merge and split decisions on top.
 *
 * <p>Automatic matching is the cross-list deduplicator also used by the nightly snapshot. Decisions
 * are applied after it, oldest first, so a later decision about the same records wins: a merge
 * joins the two records' entities, a split takes the second record out of the first's entity. A
 * decision naming a record that is not loaded is kept and applies again once the record is back.
 *
 * <p>Entity ids are {@code entity-<lead record id>}, where the lead is the member on the earliest
 * list (in {@code ListSource} order) with the lowest id, so an entity keeps its id from one refresh
 * to the next while its lead record stays listed.
 */
public final class EntityResolver {

    private static final Logger log = LoggerFactory.getLogger(EntityResolver.class);

    /** Prefix of resolved entity ids. */
    public static final String ID_PREFIX = "entity-";

    private static final Comparator<SanctionedEntity> LEAD_ORDER =
            Comparator.comparing(SanctionedEntity::listSource).thenComparing(SanctionedEntity::id);

    private final EntityDeduplicator deduplicator;

    /**
     * Creates a resolver.
     *
     * @param deduplicator the automatic cross-list matcher
     */
    public EntityResolver(EntityDeduplicator deduplicator) {
        this.deduplicator = Objects.requireNonNull(deduplicator, "deduplicator must not be null");
    }

    /**
     * Resolves records into entities.
     *
     * @param entities every loaded record
     * @param decisions reviewers' decisions, in the order they were taken
     * @return one canonical entity per resolved party, every record mapped to its entity
     */
    public DeduplicationResult resolve(
            Collection<SanctionedEntity> entities, List<ResolutionDecision> decisions) {
        Instant start = Instant.now();
        DeduplicationResult automatic = deduplicator.deduplicate(entities);

        Map<String, SanctionedEntity> byId = new HashMap<>(entities.size() * 2);
        for (SanctionedEntity e : entities) {
            byId.put(e.id(), e);
        }
        // Each record id -> the set (shared object) of record ids in its entity
        Map<String, Set<String>> groupOf = new HashMap<>(entities.size() * 2);
        for (CanonicalEntity canonical : automatic.canonicalEntities().values()) {
            Set<String> group = new LinkedHashSet<>();
            canonical
                    .sourceEntities()
                    .values()
                    .forEach(list -> list.forEach(e -> group.add(e.id())));
            group.forEach(id -> groupOf.put(id, group));
        }
        for (SanctionedEntity e : entities) {
            groupOf.computeIfAbsent(e.id(), id -> new LinkedHashSet<>(List.of(id)));
        }

        int applied = 0;
        for (ResolutionDecision d : decisions) {
            SanctionedEntity a = byId.get(d.entityId());
            SanctionedEntity b = byId.get(d.otherEntityId());
            if (a == null || b == null) {
                continue;
            }
            Set<String> groupA = groupOf.get(a.id());
            Set<String> groupB = groupOf.get(b.id());
            switch (d.kind()) {
                case MERGE -> {
                    if (groupA == groupB) {
                        continue;
                    }
                    if (a.entityType() != b.entityType()) {
                        log.warn(
                                "Merge decision skipped: records differ in type [decision={}, a={},"
                                        + " b={}]",
                                d.id(),
                                a.entityType(),
                                b.entityType());
                        continue;
                    }
                    groupA.addAll(groupB);
                    groupB.forEach(id -> groupOf.put(id, groupA));
                }
                case SPLIT -> {
                    if (groupA != groupB) {
                        continue;
                    }
                    groupA.remove(b.id());
                    groupOf.put(b.id(), new LinkedHashSet<>(List.of(b.id())));
                }
            }
            applied++;
        }

        Map<String, CanonicalEntity> canonical = new LinkedHashMap<>();
        Map<String, String> entityToCanonical = new HashMap<>(entities.size() * 2);
        Set<Set<String>> seen =
                java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        int merged = 0;
        List<Set<String>> groups = new ArrayList<>();
        for (SanctionedEntity e : entities) {
            Set<String> group = groupOf.get(e.id());
            if (seen.add(group)) {
                groups.add(group);
            }
        }
        for (Set<String> group : groups) {
            List<SanctionedEntity> members =
                    group.stream()
                            .map(byId::get)
                            .filter(Objects::nonNull)
                            .sorted(LEAD_ORDER)
                            .toList();
            if (members.isEmpty()) {
                continue;
            }
            String id = ID_PREFIX + members.getFirst().id();
            canonical.put(id, CanonicalEntity.merge(id, members));
            members.forEach(m -> entityToCanonical.put(m.id(), id));
            if (members.size() > 1) {
                merged++;
            }
        }
        Duration duration = Duration.between(start, Instant.now());
        log.info(
                "Entity resolution complete [records={}, entities={}, onSeveralLists={},"
                        + " decisionsApplied={}, ms={}]",
                entities.size(),
                canonical.size(),
                merged,
                applied,
                duration.toMillis());
        return new DeduplicationResult(
                canonical, entityToCanonical, entities.size(), canonical.size(), merged, duration);
    }
}
