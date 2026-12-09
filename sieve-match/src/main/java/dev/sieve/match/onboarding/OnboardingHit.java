package dev.sieve.match.onboarding;

import dev.sieve.core.match.FieldMatch;
import dev.sieve.core.model.SanctionedEntity;
import java.util.List;
import java.util.Objects;

/**
 * A list record found for a party or a wallet.
 *
 * @param entity the record
 * @param score the score with every fact weighed in
 * @param nameScore the name's own score
 * @param evidence how each fact beyond the name compared with the record
 * @param strong {@code true} when the facts make it a match rather than one to review
 * @param reason why it counts, in plain words
 */
public record OnboardingHit(
        SanctionedEntity entity,
        double score,
        double nameScore,
        List<FieldMatch> evidence,
        boolean strong,
        String reason) {

    /** Validates the hit and copies its evidence. */
    public OnboardingHit {
        Objects.requireNonNull(entity, "entity must not be null");
        Objects.requireNonNull(reason, "reason must not be null");
        evidence = evidence == null ? List.of() : List.copyOf(evidence);
    }
}
