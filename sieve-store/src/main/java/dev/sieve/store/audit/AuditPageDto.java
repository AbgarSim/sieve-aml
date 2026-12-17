package dev.sieve.store.audit;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * A page of audit records, newest first.
 *
 * @param records the records
 * @param nextBefore pass as {@code before} to get the next page; {@code null} on the last page
 */
@Schema(description = "A page of audit records, newest first")
public record AuditPageDto(
        List<AuditRecordDto> records,
        @Schema(description = "Pass as 'before' for the next page; absent on the last page")
                Long nextBefore) {}
