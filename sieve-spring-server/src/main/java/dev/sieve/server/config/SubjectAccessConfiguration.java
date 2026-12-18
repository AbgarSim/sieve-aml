package dev.sieve.server.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.server.audit.ScreeningAuditRecorder;
import dev.sieve.store.audit.AuditTrail;
import dev.sieve.store.decision.AlertDecisionStore;
import dev.sieve.store.monitoring.MonitoringStore;
import dev.sieve.store.subjectaccess.SubjectAccess;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Subject access reports (Article 15 GDPR) drafted from the stored compliance records. */
@Configuration
public class SubjectAccessConfiguration {

    /**
     * Creates the service that drafts subject access reports.
     *
     * @param trail the screenings
     * @param decisions the decisions on their alerts
     * @param monitoring the monitored customers
     * @param recorder stores the record of each answer
     * @param properties the audit retention setting
     * @param objectMapper reads stored JSON
     * @return the service
     */
    @Bean
    public SubjectAccess subjectAccess(
            AuditTrail trail,
            AlertDecisionStore decisions,
            MonitoringStore monitoring,
            ScreeningAuditRecorder recorder,
            SieveProperties properties,
            ObjectMapper objectMapper) {
        return new SubjectAccess(
                trail,
                decisions,
                monitoring,
                recorder,
                objectMapper,
                properties.audit() == null ? 0 : properties.audit().retentionDays(),
                Clock.systemUTC());
    }
}
