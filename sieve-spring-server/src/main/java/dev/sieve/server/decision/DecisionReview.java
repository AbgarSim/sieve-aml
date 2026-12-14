package dev.sieve.server.decision;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * A second reviewer's answer to a decision.
 *
 * @param id the review's id
 * @param reviewedAt when it was given
 * @param reviewer who gave it; never the person who took the decision
 * @param approved whether the decision was approved
 * @param note the reviewer's note, may be {@code null}
 * @param auditId the audit record of the review, may be {@code null}
 */
@Schema(description = "A second reviewer's answer to a decision")
public record DecisionReview(
        UUID id,
        Instant reviewedAt,
        String reviewer,
        boolean approved,
        String note,
        UUID auditId) {}
