package dev.sieve.match;

import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.match.FieldMatch;
import dev.sieve.core.match.FieldMatch.Outcome;
import dev.sieve.core.match.MatchResult;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Exact identifier matching: passport, national id, tax id, IMO, MMSI, LEI, SWIFT/BIC, ISIN,
 * registration numbers and wallet addresses, compared after removing case, spaces and punctuation
 * ({@link EvidenceScorer#identifierKey}).
 *
 * <p>An identifier that matches exactly is a strong match on its own, whatever the name: it is what
 * lets a screening by passport number or IMO number alone find the record. Values shorter than
 * {@link #MIN_KEY_LENGTH} characters after normalisation are ignored, since short numbers collide
 * by chance.
 *
 * <p>The lookup table is built once per index version and rebuilt after a refresh.
 */
public final class IdentifierLookup {

    /** The match algorithm name given to identifier matches. */
    public static final String ALGORITHM = "IDENTIFIER";

    /** The shortest normalised identifier that is matched. */
    public static final int MIN_KEY_LENGTH = 5;

    private final Object lock = new Object();
    private volatile Table table;

    private record Table(EntityIndex index, long version, Map<String, List<Hit>> byKey) {}

    private record Hit(SanctionedEntity entity, Identifier identifier) {}

    /**
     * Finds the records holding any of the given identifiers.
     *
     * @param identifiers identifier values as written
     * @param type when present, only identifiers of this type match
     * @param sources when present, only records on these lists match
     * @param topics when not empty, only records carrying one of these topics match
     * @param score the score given to each match
     * @param index the index to search
     * @return one result per record, in list then id order, each with an identifier {@link
     *     FieldMatch}
     */
    public List<MatchResult> find(
            Collection<String> identifiers,
            Optional<IdentifierType> type,
            Optional<Set<ListSource>> sources,
            Set<RiskTopic> topics,
            double score,
            EntityIndex index) {
        Objects.requireNonNull(identifiers, "identifiers must not be null");
        Objects.requireNonNull(type, "type must not be null");
        Objects.requireNonNull(sources, "sources must not be null");
        Objects.requireNonNull(topics, "topics must not be null");
        Map<String, List<Hit>> byKey = table(index).byKey();
        Map<String, MatchResult> results = new LinkedHashMap<>();
        for (String value : identifiers) {
            if (value == null) {
                continue;
            }
            String key = key(value);
            if (key.length() < MIN_KEY_LENGTH) {
                continue;
            }
            for (Hit hit : byKey.getOrDefault(key, List.of())) {
                SanctionedEntity entity = hit.entity();
                if (type.isPresent() && hit.identifier().type() != type.get()) {
                    continue;
                }
                if (sources.isPresent() && !sources.get().contains(entity.listSource())) {
                    continue;
                }
                if (!topics.isEmpty() && entity.topics().stream().noneMatch(topics::contains)) {
                    continue;
                }
                results.computeIfAbsent(
                        entity.id(),
                        id ->
                                new MatchResult(
                                        entity,
                                        score,
                                        "identifier[" + hit.identifier().type().name() + "]",
                                        ALGORITHM,
                                        0.0,
                                        List.of(
                                                new FieldMatch(
                                                        "identifier",
                                                        Outcome.MATCH,
                                                        hit.identifier().type().displayName()
                                                                + " "
                                                                + hit.identifier().value(),
                                                        score))));
            }
        }
        List<MatchResult> list = new ArrayList<>(results.values());
        list.sort(
                (a, b) -> {
                    int bySource = a.entity().listSource().compareTo(b.entity().listSource());
                    return bySource != 0 ? bySource : a.entity().id().compareTo(b.entity().id());
                });
        return list;
    }

    /**
     * The lookup key of an identifier: {@link EvidenceScorer#identifierKey}, with the {@code IMO}
     * prefix of an IMO number dropped so that "IMO 9187629" and "9187629" meet.
     */
    static String key(String value) {
        String key = EvidenceScorer.identifierKey(value);
        if (key.length() == 10
                && key.startsWith("IMO")
                && key.substring(3).chars().allMatch(Character::isDigit)) {
            return key.substring(3);
        }
        return key;
    }

    private Table table(EntityIndex index) {
        Table current = table;
        long version = index.version();
        if (current != null && current.index() == index && current.version() == version) {
            return current;
        }
        synchronized (lock) {
            current = table;
            if (current != null && current.index() == index && current.version() == version) {
                return current;
            }
            Map<String, List<Hit>> byKey = new HashMap<>();
            for (SanctionedEntity entity : index.all()) {
                for (Identifier id : entity.identifiers()) {
                    String key = key(id.value());
                    if (key.length() >= MIN_KEY_LENGTH) {
                        byKey.computeIfAbsent(key, k -> new ArrayList<>(1))
                                .add(new Hit(entity, id));
                    }
                }
            }
            table = new Table(index, version, byKey);
            return table;
        }
    }
}
