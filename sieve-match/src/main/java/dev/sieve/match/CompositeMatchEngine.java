package dev.sieve.match;

import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.match.FieldMatch;
import dev.sieve.core.match.MatchEngine;
import dev.sieve.core.match.MatchResult;
import dev.sieve.core.match.ScreeningCriteria;
import dev.sieve.core.match.ScreeningRequest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Composite match engine that delegates to multiple underlying engines.
 *
 * <p>Runs all registered engines, deduplicates results by entity ID, and keeps the highest score
 * per entity. The final result list is sorted by score in descending order.
 *
 * <p>When the request carries facts beyond the name ({@link ScreeningCriteria}), names are matched
 * down to a lower floor ({@link EvidenceScorer#candidateThreshold}) and each name match is then
 * re-scored by the {@link EvidenceScorer}; only results at or above the requested threshold are
 * returned. A name-only request is screened exactly as before.
 *
 * <p>An identifier given in the request that matches one of a record's identifiers exactly (after
 * removing case, spaces and punctuation) is a strong match on its own: the record is returned with
 * at least {@link EvidenceWeights#identifierAlone()}, even when its name scored below the floor.
 *
 * <p>A request that names risk topics keeps only records carrying one of them.
 */
public final class CompositeMatchEngine implements MatchEngine {

    private static final Logger log = LoggerFactory.getLogger(CompositeMatchEngine.class);

    private final List<MatchEngine> engines;
    private final EvidenceScorer evidenceScorer;
    private final IdentifierLookup identifierLookup = new IdentifierLookup();

    /**
     * Creates a composite engine delegating to the given engines.
     *
     * @param engines the match engines to delegate to, must not be {@code null} or empty
     * @throws NullPointerException if {@code engines} is {@code null}
     * @throws IllegalArgumentException if {@code engines} is empty
     */
    public CompositeMatchEngine(List<MatchEngine> engines) {
        this(engines, EvidenceWeights.standard());
    }

    /**
     * Creates a composite engine that weighs facts beyond the name with the given weights.
     *
     * @param engines the match engines to delegate to, must not be {@code null} or empty
     * @param weights the evidence weights
     */
    public CompositeMatchEngine(List<MatchEngine> engines, EvidenceWeights weights) {
        Objects.requireNonNull(engines, "engines must not be null");
        Objects.requireNonNull(weights, "weights must not be null");
        if (engines.isEmpty()) {
            throw new IllegalArgumentException("At least one MatchEngine is required");
        }
        this.engines = List.copyOf(engines);
        this.evidenceScorer = new EvidenceScorer(weights);
    }

    /**
     * The evidence weights this engine uses.
     *
     * @return the weights
     */
    public EvidenceWeights weights() {
        return evidenceScorer.weights();
    }

    /**
     * The name of this engine's scoring, for audit records: the engine class and, when the weights
     * are not the standard ones, the weights' name.
     *
     * @return the algorithm name, for example {@code CompositeMatchEngine} or {@code
     *     CompositeMatchEngine+weights:strict}
     */
    public String algorithmName() {
        EvidenceWeights weights = weights();
        return weights.isStandard()
                ? getClass().getSimpleName()
                : getClass().getSimpleName() + "+weights:" + weights.name();
    }

    @Override
    public List<MatchResult> screen(ScreeningRequest request, EntityIndex index) {
        ScreeningCriteria criteria = request.criteria();
        if (criteria.isEmpty()) {
            return filterTopics(screenNames(request, index), request);
        }
        EvidenceWeights weights = evidenceScorer.weights();
        double floor = EvidenceScorer.candidateThreshold(criteria, request.threshold(), weights);
        List<MatchResult> names = screenNames(request.withThreshold(floor), index);
        Map<String, MatchResult> byId = new LinkedHashMap<>();
        for (MatchResult name : names) {
            if (!request.coversTopics(name.entity())) {
                continue;
            }
            MatchResult scored = evidenceScorer.score(name, criteria);
            if (hasIdentifierMatch(scored) && scored.score() < weights.identifierAlone()) {
                scored = withScore(scored, weights.identifierAlone());
            }
            if (scored.score() >= request.threshold()) {
                byId.put(scored.entity().id(), scored);
            }
        }
        if (!criteria.identifiers().isEmpty()) {
            for (MatchResult hit :
                    identifierLookup.find(
                            criteria.identifiers(),
                            Optional.empty(),
                            request.sources(),
                            request.topics(),
                            weights.identifierAlone(),
                            index)) {
                if (byId.containsKey(hit.entity().id())
                        || (request.entityType().isPresent()
                                && hit.entity().entityType() != request.entityType().get())
                        || hit.score() < request.threshold()) {
                    continue;
                }
                MatchResult scored = evidenceScorer.score(hit, criteria);
                byId.put(hit.entity().id(), withScore(scored, weights.identifierAlone()));
            }
        }
        List<MatchResult> results = new ArrayList<>(byId.values());
        results.sort(null);
        log.debug(
                "Evidence screening [query={}, nameFloor={}, nameMatches={}, matches={}]",
                request.name(),
                floor,
                names.size(),
                results.size());
        return results;
    }

    private static boolean hasIdentifierMatch(MatchResult result) {
        for (FieldMatch m : result.evidence()) {
            if (m.field().equals("identifier") && m.outcome() == FieldMatch.Outcome.MATCH) {
                return true;
            }
        }
        return false;
    }

    /**
     * The result raised to {@code score}, with the raise credited to the identifier evidence so the
     * contributions still add up to the final score.
     */
    private static MatchResult withScore(MatchResult result, double score) {
        double raise = score - result.score();
        List<FieldMatch> evidence = new ArrayList<>(result.evidence().size());
        for (FieldMatch m : result.evidence()) {
            if (raise > 0
                    && m.field().equals("identifier")
                    && m.outcome() == FieldMatch.Outcome.MATCH) {
                evidence.add(
                        m.withContribution(
                                Math.max(-1.0, Math.min(1.0, m.contribution() + raise))));
                raise = 0;
            } else {
                evidence.add(m);
            }
        }
        return new MatchResult(
                result.entity(),
                score,
                result.matchedField(),
                result.matchAlgorithm(),
                result.nameScore(),
                evidence);
    }

    private static List<MatchResult> filterTopics(
            List<MatchResult> results, ScreeningRequest request) {
        if (request.topics().isEmpty()) {
            return results;
        }
        List<MatchResult> kept = new ArrayList<>(results.size());
        for (MatchResult r : results) {
            if (request.coversTopics(r.entity())) {
                kept.add(r);
            }
        }
        return kept;
    }

    private List<MatchResult> screenNames(ScreeningRequest request, EntityIndex index) {
        // Fast path: single engine — no dedup needed
        if (engines.size() == 1) {
            return engines.getFirst().screen(request, index);
        }

        // Collect results from all engines
        List<MatchResult> firstResults = engines.getFirst().screen(request, index);
        HashMap<String, MatchResult> bestByEntityId = HashMap.newHashMap(firstResults.size());
        for (MatchResult result : firstResults) {
            bestByEntityId.put(result.entity().id(), result);
        }

        for (int e = 1; e < engines.size(); e++) {
            List<MatchResult> engineResults = engines.get(e).screen(request, index);
            for (MatchResult result : engineResults) {
                String entityId = result.entity().id();
                MatchResult existing = bestByEntityId.get(entityId);
                if (existing == null || result.score() > existing.score()) {
                    bestByEntityId.put(entityId, result);
                }
            }
        }

        List<MatchResult> results = new ArrayList<>(bestByEntityId.values());
        results.sort(null);

        log.debug(
                "Composite match screening [query={}, engines={}, uniqueMatches={}]",
                request.name(),
                engines.size(),
                results.size());

        return results;
    }
}
