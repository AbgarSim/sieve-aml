package dev.sieve.server.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.match.MatchEngine;
import dev.sieve.ingest.IngestionOrchestrator;
import dev.sieve.store.audit.AuditRecorder;
import dev.sieve.store.audit.AuditTrail;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.info.BuildProperties;
import org.springframework.stereotype.Component;

/**
 * The Spring server's {@link AuditRecorder}: takes the build version from Spring Boot's build info
 * and the dataset version log from the ingestion orchestrator.
 */
@Component
public class ScreeningAuditRecorder extends AuditRecorder {

    /**
     * Creates the recorder.
     *
     * @param trail where records go
     * @param index the screening index, read for the dataset version
     * @param matchEngine the engine that scores screenings, named in the algorithm version
     * @param objectMapper writes the JSON columns
     * @param buildProperties the server's build, for its version; absent in tests
     */
    public ScreeningAuditRecorder(
            AuditTrail trail,
            EntityIndex index,
            MatchEngine matchEngine,
            ObjectMapper objectMapper,
            ObjectProvider<BuildProperties> buildProperties) {
        this(trail, index, matchEngine, objectMapper, buildProperties, null);
    }

    /**
     * Creates the recorder, naming the numbered dataset version in each record when the
     * orchestrator keeps one.
     *
     * @param trail where records go
     * @param index the screening index, read for the dataset version
     * @param matchEngine the engine that scores screenings, named in the algorithm version
     * @param objectMapper writes the JSON columns
     * @param buildProperties the server's build, for its version; absent in tests
     * @param orchestrator the ingestion orchestrator, whose dataset version log names the data
     */
    @Autowired
    public ScreeningAuditRecorder(
            AuditTrail trail,
            EntityIndex index,
            MatchEngine matchEngine,
            ObjectMapper objectMapper,
            ObjectProvider<BuildProperties> buildProperties,
            ObjectProvider<IngestionOrchestrator> orchestrator) {
        super(
                trail,
                index,
                matchEngine,
                objectMapper,
                Optional.ofNullable(buildProperties.getIfAvailable())
                        .map(BuildProperties::getVersion)
                        .orElse("dev"),
                orchestrator == null
                        ? null
                        : Optional.ofNullable(orchestrator.getIfAvailable())
                                .flatMap(IngestionOrchestrator::datasetVersions)
                                .orElse(null));
    }
}
