package dev.sieve.cli.snapshot;

import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ImoNumbers;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.match.NameNormalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Types every listing of a ship as a vessel, so that the lists of one ship fold into one party.
 *
 * <p>Many lists only say whether a record is a person or not, so they list a ship as a generic
 * entity (the UN list and the South African and Argentine copies of it) and write its IMO number
 * only in the remarks ({@code IMO: 9058713.}). The cross-list matching never joins records of
 * different types, so a ship listed by several authorities showed as several profiles.
 *
 * <p>A record that is not a person becomes a vessel when an IMO number it states ({@link
 * ImoNumbers}) belongs to a ship that another list types as a vessel, and one of its names is one
 * of that ship's names. The name check keeps a shipping company apart from a ship it owns when a
 * remark mentions the ship's number. Nothing else in the record changes, so its record history only
 * marks the new type.
 */
public final class VesselTypes {

    private static final Logger log = LoggerFactory.getLogger(VesselTypes.class);

    private VesselTypes() {}

    /**
     * Retypes the ship records of every list.
     *
     * @param fetched every list of tonight's snapshot
     * @return the lists, with ship records typed as vessels
     */
    public static List<FetchedSource> apply(List<FetchedSource> fetched) {
        Map<String, Set<String>> shipNames = new HashMap<>();
        for (FetchedSource source : fetched) {
            for (SanctionedEntity entity : source.entities()) {
                if (entity.entityType() == EntityType.VESSEL) {
                    Set<String> names = names(entity);
                    for (String imo : ImoNumbers.of(entity)) {
                        shipNames.computeIfAbsent(imo, k -> new LinkedHashSet<>()).addAll(names);
                    }
                }
            }
        }

        int retyped = 0;
        List<FetchedSource> out = new ArrayList<>(fetched.size());
        for (FetchedSource source : fetched) {
            List<SanctionedEntity> entities = new ArrayList<>(source.entities().size());
            boolean changed = false;
            for (SanctionedEntity entity : source.entities()) {
                SanctionedEntity result = retype(entity, shipNames);
                if (result != entity) {
                    changed = true;
                    retyped++;
                }
                entities.add(result);
            }
            out.add(
                    changed
                            ? new FetchedSource(
                                    source.source(),
                                    source.status(),
                                    entities,
                                    source.metadata(),
                                    source.duration(),
                                    source.error(),
                                    source.staleSince())
                            : source);
        }
        log.info("Ship records typed as vessels [retyped={}, ships={}]", retyped, shipNames.size());
        return out;
    }

    /** The record typed as a vessel when it lists a known ship, or the record itself. */
    static SanctionedEntity retype(SanctionedEntity entity, Map<String, Set<String>> shipNames) {
        if (!entity.entityType().isLegalEntity()) {
            return entity;
        }
        Set<String> own = null;
        for (String imo : ImoNumbers.of(entity)) {
            Set<String> known = shipNames.get(imo);
            if (known == null) {
                continue;
            }
            if (own == null) {
                own = names(entity);
            }
            if (own.stream().anyMatch(known::contains)) {
                return entity.retyped(EntityType.VESSEL, entity.identifiers());
            }
        }
        return entity;
    }

    private static Set<String> names(SanctionedEntity entity) {
        Set<String> names = new LinkedHashSet<>();
        add(names, entity.primaryName().fullName());
        for (NameInfo alias : entity.aliases()) {
            add(names, alias.fullName());
        }
        return names;
    }

    private static void add(Set<String> names, String name) {
        if (name == null) {
            return;
        }
        String normalized = NameNormalizer.normalize(name, EntityType.VESSEL);
        if (!normalized.isBlank()) {
            names.add(normalized);
        }
    }
}
