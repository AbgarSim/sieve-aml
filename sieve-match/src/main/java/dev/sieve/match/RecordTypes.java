package dev.sieve.match;

import dev.sieve.core.match.ScreeningRequest;
import dev.sieve.core.model.EntityType;
import java.util.Set;

/**
 * The entity type a record is matched as, and the type filter every engine applies.
 *
 * <p>A request that says what it screens (a person, a company, a vessel) only matches records of a
 * compatible type ({@link EntityType#isCompatibleWith}), so a person search does not raise alerts
 * on companies with a similar name. Some lists type every row as a person, so a record typed as an
 * individual whose primary name carries an unmistakable organisation word ("LLC", "Corporation",
 * "Institute") is matched as a generic legal entity instead.
 */
final class RecordTypes {

    /**
     * Words of a normalised name that only an organisation carries. Kept to words that are not also
     * given names or surnames, unlike short legal forms such as "sa", "as" or "ab".
     */
    private static final Set<String> ORGANISATION_WORDS =
            Set.of(
                    "llc",
                    "ltd",
                    "limited",
                    "inc",
                    "incorporated",
                    "corporation",
                    "corp",
                    "gmbh",
                    "ooo",
                    "oao",
                    "zao",
                    "pao",
                    "jsc",
                    "pjsc",
                    "ojsc",
                    "cjsc",
                    "plc",
                    "llp",
                    "company",
                    "sarl",
                    "srl",
                    "spa",
                    "bhd",
                    "pte",
                    "fze",
                    "fzco",
                    "fzc",
                    "fzllc",
                    "holding",
                    "holdings",
                    "industries",
                    "industrial",
                    "trading",
                    "enterprise",
                    "enterprises",
                    "technologies",
                    "technology",
                    "institute",
                    "university",
                    "academy",
                    "ministry",
                    "bureau",
                    "factory",
                    "laboratory",
                    "shipping",
                    "logistics",
                    "airlines",
                    "bank");

    private RecordTypes() {
        throw new AssertionError("Utility class — do not instantiate");
    }

    /**
     * Returns the type a record is matched as.
     *
     * @param declared the type the source gives the record
     * @param normalizedPrimary the record's primary name, normalised by {@link NameNormalizer}
     * @return {@link EntityType#ENTITY} for an individual whose name holds an organisation word,
     *     otherwise the declared type
     */
    static EntityType matchType(EntityType declared, String normalizedPrimary) {
        if (declared != EntityType.INDIVIDUAL || normalizedPrimary.isEmpty()) {
            return declared;
        }
        for (String word : normalizedPrimary.split(" ")) {
            if (ORGANISATION_WORDS.contains(word)) {
                return EntityType.ENTITY;
            }
        }
        return declared;
    }

    /**
     * Returns whether the request's type rules out the record. A request without a type rules out
     * nothing.
     *
     * @param request the screening request
     * @param cached the record's cached names, which carry its match type
     * @return {@code true} if the engine must skip the record
     */
    static boolean excludes(ScreeningRequest request, NormalizedNameCache.NormalizedEntry cached) {
        return request.entityType().isPresent()
                && !request.entityType().get().isCompatibleWith(cached.matchType());
    }
}
