package dev.sieve.core.stats;

import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import java.util.Map;

/**
 * Entities linked to one country.
 *
 * <p>An entity is linked to a country by nationality or citizenship, by address, or both. {@code
 * entities} counts each entity once per country whatever the basis; the per-basis counts let a
 * reader show either view on its own.
 *
 * @param entities entities linked by nationality, citizenship or address
 * @param byNationality entities linked by nationality or citizenship
 * @param byAddress entities linked by address
 * @param bySource {@code entities} split by list
 * @param byType {@code entities} split by entity type
 * @param byListedYear {@code entities} split by the year their list says they were first listed,
 *     for entities whose list gives that date
 * @param vesselsFlagged listed vessels flying this country's flag, whether or not they are also
 *     linked to it by nationality or address
 * @param byTopic {@code entities} split by risk topic; an entity with several topics counts once
 *     for each
 */
public record CountryStats(
        int entities,
        int byNationality,
        int byAddress,
        Map<ListSource, Integer> bySource,
        Map<EntityType, Integer> byType,
        Map<Integer, Integer> byListedYear,
        int vesselsFlagged,
        Map<RiskTopic, Integer> byTopic) {

    public CountryStats {
        bySource = bySource == null ? Map.of() : Map.copyOf(bySource);
        byType = byType == null ? Map.of() : Map.copyOf(byType);
        byListedYear = byListedYear == null ? Map.of() : Map.copyOf(byListedYear);
        byTopic = byTopic == null ? Map.of() : Map.copyOf(byTopic);
    }

    /** Stats without listing years or vessel flags. */
    public CountryStats(
            int entities,
            int byNationality,
            int byAddress,
            Map<ListSource, Integer> bySource,
            Map<EntityType, Integer> byType) {
        this(entities, byNationality, byAddress, bySource, byType, Map.of(), 0, Map.of());
    }
}
