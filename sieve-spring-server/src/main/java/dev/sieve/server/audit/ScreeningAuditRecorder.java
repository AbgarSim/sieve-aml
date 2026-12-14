package dev.sieve.server.audit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.index.IndexStats;
import dev.sieve.core.match.DeduplicatingMatchEngine;
import dev.sieve.core.match.FieldMatch;
import dev.sieve.core.match.MatchEngine;
import dev.sieve.core.match.MatchResult;
import dev.sieve.ingest.IngestionOrchestrator;
import dev.sieve.ingest.dataset.DatasetVersion;
import dev.sieve.ingest.dataset.DatasetVersions;
import dev.sieve.match.CompositeMatchEngine;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.info.BuildProperties;
import org.springframework.stereotype.Component;

/**
 * Turns screenings into audit records and appends them to the {@link AuditTrail}.
 *
 * <p>A failure to write is logged at ERROR and never fails the screening itself; the response then
 * carries no {@code auditId}, so a caller can tell the screening was not recorded.
 */
@Component
public class ScreeningAuditRecorder {

    private static final Logger log = LoggerFactory.getLogger(ScreeningAuditRecorder.class);
    private static final int MAX_HEADER_LENGTH = 255;

    private final AuditTrail trail;
    private final EntityIndex index;
    private final ObjectMapper objectMapper;
    private final String algorithmVersion;
    private final DatasetVersions datasetVersions;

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
        this.datasetVersions =
                orchestrator == null
                        ? null
                        : Optional.ofNullable(orchestrator.getIfAvailable())
                                .flatMap(IngestionOrchestrator::datasetVersions)
                                .orElse(null);
        this.trail = Objects.requireNonNull(trail, "trail must not be null");
        this.index = Objects.requireNonNull(index, "index must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        BuildProperties build = buildProperties.getIfAvailable();
        String version = build == null ? "dev" : build.getVersion();
        this.algorithmVersion = "sieve " + version + " " + algorithmName(matchEngine);
    }

    /**
     * One screened value and its results, as the controller saw them.
     *
     * @param query the screened value
     * @param request the request as the caller sent it
     * @param threshold the threshold the screening used
     * @param results the results returned to the caller
     * @param durationMs how long it took
     */
    public record Screening(
            String query,
            Object request,
            double threshold,
            List<MatchResult> results,
            long durationMs) {}

    /**
     * The engine's name for the algorithm version: a resolving engine is named after the engine it
     * wraps, with {@code +resolution}.
     */
    /**
     * The algorithm version this server records with each screening.
     *
     * @return the Sieve version and match engine
     */
    public String algorithmVersion() {
        return algorithmVersion;
    }

    static String algorithmName(MatchEngine engine) {
        if (engine instanceof DeduplicatingMatchEngine resolving) {
            return algorithmName(resolving.delegate()) + "+resolution";
        }
        if (engine instanceof CompositeMatchEngine composite) {
            return composite.algorithmName();
        }
        return engine.getClass().getSimpleName();
    }

    /**
     * Records a single screening.
     *
     * @param kind what was screened, for example {@code NAME}
     * @param caller who asked and their reference
     * @param screening the screening
     * @return the record id, or empty when it could not be stored
     */
    public Optional<UUID> record(String kind, Caller caller, Screening screening) {
        List<UUID> ids = recordAll(kind, null, caller, List.of(screening));
        return ids.isEmpty() ? Optional.empty() : Optional.of(ids.get(0));
    }

    /**
     * Records the screenings of one batch request in one transaction.
     *
     * @param kind what was screened, for example {@code BATCH_NAME}
     * @param batchId shared by all records of the batch, or {@code null}
     * @param caller who asked and their reference
     * @param screenings the screenings, in request order
     * @return the record ids in the same order, or an empty list when they could not be stored
     */
    public List<UUID> recordAll(
            String kind, UUID batchId, Caller caller, List<Screening> screenings) {
        return recordEach(
                kind, batchId, Collections.nCopies(screenings.size(), caller), screenings);
    }

    /**
     * Records screenings made for different callers, such as one monitoring run over many
     * customers, in one transaction.
     *
     * @param kind what was screened, for example {@code MONITORING}
     * @param batchId shared by all records, or {@code null}
     * @param callers who asked and their reference, one per screening
     * @param screenings the screenings
     * @return the record ids in the same order, or an empty list when they could not be stored
     */
    public List<UUID> recordEach(
            String kind, UUID batchId, List<Caller> callers, List<Screening> screenings) {
        if (callers.size() != screenings.size()) {
            throw new IllegalArgumentException("one caller is needed per screening");
        }
        try {
            String dataset = datasetJson();
            String datasetVersion = datasetVersion(dataset);
            Instant now = Instant.now();
            List<AuditEntry> entries = new ArrayList<>(screenings.size());
            for (int i = 0; i < screenings.size(); i++) {
                Screening s = screenings.get(i);
                Caller caller = callers.get(i);
                Double top =
                        s.results().stream()
                                .mapToDouble(MatchResult::score)
                                .boxed()
                                .max(Double::compare)
                                .orElse(null);
                entries.add(
                        new AuditEntry(
                                UUID.randomUUID(),
                                now,
                                kind,
                                batchId,
                                caller.actor(),
                                caller.reference(),
                                s.query(),
                                s.results().isEmpty() ? "NO_MATCH" : "MATCH",
                                s.results().size(),
                                top,
                                s.threshold(),
                                algorithmVersion,
                                datasetVersion,
                                s.durationMs(),
                                objectMapper.writeValueAsString(s.request()),
                                objectMapper.writeValueAsString(hits(s.results())),
                                dataset));
            }
            return trail.append(entries).stream().map(r -> r.entry().id()).toList();
        } catch (RuntimeException | JsonProcessingException e) {
            log.error(
                    "Screening audit write failed [kind={}, screenings={}]",
                    kind,
                    screenings.size(),
                    e);
            return List.of();
        }
    }

    /**
     * Records a screening whose results are not name matches, such as an address, wallet or
     * onboarding scan. The result is stored as the caller received it.
     *
     * @param kind what was screened, for example {@code WALLET}
     * @param caller who asked and their reference
     * @param query the screened value
     * @param request the request as the caller sent it
     * @param threshold the threshold used, or 1.0 for an exact lookup
     * @param outcome {@code MATCH} or {@code NO_MATCH}, or the scan's verdict such as {@code
     *     REVIEW}
     * @param matchCount number of records found
     * @param topScore best score among them, or {@code null}
     * @param result what the caller received
     * @param durationMs how long it took
     * @return the record id, or empty when it could not be stored
     */
    public Optional<UUID> recordResult(
            String kind,
            Caller caller,
            String query,
            Object request,
            double threshold,
            String outcome,
            int matchCount,
            Double topScore,
            Object result,
            long durationMs) {
        try {
            String dataset = datasetJson();
            AuditEntry entry =
                    new AuditEntry(
                            UUID.randomUUID(),
                            Instant.now(),
                            kind,
                            null,
                            caller.actor(),
                            caller.reference(),
                            query == null ? "" : query,
                            outcome,
                            matchCount,
                            topScore,
                            threshold,
                            algorithmVersion,
                            datasetVersion(dataset),
                            durationMs,
                            objectMapper.writeValueAsString(request),
                            objectMapper.writeValueAsString(result),
                            dataset);
            return trail.append(List.of(entry)).stream().map(r -> r.entry().id()).findFirst();
        } catch (RuntimeException | JsonProcessingException e) {
            log.error("Screening audit write failed [kind={}]", kind, e);
            return Optional.empty();
        }
    }

    private String datasetVersion(String dataset) {
        return Optional.ofNullable(datasetVersions)
                .flatMap(DatasetVersions::current)
                .map(DatasetVersion::label)
                .orElseGet(() -> AuditRecord.sha256(dataset).substring(0, 16));
    }

    private String datasetJson() throws JsonProcessingException {
        IndexStats stats = index.stats();
        Map<String, Integer> bySource = new TreeMap<>();
        stats.countBySource().forEach((source, count) -> bySource.put(source.name(), count));
        Map<String, Object> dataset = new LinkedHashMap<>();
        dataset.put(
                "lastUpdated", stats.lastUpdated() == null ? null : stats.lastUpdated().toString());
        dataset.put("entities", stats.totalEntities());
        dataset.put("lists", bySource);
        if (datasetVersions != null) {
            datasetVersions
                    .current()
                    .ifPresent(
                            v -> {
                                dataset.put("version", v.number());
                                dataset.put("contentDigest", v.contentDigest());
                            });
        }
        return objectMapper.writeValueAsString(dataset);
    }

    static List<Map<String, Object>> hits(List<MatchResult> results) {
        List<Map<String, Object>> hits = new ArrayList<>(results.size());
        for (MatchResult r : results) {
            Map<String, Object> hit = new LinkedHashMap<>();
            hit.put("entityId", r.entity().id());
            hit.put("name", r.entity().primaryName().fullName());
            hit.put("list", r.entity().listSource().name());
            hit.put("score", r.score());
            hit.put("nameScore", r.nameScore());
            hit.put("matchedField", r.matchedField());
            hit.put("algorithm", r.matchAlgorithm());
            if (!r.evidence().isEmpty()) {
                List<Map<String, String>> evidence = new ArrayList<>();
                for (FieldMatch f : r.evidence()) {
                    Map<String, String> m = new LinkedHashMap<>();
                    m.put("field", f.field());
                    m.put("outcome", f.outcome().name());
                    m.put("recordValue", f.recordValue());
                    evidence.add(m);
                }
                hit.put("evidence", evidence);
            }
            hits.add(hit);
        }
        return hits;
    }

    /**
     * Who asked for a screening, from the request headers.
     *
     * @param actor the {@code X-Sieve-Actor} header: user or system that asked
     * @param reference the {@code X-Sieve-Reference} header: the caller's customer or case id
     */
    public record Caller(String actor, String reference) {

        /** Nobody named. */
        public static final Caller ANONYMOUS = new Caller(null, null);

        public Caller {
            actor = clean(actor);
            reference = clean(reference);
        }

        private static String clean(String value) {
            if (value == null || value.isBlank()) {
                return null;
            }
            String v = value.strip();
            return v.length() > MAX_HEADER_LENGTH ? v.substring(0, MAX_HEADER_LENGTH) : v;
        }
    }
}
