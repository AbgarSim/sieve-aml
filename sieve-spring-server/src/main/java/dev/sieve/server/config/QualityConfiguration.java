package dev.sieve.server.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.geo.CountryNormalizer;
import dev.sieve.ingest.IngestionOrchestrator;
import dev.sieve.ingest.dataset.DataQuality;
import dev.sieve.server.quality.QualityChecker;
import dev.sieve.server.quality.QualityStore;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/** Data quality reports (roadmap 4.5). */
@Configuration
public class QualityConfiguration {

    /**
     * Creates the store of quality reports.
     *
     * @param jdbc access to the database
     * @param objectMapper writes the reports
     * @return the store
     */
    @Bean
    public QualityStore qualityStore(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        return new QualityStore(jdbc, objectMapper);
    }

    /**
     * Creates the checker and has it check every list each new dataset version changes.
     *
     * @param store where reports go
     * @param properties the limits
     * @param orchestrator records dataset versions and raises alerts
     * @return the checker
     */
    @Bean
    public QualityChecker qualityChecker(
            QualityStore store, SieveProperties properties, IngestionOrchestrator orchestrator) {
        SieveProperties.QualityProperties q = properties.quality();
        DataQuality quality =
                new DataQuality(
                        new DataQuality.Limits(
                                q.unusableName(), q.badBirthDate(), q.unresolvedCountry()),
                        CountryNormalizer.standard(),
                        Clock.systemUTC());
        QualityChecker checker = new QualityChecker(quality, store, orchestrator);
        orchestrator.onDatasetVersion(checker::onDatasetVersion);
        return checker;
    }
}
