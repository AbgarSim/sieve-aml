package dev.sieve.match.onboarding;

import java.util.List;
import java.util.Objects;

/**
 * Everything screened at onboarding: the customer, the people and companies behind it and its
 * crypto wallets.
 *
 * @param customer the customer
 * @param relatedParties owners, directors, signatories and representatives
 * @param wallets wallet addresses the customer uses
 */
public record OnboardingProfile(
        OnboardingParty customer, List<OnboardingParty> relatedParties, List<String> wallets) {

    /** Validates the profile and copies its lists. */
    public OnboardingProfile {
        Objects.requireNonNull(customer, "customer must not be null");
        relatedParties = relatedParties == null ? List.of() : List.copyOf(relatedParties);
        wallets =
                wallets == null
                        ? List.of()
                        : wallets.stream()
                                .filter(Objects::nonNull)
                                .map(String::strip)
                                .filter(s -> !s.isEmpty())
                                .toList();
    }
}
