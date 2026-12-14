package dev.sieve.server.monitoring;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * One change in a monitored customer's hits.
 *
 * @param id position in the event log, increasing
 * @param at when it was found
 * @param runId the monitoring run that found it; {@code null} when the customer was added or
 *     updated
 * @param cause {@code ADDED}, {@code UPDATED}, {@code DATASET} (a new dataset version) or {@code
 *     MANUAL} (a run asked for through the API)
 * @param reference the customer
 * @param change {@code NEW}, {@code CHANGED} (the list changed the record) or {@code REMOVED} (no
 *     longer a hit)
 * @param list the record's list
 * @param entityId the record's id
 * @param name the record's primary name
 * @param score the score now, {@code null} for a removed hit
 * @param previousScore the score before, {@code null} for a new hit
 * @param datasetVersion the dataset version screened against, may be {@code null}
 * @param auditId the audit record of the screening that found it
 * @param cleared whether the customer is cleared for this record by a decision in force; such a
 *     change is logged but not sent to the webhook
 */
@Schema(description = "A change in a monitored customer's hits")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record MonitoringEvent(
        long id,
        Instant at,
        UUID runId,
        String cause,
        String reference,
        String change,
        String list,
        String entityId,
        String name,
        Double score,
        Double previousScore,
        String datasetVersion,
        UUID auditId,
        boolean cleared) {}
