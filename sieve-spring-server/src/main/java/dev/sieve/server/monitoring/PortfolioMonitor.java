package dev.sieve.server.monitoring;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.match.MatchEngine;
import dev.sieve.ingest.IngestionOrchestrator;
import dev.sieve.server.audit.ScreeningAuditRecorder;
import dev.sieve.server.config.SieveProperties;
import dev.sieve.server.dto.ScreeningRequestDto;
import dev.sieve.server.mapper.ScreeningMapper;
import dev.sieve.store.decision.AlertDecisions;
import dev.sieve.store.monitoring.MonitoringStore;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Ongoing monitoring (roadmap 4.3) on the Spring server: the shared {@link
 * dev.sieve.store.monitoring.PortfolioMonitor} with this server's request mapping and settings.
 */
public class PortfolioMonitor extends dev.sieve.store.monitoring.PortfolioMonitor {

    /** Turns request DTOs into the JSON fields the portfolio keeps, and back. */
    private static final ObjectMapper REQUESTS = new ObjectMapper();

    private static final TypeReference<Map<String, Object>> FIELDS = new TypeReference<>() {};

    /**
     * Creates the monitor.
     *
     * @param store the portfolio
     * @param engine scores the screenings
     * @param index the screening index
     * @param mapper turns stored requests into screening requests
     * @param properties the screening defaults
     * @param recorder stores every screening in the audit trail
     * @param orchestrator names the dataset version; may be {@code null}
     * @param webhook receives each run that found changes
     * @param decisions the decisions in force, so cleared hits are marked; may be {@code null}
     */
    public PortfolioMonitor(
            MonitoringStore store,
            MatchEngine engine,
            EntityIndex index,
            ScreeningMapper mapper,
            SieveProperties properties,
            ScreeningAuditRecorder recorder,
            IngestionOrchestrator orchestrator,
            Consumer<Run> webhook,
            AlertDecisions decisions) {
        super(
                store,
                engine,
                index,
                request ->
                        mapper.toDomain(
                                REQUESTS.convertValue(request, ScreeningRequestDto.class),
                                properties.screening().defaultThreshold()),
                properties.screening().maxResults(),
                properties.monitoring() == null || properties.monitoring().enabled(),
                recorder,
                orchestrator,
                webhook,
                decisions);
    }

    /**
     * Adds a customer to the portfolio, or replaces the request of one already in it, and screens
     * it now.
     *
     * @param reference the caller's customer id
     * @param request the screening request to monitor the customer with
     * @param actor who asks, may be {@code null}
     * @return the customer, its hits and the changes
     */
    public Added add(String reference, ScreeningRequestDto request, String actor) {
        return monitor(reference, REQUESTS.convertValue(request, FIELDS), actor);
    }
}
