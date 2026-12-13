package dev.sieve.core.match;

import java.util.Objects;

/**
 * How one screened fact compared with the matched record.
 *
 * @param field the fact compared: {@code dateOfBirth}, {@code placeOfBirth}, {@code country},
 *     {@code address}, {@code identifier} or {@code gender}
 * @param outcome how it compared
 * @param recordValue the record's value that decided the outcome, or the record's values when they
 *     disagree; empty when the record has none
 * @param contribution how far this fact moved the score, from -1.0 to 1.0: positive when it raised
 *     the score, negative when it lowered it, 0 when it left it unchanged
 */
public record FieldMatch(String field, Outcome outcome, String recordValue, double contribution) {

    /** How a screened fact compared with the record. */
    public enum Outcome {
        /** The record states the same value. */
        MATCH,
        /**
         * The record states a close value: same year only, off by a year, or day and month swapped.
         */
        PARTIAL,
        /** The record states a different value. */
        MISMATCH,
        /** The record does not state this fact; the score is unchanged. */
        NOT_ON_RECORD
    }

    /**
     * Compact constructor with validation.
     *
     * @throws NullPointerException if any parameter is {@code null}
     */
    public FieldMatch {
        Objects.requireNonNull(field, "field must not be null");
        Objects.requireNonNull(outcome, "outcome must not be null");
        Objects.requireNonNull(recordValue, "recordValue must not be null");
        if (contribution < -1.0 || contribution > 1.0) {
            throw new IllegalArgumentException("contribution must be between -1.0 and 1.0");
        }
    }

    /**
     * A comparison whose effect on the score is not yet known.
     *
     * @param field the fact compared
     * @param outcome how it compared
     * @param recordValue the record's value
     */
    public FieldMatch(String field, Outcome outcome, String recordValue) {
        this(field, outcome, recordValue, 0.0);
    }

    /**
     * The same comparison with its effect on the score.
     *
     * @param delta how far the score moved
     * @return a copy carrying {@code delta}
     */
    public FieldMatch withContribution(double delta) {
        return new FieldMatch(field, outcome, recordValue, delta);
    }
}
