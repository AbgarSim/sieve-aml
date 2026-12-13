package dev.sieve.server.schedule;

import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.model.ListSource;
import dev.sieve.ingest.IngestionOrchestrator;
import dev.sieve.ingest.IngestionReport;
import dev.sieve.server.config.SieveProperties;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.stereotype.Component;

/**
 * Refreshes each list on its own cadence (roadmap 3.2): {@code sieve.lists.<list>.refresh-cron} in
 * {@code application.yml}, for example {@code ofac-sdn: refresh-cron: "0 0 2 * * *"}. A list
 * without its own cron uses {@link #DEFAULT_CRON}. Each run fetches that list alone, so one slow or
 * failing site does not hold up the others.
 */
@Component
public class ListRefreshScheduler implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(ListRefreshScheduler.class);

    /** Cron for lists that do not set their own: daily at 02:00. */
    public static final String DEFAULT_CRON = "0 0 2 * * *";

    private final IngestionOrchestrator orchestrator;
    private final EntityIndex entityIndex;
    private final SieveProperties properties;

    /**
     * Creates a new list refresh scheduler.
     *
     * @param orchestrator the ingestion orchestrator
     * @param entityIndex the entity index to populate
     * @param properties the configuration with each list's cron
     */
    public ListRefreshScheduler(
            IngestionOrchestrator orchestrator,
            EntityIndex entityIndex,
            SieveProperties properties) {
        this.orchestrator = orchestrator;
        this.entityIndex = entityIndex;
        this.properties = properties;
    }

    /**
     * The cron of every list the orchestrator runs.
     *
     * @return list to cron expression
     */
    public Map<ListSource, String> schedules() {
        Map<ListSource, String> crons = new EnumMap<>(ListSource.class);
        Map<String, SieveProperties.ListProperties> lists =
                properties.lists() == null ? Map.of() : properties.lists();
        for (ListSource source : orchestrator.sources()) {
            crons.put(source, DEFAULT_CRON);
        }
        lists.forEach(
                (key, list) -> {
                    ListSource source;
                    try {
                        source = ListSource.fromString(key);
                    } catch (IllegalArgumentException e) {
                        log.warn("Unknown list in sieve.lists [key={}]", key);
                        return;
                    }
                    if (crons.containsKey(source)
                            && list != null
                            && list.refreshCron() != null
                            && !list.refreshCron().isBlank()) {
                        crons.put(source, list.refreshCron().strip());
                    }
                });
        return crons;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        schedules()
                .forEach(
                        (source, cron) -> {
                            registrar.addTriggerTask(() -> refresh(source), new CronTrigger(cron));
                            log.info("List refresh scheduled [source={}, cron={}]", source, cron);
                        });
    }

    /**
     * Refreshes one list now.
     *
     * @param source the list
     */
    public void refresh(ListSource source) {
        log.info("Scheduled list refresh starting [source={}]", source);
        try {
            IngestionReport report = orchestrator.ingest(entityIndex, Set.of(source));
            log.info(
                    "Scheduled list refresh complete [source={}, entities={}, duration={}ms]",
                    source,
                    report.totalEntitiesLoaded(),
                    report.totalDuration().toMillis());
        } catch (Exception e) {
            log.error("Scheduled list refresh failed [source={}]", source, e);
        }
    }
}
