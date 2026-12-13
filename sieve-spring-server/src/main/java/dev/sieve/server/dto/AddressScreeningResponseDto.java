package dev.sieve.server.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Outbound DTO for an address screening response.
 *
 * @param query the original address query
 * @param totalMatches total number of matching results
 * @param screenedAt timestamp of the screening
 * @param results the list of address match results
 * @param auditId id of the audit record storing this screening, or {@code null}
 */
@Schema(description = "Address screening response containing matched entities")
public record AddressScreeningResponseDto(
        @Schema(description = "Original address query") String query,
        @Schema(description = "Total number of matches") int totalMatches,
        @Schema(description = "Timestamp of the screening") Instant screenedAt,
        @Schema(description = "Address match results sorted by score descending")
                List<AddressMatchResultDto> results,
        @JsonInclude(JsonInclude.Include.NON_NULL)
                @Schema(
                        description =
                                "Id of the audit record that stores this screening; absent when"
                                        + " it could not be stored",
                        nullable = true)
                UUID auditId) {

    /**
     * Returns this response with the id of its audit record.
     *
     * @param id the audit record id
     * @return the response
     */
    public AddressScreeningResponseDto withAuditId(UUID id) {
        return new AddressScreeningResponseDto(query, totalMatches, screenedAt, results, id);
    }
}
