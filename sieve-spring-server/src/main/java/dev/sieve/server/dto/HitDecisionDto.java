package dev.sieve.server.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * The decision in force on a hit for the screened customer.
 *
 * @param id the decision's id
 * @param decision {@code CONFIRMED} or {@code CLEARED}
 * @param decidedBy who decided
 * @param decidedAt when
 * @param note why
 * @param recordChanged whether the list changed the record since; a clearance then no longer
 *     applies and the hit alerts again
 */
@Schema(description = "The decision in force on this hit for the screened customer")
public record HitDecisionDto(
        UUID id,
        @Schema(example = "CLEARED") String decision,
        String decidedBy,
        Instant decidedAt,
        String note,
        boolean recordChanged) {}
