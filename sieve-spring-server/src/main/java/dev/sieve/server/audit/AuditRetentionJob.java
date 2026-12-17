package dev.sieve.server.audit;

import dev.sieve.server.config.SieveProperties;
import dev.sieve.store.audit.AuditTrail;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Removes audit records older than {@code sieve.audit.retention-days}, once a day. Does nothing
 * while the setting is 0, the default.
 */
@Component
public class AuditRetentionJob {

    private static final Logger log = LoggerFactory.getLogger(AuditRetentionJob.class);

    private final AuditTrail trail;
    private final SieveProperties properties;

    /**
     * Creates the job.
     *
     * @param trail the audit trail
     * @param properties holds the retention period
     */
    public AuditRetentionJob(AuditTrail trail, SieveProperties properties) {
        this.trail = trail;
        this.properties = properties;
    }

    /** Runs the purge on the configured schedule. */
    @Scheduled(cron = "${sieve.audit.purge-cron:0 30 4 * * *}")
    public void run() {
        purge(Instant.now());
    }

    /**
     * Removes the records that are past retention at the given time.
     *
     * @param now the current time
     * @return the number of records removed
     */
    long purge(Instant now) {
        int days = properties.audit() == null ? 0 : properties.audit().retentionDays();
        if (days <= 0) {
            return 0;
        }
        Instant cutoff = now.minus(Duration.ofDays(days));
        long removed = trail.purgeRecordedBefore(cutoff);
        if (removed > 0) {
            log.info("Audit records past retention removed [count={}, before={}]", removed, cutoff);
        }
        return removed;
    }
}
