package dev.sieve.server.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Outbound DTO for a screening response.
 *
 * @param query the original query name
 * @param totalMatches total number of matching results
 * @param screenedAt timestamp of the screening
 * @param results the list of match results
 * @param auditId id of the audit record storing this screening, or {@code null}
 * @param openMatches results that still alert for the customer named in {@code X-Sieve-Reference}:
 *     all but those cleared by a decision in force; absent without a reference
 */
@Schema(description = "Screening response containing matched sanctioned entities")
public record ScreeningResponseDto(
        @Schema(description = "Original query name") String query,
        @Schema(description = "Total number of matches") int totalMatches,
        @Schema(description = "Timestamp of the screening") Instant screenedAt,
        @Schema(description = "Match results sorted by score descending")
                List<MatchResultDto> results,
        @JsonInclude(JsonInclude.Include.NON_NULL)
                @Schema(
                        description =
                                "Id of the audit record that stores this screening; absent when"
                                        + " it could not be stored",
                        nullable = true)
                UUID auditId,
        @JsonInclude(JsonInclude.Include.NON_NULL)
                @Schema(
                        description =
                                "Results that still alert for the customer named in"
                                        + " X-Sieve-Reference: all but those cleared by a decision"
                                        + " in force; absent without a reference",
                        nullable = true)
                Integer openMatches) {

    /**
     * Creates a response not yet stored in the audit trail.
     *
     * @param query the screened name
     * @param totalMatches number of results
     * @param screenedAt when it ran
     * @param results the results
     */
    public ScreeningResponseDto(
            String query, int totalMatches, Instant screenedAt, List<MatchResultDto> results) {
        this(query, totalMatches, screenedAt, results, null, null);
    }

    /**
     * Returns this response with the id of its audit record.
     *
     * @param id the audit record id
     * @return the response
     */
    public ScreeningResponseDto withAuditId(UUID id) {
        return new ScreeningResponseDto(query, totalMatches, screenedAt, results, id, openMatches);
    }

    /**
     * Returns this response with its results marked with the decisions in force.
     *
     * @param marked the results, in the same order
     * @param open how many still alert
     * @return the response
     */
    public ScreeningResponseDto withDecisions(List<MatchResultDto> marked, int open) {
        return new ScreeningResponseDto(query, totalMatches, screenedAt, marked, auditId, open);
    }
}
