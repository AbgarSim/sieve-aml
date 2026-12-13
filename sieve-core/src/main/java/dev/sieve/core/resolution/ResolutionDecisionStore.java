package dev.sieve.core.resolution;

import java.util.List;
import java.util.Optional;

/** Where reviewers' merge and split decisions are kept. */
public interface ResolutionDecisionStore {

    /**
     * Every decision, oldest first.
     *
     * @return the decisions
     */
    List<ResolutionDecision> all();

    /**
     * Stores a decision.
     *
     * @param decision the decision
     */
    void add(ResolutionDecision decision);

    /**
     * Removes a decision, so automatic matching decides again for that pair.
     *
     * @param id the decision id
     * @return the removed decision, empty when there was none
     */
    Optional<ResolutionDecision> remove(String id);

    /**
     * A store kept in memory only, for tests and servers run without a decisions file.
     *
     * @return a new empty store
     */
    static ResolutionDecisionStore inMemory() {
        return new FileResolutionDecisionStore(null);
    }
}
