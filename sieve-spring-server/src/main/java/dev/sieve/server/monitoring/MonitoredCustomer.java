package dev.sieve.server.monitoring;

import dev.sieve.server.dto.ScreeningRequestDto;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * A customer in the monitored portfolio.
 *
 * @param reference the caller's customer id, unique in the portfolio
 * @param request the screening request the customer is re-screened with
 * @param addedAt when the customer was first added
 * @param addedBy who added them, from the {@code X-Sieve-Actor} header, may be {@code null}
 * @param lastScreenedAt when the customer was last screened
 * @param lastDatasetVersion the dataset version of the last screening, may be {@code null}
 * @param lastAuditId the audit record of the last screening, may be {@code null}
 */
@Schema(description = "A customer in the monitored portfolio")
public record MonitoredCustomer(
        String reference,
        ScreeningRequestDto request,
        Instant addedAt,
        String addedBy,
        Instant lastScreenedAt,
        String lastDatasetVersion,
        UUID lastAuditId) {}
