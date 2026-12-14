package dev.sieve.server.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.match.MatchEngine;
import dev.sieve.ingest.IngestionOrchestrator;
import dev.sieve.server.audit.ScreeningAuditRecorder;
import dev.sieve.server.decision.AlertDecisions;
import dev.sieve.server.mapper.ScreeningMapper;
import dev.sieve.server.monitoring.MonitoringStore;
import dev.sieve.server.monitoring.MonitoringWebhook;
import dev.sieve.server.monitoring.PortfolioMonitor;
import java.net.URI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** Ongoing monitoring of the customer portfolio (roadmap 4.3). */
@Configuration
public class MonitoringConfiguration {

    private static final Logger log = LoggerFactory.getLogger(MonitoringConfiguration.class);

    /**
     * Creates the store of monitored customers, their hits and the change log.
     *
     * @param jdbc access to the database
     * @param transactions runs each customer's update in one transaction
     * @param objectMapper writes the stored requests
     * @return the store
     */
    @Bean
    public MonitoringStore monitoringStore(
            JdbcTemplate jdbc, TransactionTemplate transactions, ObjectMapper objectMapper) {
        return new MonitoringStore(jdbc, transactions, objectMapper);
    }

    /**
     * Creates the monitor and has it re-screen the portfolio after every new dataset version.
     *
     * @param store the portfolio
     * @param matchEngine scores the screenings
     * @param entityIndex the screening index
     * @param mapper turns stored requests into screening requests
     * @param properties the screening and monitoring settings
     * @param recorder stores each screening in the audit trail
     * @param orchestrator records dataset versions
     * @param objectMapper writes the webhook body
     * @param decisions the decisions in force, so changes on cleared hits are not sent
     * @return the monitor
     */
    @Bean(destroyMethod = "close")
    public PortfolioMonitor portfolioMonitor(
            MonitoringStore store,
            MatchEngine matchEngine,
            EntityIndex entityIndex,
            ScreeningMapper mapper,
            SieveProperties properties,
            ScreeningAuditRecorder recorder,
            IngestionOrchestrator orchestrator,
            ObjectMapper objectMapper,
            ObjectProvider<AlertDecisions> decisions) {
        String url = properties.monitoring().webhookUrl();
        MonitoringWebhook webhook =
                url == null || url.isBlank()
                        ? null
                        : new MonitoringWebhook(URI.create(url.trim()), objectMapper);
        PortfolioMonitor monitor =
                new PortfolioMonitor(
                        store,
                        matchEngine,
                        entityIndex,
                        mapper,
                        properties,
                        recorder,
                        orchestrator,
                        webhook,
                        decisions.getIfAvailable());
        orchestrator.onDatasetVersion(monitor::onDatasetVersion);
        log.info(
                "Customer monitoring {} [webhook={}]",
                properties.monitoring().enabled() ? "on" : "off",
                webhook == null ? "none" : URI.create(url.trim()).getHost());
        return monitor;
    }
}
