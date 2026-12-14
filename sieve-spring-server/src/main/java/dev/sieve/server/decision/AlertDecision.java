package dev.sieve.server.decision;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * A decision an analyst took on one hit for one customer.
 *
 * @param id the decision's id
 * @param decidedAt when it was taken
 * @param reference the customer, from the screening's {@code X-Sieve-Reference}
 * @param list the hit record's list
 * @param entityId the hit record's id
 * @param entityName the hit record's name when decided, may be {@code null}
 * @param recordDigest digest of the hit record when decided; {@code null} if it was no longer
 *     loaded. A clearance lasts only while the record keeps this digest
 * @param decision {@code CONFIRMED} (the hit is the customer) or {@code CLEARED} (a false positive)
 * @param note why
 * @param decidedBy who decided
 * @param screeningId the audit record of the screening the decision was taken on
 * @param needsReview whether a second reviewer must approve it before it applies
 * @param auditId the audit record of the decision, may be {@code null}
 * @param review the second reviewer's answer, {@code null} while there is none
 */
@Schema(description = "A decision on one hit for one customer")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AlertDecision(
        UUID id,
        Instant decidedAt,
        String reference,
        String list,
        String entityId,
        String entityName,
        String recordDigest,
        String decision,
        String note,
        String decidedBy,
        UUID screeningId,
        boolean needsReview,
        UUID auditId,
        DecisionReview review) {

    /** The hit is the customer. */
    public static final String CONFIRMED = "CONFIRMED";

    /** The hit is a false positive. */
    public static final String CLEARED = "CLEARED";

    /**
     * Where the decision stands: {@code IN_FORCE}, {@code PENDING} (waiting for a second reviewer)
     * or {@code REJECTED} (the second reviewer turned it down).
     *
     * @return the status
     */
    @JsonProperty("status")
    public String status() {
        if (!needsReview) {
            return "IN_FORCE";
        }
        if (review == null) {
            return "PENDING";
        }
        return review.approved() ? "IN_FORCE" : "REJECTED";
    }

    /**
     * Whether the decision applies now.
     *
     * @return {@code true} when in force
     */
    @JsonIgnore
    public boolean inForce() {
        return "IN_FORCE".equals(status());
    }

    /**
     * The key of the hit across lists.
     *
     * @return {@code LIST/id}
     */
    @JsonIgnore
    public String key() {
        return list + "/" + entityId;
    }

    /**
     * Whether this decision clears a hit on a record with the given digest: it is an in-force
     * clearance and the list has not changed the record since.
     *
     * @param digest the record's digest now
     * @return {@code true} when the hit should not alert
     */
    public boolean clears(String digest) {
        return CLEARED.equals(decision)
                && inForce()
                && recordDigest != null
                && recordDigest.equals(digest);
    }
}
