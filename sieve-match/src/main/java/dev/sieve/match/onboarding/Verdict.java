package dev.sieve.match.onboarding;

/** The outcome of an onboarding screen, from least to most serious. */
public enum Verdict {
    /** Nothing found that needs a person to look. */
    CLEAR,
    /** Possible matches a person should review. */
    REVIEW,
    /** A record agrees on facts beyond the name, or a wallet address is listed. */
    MATCH;

    /**
     * Returns the more serious of two verdicts.
     *
     * @param other the other verdict
     * @return the more serious one
     */
    public Verdict worst(Verdict other) {
        return other.ordinal() > ordinal() ? other : this;
    }
}
