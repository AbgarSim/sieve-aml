package dev.sieve.match.onboarding;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The screening result of one party or one wallet.
 *
 * @param party the party, empty for a wallet
 * @param wallet the wallet address, empty for a party
 * @param hits the records found, best first
 * @param verdict the party's verdict
 * @param notes notes such as a missing date of birth
 */
public record PartyResult(
        Optional<OnboardingParty> party,
        Optional<String> wallet,
        List<OnboardingHit> hits,
        Verdict verdict,
        List<String> notes) {

    /** Validates the result and copies its lists. */
    public PartyResult {
        Objects.requireNonNull(party, "party must not be null");
        Objects.requireNonNull(wallet, "wallet must not be null");
        Objects.requireNonNull(verdict, "verdict must not be null");
        hits = hits == null ? List.of() : List.copyOf(hits);
        notes = notes == null ? List.of() : List.copyOf(notes);
    }

    /**
     * Describes who this result is about, such as "Owner Jane Doe" or "Wallet 0x12...".
     *
     * @return the label
     */
    public String label() {
        return party.map(
                        p ->
                                Character.toUpperCase(p.role().charAt(0))
                                        + p.role().substring(1)
                                        + " "
                                        + p.name())
                .orElseGet(() -> "Wallet " + wallet.orElse(""));
    }
}
