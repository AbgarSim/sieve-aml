package dev.sieve.match;

import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.SanctionedEntity;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Cache of pre-normalized entity names for use by match engines.
 *
 * <p>Normalizing names (romanising, folding accents and punctuation) is expensive when repeated for
 * every entity on every query. This cache pre-computes normalized forms once when entities are
 * loaded and serves them on subsequent lookups, eliminating redundant work.
 *
 * <p>Thread-safe. Automatically rebuilds when the index content version changes.
 */
public final class NormalizedNameCache {

    private static final Logger log = LoggerFactory.getLogger(NormalizedNameCache.class);

    private volatile Map<String, NormalizedEntry> cache = Map.of();
    private volatile long lastKnownVersion = -1;
    private final AtomicBoolean rebuilding = new AtomicBoolean(false);

    /**
     * Pre-normalized names for a single entity.
     *
     * @param primaryName the normalized primary name
     * @param aliases the normalized alias names, in the same order as the entity's alias list
     * @param nameComponents normalized individual name parts (familyName, givenName) from primary
     *     and aliases, deduplicated, for component-level matching
     * @param matchType the type the record is matched as, which differs from its declared type only
     *     for an individual whose name is plainly an organisation's (see {@link RecordTypes})
     */
    public record NormalizedEntry(
            String primaryName,
            List<String> aliases,
            List<String> nameComponents,
            EntityType matchType) {}

    /**
     * Ensures the cache is built and up-to-date for the given index.
     *
     * <p>If the index content has changed since the last build, the cache is rebuilt. This method
     * should be called once at the start of each screening operation.
     *
     * @param index the entity index to cache names for
     */
    public void ensureBuilt(EntityIndex index) {
        if (index.version() != lastKnownVersion) {
            if (rebuilding.compareAndSet(false, true)) {
                try {
                    rebuild(index);
                } finally {
                    rebuilding.set(false);
                }
            }
            // Other threads continue using the stale (but valid) snapshot
        }
    }

    /**
     * Returns the pre-normalized names for the given entity, computing on cache miss.
     *
     * @param entity the entity to look up
     * @return the pre-normalized entry, never {@code null}
     */
    public NormalizedEntry get(SanctionedEntity entity) {
        NormalizedEntry entry = cache.get(entity.id());
        return entry != null ? entry : computeEntry(entity);
    }

    /** Clears the cache, forcing a full rebuild on the next {@link #ensureBuilt} call. */
    public void invalidate() {
        lastKnownVersion = -1;
    }

    private void rebuild(EntityIndex index) {
        long currentVersion = index.version();
        if (currentVersion == lastKnownVersion) {
            return;
        }
        int currentSize = index.size();

        // Build a completely new map — old map stays live for concurrent readers
        HashMap<String, NormalizedEntry> newCache = HashMap.newHashMap(currentSize);
        for (SanctionedEntity entity : index.all()) {
            newCache.put(entity.id(), computeEntry(entity));
        }

        // Atomic swap — readers instantly see the new snapshot
        cache = Map.copyOf(newCache);
        lastKnownVersion = currentVersion;
        log.info("Normalized name cache rebuilt [entries={}]", newCache.size());
    }

    private static NormalizedEntry computeEntry(SanctionedEntity entity) {
        EntityType type = entity.entityType();
        String primary = NameNormalizer.normalize(entity.primaryName().fullName(), type);

        List<NameInfo> aliasList = entity.aliases();
        String[] normalized = new String[aliasList.size()];
        for (int i = 0; i < aliasList.size(); i++) {
            normalized[i] = NameNormalizer.normalize(aliasList.get(i).fullName(), type);
        }

        // Collect distinct normalized name components (familyName, givenName)
        Set<String> components = new LinkedHashSet<>();
        collectNameComponents(entity.primaryName(), components);
        for (NameInfo alias : aliasList) {
            collectNameComponents(alias, components);
        }
        // Remove components that are identical to the full primary name or an alias
        // (they'd already be matched at full-name level)
        components.remove(primary);
        for (String alias : normalized) {
            components.remove(alias);
        }

        return new NormalizedEntry(
                primary,
                List.of(normalized),
                List.copyOf(components),
                RecordTypes.matchType(type, primary));
    }

    private static void collectNameComponents(NameInfo name, Set<String> components) {
        addIfPresent(name.familyName(), components);
        addIfPresent(name.givenName(), components);
    }

    private static void addIfPresent(String value, Set<String> components) {
        if (value != null && !value.isBlank()) {
            String normalized = NameNormalizer.normalize(value);
            if (!normalized.isEmpty()) {
                components.add(normalized);
            }
        }
    }
}
