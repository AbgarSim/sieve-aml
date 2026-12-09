package dev.sieve.match.onboarding;

import java.util.List;
import java.util.Objects;

/**
 * The result of an onboarding screen.
 *
 * @param verdict the overall verdict, the most serious of the parties'
 * @param reasons why, one line per party or wallet that needs attention
 * @param parties each party's and wallet's result, customer first
 * @param threshold the match threshold used
 */
public record OnboardingResult(
        Verdict verdict, List<String> reasons, List<PartyResult> parties, double threshold) {

    /** Validates the result and copies its lists. */
    public OnboardingResult {
        Objects.requireNonNull(verdict, "verdict must not be null");
        reasons = reasons == null ? List.of() : List.copyOf(reasons);
        parties = parties == null ? List.of() : List.copyOf(parties);
    }
}
