package dev.sieve.server.dto;

import com.fasterxml.jackson.annotation.JsonRawValue;
import dev.sieve.server.audit.AuditRecord;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * One stored screening, as the audit API returns it.
 *
 * <p>{@code request}, {@code result} and {@code dataset} are the stored JSON exactly as hashed.
 */
@Schema(description = "One stored screening from the audit trail")
public record AuditRecordDto(
        @Schema(description = "Position in the trail, from 1 with no gaps") long seq,
        @Schema(description = "Record id, the auditId the screening response carried") UUID id,
        @Schema(description = "When the screening ran") Instant recordedAt,
        @Schema(description = "What was screened", example = "NAME") String kind,
        @Schema(description = "Shared by the records of one batch request", nullable = true)
                UUID batchId,
        @Schema(description = "X-Sieve-Actor header of the request", nullable = true) String actor,
        @Schema(description = "X-Sieve-Reference header of the request", nullable = true)
                String reference,
        @Schema(description = "Screened value") String query,
        @Schema(description = "MATCH or NO_MATCH") String outcome,
        @Schema(description = "Number of results returned") int matchCount,
        @Schema(description = "Best score among the results", nullable = true) Double topScore,
        @Schema(description = "Threshold used") double threshold,
        @Schema(description = "Sieve version and match engine that scored it")
                String algorithmVersion,
        @Schema(description = "Short hash of the dataset object") String datasetVersion,
        @Schema(description = "Screening time in milliseconds") long durationMs,
        @JsonRawValue @Schema(description = "The request as sent") String request,
        @JsonRawValue @Schema(description = "The results returned") String result,
        @JsonRawValue
                @Schema(description = "Loaded lists at the time: entities per list, last update")
                String dataset,
        @Schema(description = "Hash of the record before (64 zeros for the first)") String prevHash,
        @Schema(description = "SHA-256 of this record chained to prevHash") String hash) {

    /**
     * Converts a stored record.
     *
     * @param r the record
     * @return the DTO
     */
    public static AuditRecordDto from(AuditRecord r) {
        var e = r.entry();
        return new AuditRecordDto(
                r.seq(),
                e.id(),
                e.recordedAt(),
                e.kind(),
                e.batchId(),
                e.actor(),
                e.reference(),
                e.query(),
                e.outcome(),
                e.matchCount(),
                e.topScore(),
                e.threshold(),
                e.algorithmVersion(),
                e.datasetVersion(),
                e.durationMs(),
                e.request(),
                e.result(),
                e.dataset(),
                r.prevHash(),
                r.hash());
    }
}
