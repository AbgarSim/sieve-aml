package dev.sieve.core.resolution;

import java.time.Instant;
import java.util.Objects;

/**
 * A reviewer's decision about whether two records describe the same party, kept across refreshes
 * because records carry stable ids.
 *
 * @param id the decision id
 * @param kind {@link Kind#MERGE} to treat the two records as one entity, {@link Kind#SPLIT} to keep
 *     them apart whatever automatic matching finds
 * @param entityId one record id, for example {@code ofac-sdn-36735}
 * @param otherEntityId the other record id
 * @param decidedAt when the decision was taken
 * @param decidedBy who took it; empty when not given
 * @param note why; empty when not given
 */
public record ResolutionDecision(
        String id,
        Kind kind,
        String entityId,
        String otherEntityId,
        Instant decidedAt,
        String decidedBy,
        String note) {

    /** What the decision does. */
    public enum Kind {
        /** The two records are the same party: their entities are joined. */
        MERGE,
        /** The two records are different parties: the second is taken out of the first's entity. */
        SPLIT
    }

    /**
     * Compact constructor with validation.
     *
     * @throws NullPointerException if a required value is {@code null}
     * @throws IllegalArgumentException if an id is blank or both record ids are the same
     */
    public ResolutionDecision {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(kind, "kind must not be null");
        Objects.requireNonNull(entityId, "entityId must not be null");
        Objects.requireNonNull(otherEntityId, "otherEntityId must not be null");
        Objects.requireNonNull(decidedAt, "decidedAt must not be null");
        if (id.isBlank() || entityId.isBlank() || otherEntityId.isBlank()) {
            throw new IllegalArgumentException("ids must not be blank");
        }
        if (entityId.equals(otherEntityId)) {
            throw new IllegalArgumentException("entityId and otherEntityId must differ");
        }
        decidedBy = decidedBy == null ? "" : decidedBy;
        note = note == null ? "" : note;
    }
}
