package dev.sieve.server;

import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.model.ListSource;
import dev.sieve.ingest.IngestionOrchestrator;
import dev.sieve.ingest.IngestionReport;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.support.CronExpression;

/**
 * Refreshes each list on its own schedule (roadmap 3.2), as the Spring server does: {@code
 * SIEVE_REFRESH_CRON_<LIST>} (for example {@code SIEVE_REFRESH_CRON_OFAC_SDN="0 0 2 * * *"}) for
 * one list, {@code SIEVE_REFRESH_CRON} for the others, 2 AM daily when neither is set. The cron
 * syntax is Spring's six fields, in the server's time zone. Each run fetches that list alone, so
 * one slow or failing source does not hold up the rest.
 */
final class ListRefreshSchedule implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(ListRefreshSchedule.class);

    /** When a list refreshes without a schedule of its own: 2 AM daily. */
    static final String DEFAULT_CRON = "0 0 2 * * *";

    private final IngestionOrchestrator orchestrator;
    private final EntityIndex index;
    private final ScheduledExecutorService timer =
            Executors.newSingleThreadScheduledExecutor(
                    Thread.ofPlatform().name("list-refresh").daemon().factory());

    private ListRefreshSchedule(IngestionOrchestrator orchestrator, EntityIndex index) {
        this.orchestrator = orchestrator;
        this.index = index;
    }

    /**
     * The schedule of every list the orchestrator runs.
     *
     * @param sources the lists
     * @param env reads an environment variable, {@code null} when unset
     * @return list to cron expression
     * @throws IllegalArgumentException when a schedule is not a valid cron expression
     */
    static Map<ListSource, CronExpression> schedules(
            Iterable<ListSource> sources, Function<String, String> env) {
        String fallback = blankToNull(env.apply("SIEVE_REFRESH_CRON"));
        Map<ListSource, CronExpression> crons = new EnumMap<>(ListSource.class);
        for (ListSource source : sources) {
            String own =
                    blankToNull(
                            env.apply(
                                    "SIEVE_REFRESH_CRON_"
                                            + source.name().toUpperCase(Locale.ROOT)));
            String cron = own != null ? own : fallback != null ? fallback : DEFAULT_CRON;
            try {
                crons.put(source, CronExpression.parse(cron));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(
                        "Bad refresh schedule for " + source + ": " + cron, e);
            }
        }
        return crons;
    }

    /**
     * Starts refreshing every list on its schedule.
     *
     * @param orchestrator runs the refreshes
     * @param index the index refreshed
     * @param schedules each list's schedule
     * @return the running schedule
     */
    static ListRefreshSchedule start(
            IngestionOrchestrator orchestrator,
            EntityIndex index,
            Map<ListSource, CronExpression> schedules) {
        ListRefreshSchedule schedule = new ListRefreshSchedule(orchestrator, index);
        schedules.forEach(
                (source, cron) -> {
                    schedule.next(source, cron);
                    log.info("List refresh scheduled [source={}, cron={}]", source, cron);
                });
        return schedule;
    }

    private void next(ListSource source, CronExpression cron) {
        ZonedDateTime now = ZonedDateTime.now();
        ZonedDateTime at = cron.next(now);
        if (at == null) {
            return;
        }
        timer.schedule(
                () -> {
                    refresh(source);
                    next(source, cron);
                },
                Math.max(0, Duration.between(now, at).toMillis()),
                TimeUnit.MILLISECONDS);
    }

    private void refresh(ListSource source) {
        log.info("Scheduled list refresh starting [source={}]", source);
        try {
            IngestionReport report = orchestrator.ingest(index, Set.of(source));
            log.info(
                    "Scheduled list refresh complete [source={}, entities={}, duration={}ms]",
                    source,
                    report.totalEntitiesLoaded(),
                    report.totalDuration().toMillis());
        } catch (Exception e) {
            log.error("Scheduled list refresh failed [source={}]", source, e);
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    @Override
    public void close() {
        timer.shutdownNow();
    }
}
