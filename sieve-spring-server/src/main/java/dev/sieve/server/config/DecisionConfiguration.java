package dev.sieve.server.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.server.audit.AuditTrail;
import dev.sieve.server.audit.ScreeningAuditRecorder;
import dev.sieve.server.decision.AlertDecisionStore;
import dev.sieve.server.decision.AlertDecisions;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/** Alert handling (roadmap 4.4). */
@Configuration
public class DecisionConfiguration {

    /**
     * Creates the store of decisions on hits.
     *
     * @param jdbc access to the database
     * @return the store
     */
    @Bean
    public AlertDecisionStore alertDecisionStore(JdbcTemplate jdbc) {
        return new AlertDecisionStore(jdbc);
    }

    /**
     * Creates the service that takes, reviews and applies decisions.
     *
     * @param store the decisions
     * @param trail the screenings they are taken on
     * @param recorder stores each decision in the audit trail
     * @param entityIndex the loaded records
     * @param properties the second-review setting
     * @param objectMapper reads stored results
     * @return the service
     */
    @Bean
    public AlertDecisions alertDecisions(
            AlertDecisionStore store,
            AuditTrail trail,
            ScreeningAuditRecorder recorder,
            EntityIndex entityIndex,
            SieveProperties properties,
            ObjectMapper objectMapper) {
        return new AlertDecisions(store, trail, recorder, entityIndex, properties, objectMapper);
    }
}
