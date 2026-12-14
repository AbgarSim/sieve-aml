package dev.sieve.server.monitoring;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/**
 * A record a monitored customer currently matches.
 *
 * @param list the list the record is on
 * @param entityId the record's id on that list
 * @param name the record's primary name
 * @param score the latest match score
 * @param recordDigest digest of the record's content when it was last screened; a different digest
 *     after a refresh means the list changed the record
 * @param firstSeenAt when the customer first matched the record
 * @param firstDatasetVersion the dataset version it was first seen in, may be {@code null}
 */
@Schema(description = "A record a monitored customer currently matches")
public record MonitoringHit(
        String list,
        String entityId,
        String name,
        double score,
        String recordDigest,
        Instant firstSeenAt,
        String firstDatasetVersion) {

    /**
     * The key that identifies the record across lists.
     *
     * @return {@code LIST/id}
     */
    public String key() {
        return list + "/" + entityId;
    }
}
