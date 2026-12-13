package dev.sieve.server.audit;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

/**
 * One screening as it is handed to the audit trail, before it gets its place in the chain.
 *
 * @param id unique id of the record, returned to the caller as {@code auditId}
 * @param recordedAt when the screening ran; kept to the microsecond, as PostgreSQL stores it
 * @param kind what was screened, for example {@code NAME} or {@code BATCH_NAME}
 * @param batchId shared by every record of one batch request, otherwise {@code null}
 * @param actor who asked, from the {@code X-Sieve-Actor} header, may be {@code null}
 * @param reference the caller's own reference (customer or case id), may be {@code null}
 * @param query the name or value that was screened
 * @param outcome {@code MATCH} or {@code NO_MATCH}
 * @param matchCount number of results returned
 * @param topScore best score among the results, {@code null} when there were none
 * @param threshold the threshold the screening used
 * @param algorithmVersion the Sieve version and match engine that scored it
 * @param datasetVersion short hash of {@code dataset}
 * @param durationMs how long the screening took
 * @param request the request as JSON
 * @param result the results as JSON
 * @param dataset the loaded lists at the time (counts per list and last update) as JSON
 */
public record AuditEntry(
        UUID id,
        Instant recordedAt,
        String kind,
        UUID batchId,
        String actor,
        String reference,
        String query,
        String outcome,
        int matchCount,
        Double topScore,
        double threshold,
        String algorithmVersion,
        String datasetVersion,
        long durationMs,
        String request,
        String result,
        String dataset) {

    public AuditEntry {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(recordedAt, "recordedAt must not be null");
        Objects.requireNonNull(kind, "kind must not be null");
        Objects.requireNonNull(query, "query must not be null");
        Objects.requireNonNull(outcome, "outcome must not be null");
        Objects.requireNonNull(algorithmVersion, "algorithmVersion must not be null");
        Objects.requireNonNull(datasetVersion, "datasetVersion must not be null");
        Objects.requireNonNull(request, "request must not be null");
        Objects.requireNonNull(result, "result must not be null");
        Objects.requireNonNull(dataset, "dataset must not be null");
        recordedAt = recordedAt.truncatedTo(ChronoUnit.MICROS);
    }
}
