package dev.sieve.server.audit;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.dedup.DeduplicationIndex;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.index.InMemoryEntityIndex;
import dev.sieve.core.match.DeduplicatingMatchEngine;
import dev.sieve.core.match.MatchEngine;
import dev.sieve.core.match.MatchResult;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.resolution.FileResolutionDecisionStore;
import dev.sieve.ingest.dataset.DatasetVersions;
import dev.sieve.match.IdentifierLookup;
import dev.sieve.match.dedup.SimilarityDeduplicator;
import dev.sieve.match.resolution.EntityResolver;
import dev.sieve.server.config.SieveConfiguration;
import dev.sieve.server.config.SieveProperties;
import dev.sieve.server.dto.IdentifierScreeningRequestDto;
import dev.sieve.server.dto.ScreeningRequestDto;
import dev.sieve.server.mapper.ScreeningMapper;
import dev.sieve.server.persistence.EntityRevisionStore;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Re-runs a stored screening against the records of the dataset version it used (roadmap 4.2),
 * rebuilt from the record revisions, and compares the results with the ones stored.
 *
 * <p>The rebuilt data is checked against the version's content digest, so a re-run says whether it
 * ran on exactly the data of the original screening. The match code is today's: when the stored
 * algorithm version differs, a difference in results may come from the code rather than the data.
 */
@Component
public class ScreeningReplayer {

    private static final Logger log = LoggerFactory.getLogger(ScreeningReplayer.class);
    private static final Pattern VERSION = Pattern.compile("v(\\d+):([0-9a-f]{16})");
    private static final double SCORE_TOLERANCE = 1e-9;
    private static final TypeReference<List<Map<String, Object>>> HITS = new TypeReference<>() {};

    private final EntityRevisionStore revisions;
    private final ScreeningMapper mapper;
    private final SieveProperties properties;
    private final ScreeningAuditRecorder recorder;
    private final ObjectMapper objectMapper;
    private final IdentifierLookup identifiers = new IdentifierLookup();

    private Snapshot cached;

    /**
     * Creates the replayer.
     *
     * @param revisions where past records are kept
     * @param mapper turns stored requests into screening requests
     * @param properties current screening settings
     * @param recorder knows the algorithm version this server records
     * @param objectMapper reads the stored request and results
     */
    public ScreeningReplayer(
            EntityRevisionStore revisions,
            ScreeningMapper mapper,
            SieveProperties properties,
            ScreeningAuditRecorder recorder,
            ObjectMapper objectMapper) {
        this.revisions = Objects.requireNonNull(revisions, "revisions must not be null");
        this.mapper = Objects.requireNonNull(mapper, "mapper must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.recorder = Objects.requireNonNull(recorder, "recorder must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    /**
     * The outcome of a re-run.
     *
     * @param auditId the stored screening
     * @param kind what was screened
     * @param query the screened value
     * @param datasetVersion the version the screening used
     * @param replayed whether the screening could be re-run
     * @param reason why it could not, or {@code null}
     * @param datasetReproduced whether the rebuilt data matches the version's content digest
     * @param records number of records in the rebuilt data
     * @param algorithmThen the algorithm version stored with the screening
     * @param algorithmNow the algorithm version that ran the re-run
     * @param sameResults whether the re-run returned the same records with the same scores, in the
     *     same order
     * @param differences records found only once, or scored differently, each with {@code
     *     entityId}, {@code list}, {@code scoreThen} and {@code scoreNow} (absent when not found)
     * @param results the re-run's results, in the stored format
     */
    public record Replay(
            String auditId,
            String kind,
            String query,
            String datasetVersion,
            boolean replayed,
            String reason,
            Boolean datasetReproduced,
            Integer records,
            String algorithmThen,
            String algorithmNow,
            Boolean sameResults,
            List<Map<String, Object>> differences,
            List<Map<String, Object>> results) {

        static Replay refused(AuditRecord r, String reason) {
            AuditEntry e = r.entry();
            return new Replay(
                    e.id().toString(),
                    e.kind(),
                    e.query(),
                    e.datasetVersion(),
                    false,
                    reason,
                    null,
                    null,
                    e.algorithmVersion(),
                    null,
                    null,
                    List.of(),
                    List.of());
        }
    }

    /**
     * Re-runs a stored screening.
     *
     * @param rec the stored screening
     * @return what the re-run found
     */
    public Replay replay(AuditRecord rec) {
        AuditEntry e = rec.entry();
        if (!Set.of("NAME", "BATCH_NAME", "IDENTIFIER").contains(e.kind())) {
            return Replay.refused(
                    rec, "Re-running " + e.kind() + " screenings is not supported yet");
        }
        Matcher m = VERSION.matcher(e.datasetVersion());
        if (!m.matches()) {
            return Replay.refused(rec, "The screening ran before any dataset version was recorded");
        }
        long version = Long.parseLong(m.group(1));
        Optional<Long> earliest = revisions.earliestVersion();
        if (earliest.isEmpty() || version < earliest.get()) {
            return Replay.refused(
                    rec,
                    "The records of v"
                            + version
                            + " are not kept"
                            + earliest.map(v -> " (kept from v" + v + ")").orElse(""));
        }
        Snapshot snapshot = snapshot(version);
        boolean reproduced = snapshot.digest().equals(m.group(2));
        try {
            List<MatchResult> found = run(e, snapshot);
            List<Map<String, Object>> now = ScreeningAuditRecorder.hits(found);
            List<Map<String, Object>> then = objectMapper.readValue(e.result(), HITS);
            List<Map<String, Object>> differences = differences(then, now);
            return new Replay(
                    e.id().toString(),
                    e.kind(),
                    e.query(),
                    e.datasetVersion(),
                    true,
                    null,
                    reproduced,
                    snapshot.index().size(),
                    e.algorithmVersion(),
                    recorder.algorithmVersion(),
                    differences.isEmpty() && order(then).equals(order(now)),
                    differences,
                    now);
        } catch (IOException | RuntimeException ex) {
            log.warn("Screening re-run failed [auditId={}]", e.id(), ex);
            return Replay.refused(
                    rec, "The stored request could not be re-run: " + ex.getMessage());
        }
    }

    private List<MatchResult> run(AuditEntry e, Snapshot snapshot) throws IOException {
        int max = properties.screening().maxResults();
        List<MatchResult> results;
        if (e.kind().equals("IDENTIFIER")) {
            IdentifierScreeningRequestDto dto =
                    objectMapper.readValue(e.request(), IdentifierScreeningRequestDto.class);
            Optional<IdentifierType> type =
                    dto.type() == null || dto.type().isBlank()
                            ? Optional.empty()
                            : Optional.of(IdentifierType.fromString(dto.type()));
            Optional<Set<ListSource>> sources =
                    dto.sources() == null || dto.sources().isEmpty()
                            ? Optional.empty()
                            : Optional.of(
                                    dto.sources().stream()
                                            .map(ListSource::fromString)
                                            .collect(Collectors.toSet()));
            results =
                    identifiers.find(
                            dto.identifiers(),
                            type,
                            sources,
                            ScreeningMapper.topics(dto.topics()),
                            e.threshold(),
                            snapshot.index());
        } else {
            ScreeningRequestDto dto =
                    objectMapper.readValue(e.request(), ScreeningRequestDto.class);
            results =
                    snapshot.engine(e)
                            .screen(mapper.toDomain(dto, e.threshold()), snapshot.index());
        }
        return results.size() > max ? results.subList(0, max) : results;
    }

    private synchronized Snapshot snapshot(long version) {
        if (cached != null && cached.version() == version) {
            return cached;
        }
        long started = System.nanoTime();
        InMemoryEntityIndex index = new InMemoryEntityIndex();
        List<SanctionedEntity> entities = new ArrayList<>();
        revisions.forEachAt(version, entities::add);
        index.addAll(entities);
        Snapshot s =
                new Snapshot(
                        version,
                        index,
                        DatasetVersions.contentDigestOf(entities),
                        SieveConfiguration.compositeEngine(
                                properties.screening().evidenceWeights()));
        log.info(
                "Dataset version rebuilt for a re-run [version={}, records={}, ms={}]",
                version,
                entities.size(),
                (System.nanoTime() - started) / 1_000_000);
        cached = s;
        return s;
    }

    private final class Snapshot {
        private final long version;
        private final InMemoryEntityIndex index;
        private final String digest;
        private final MatchEngine engine;
        private MatchEngine resolving;

        Snapshot(long version, InMemoryEntityIndex index, String digest, MatchEngine engine) {
            this.version = version;
            this.index = index;
            this.digest = digest;
            this.engine = engine;
        }

        long version() {
            return version;
        }

        EntityIndex index() {
            return index;
        }

        String digest() {
            return digest;
        }

        /** The engine the stored screening used: with entity resolution if it had it. */
        synchronized MatchEngine engine(AuditEntry e) {
            if (!e.algorithmVersion().contains("+resolution")) {
                return engine;
            }
            if (resolving == null) {
                DeduplicationIndex resolution = new DeduplicationIndex();
                String file = properties.resolution().decisionsFile();
                var decisions =
                        new FileResolutionDecisionStore(
                                file == null || file.isBlank() ? null : Path.of(file));
                resolution.apply(
                        new EntityResolver(new SimilarityDeduplicator())
                                .resolve(index.all(), decisions.all()));
                resolving = new DeduplicatingMatchEngine(engine, resolution);
            }
            return resolving;
        }
    }

    private static List<String> order(List<Map<String, Object>> hits) {
        return hits.stream().map(ScreeningReplayer::key).toList();
    }

    private static String key(Map<String, Object> hit) {
        return hit.get("list") + "/" + hit.get("entityId");
    }

    private static List<Map<String, Object>> differences(
            List<Map<String, Object>> then, List<Map<String, Object>> now) {
        Map<String, Double> before = scores(then);
        Map<String, Double> after = scores(now);
        List<Map<String, Object>> out = new ArrayList<>();
        Set<String> keys = new java.util.LinkedHashSet<>(before.keySet());
        keys.addAll(after.keySet());
        for (String k : keys) {
            Double a = before.get(k);
            Double b = after.get(k);
            if (a != null && b != null && Math.abs(a - b) <= SCORE_TOLERANCE) {
                continue;
            }
            Map<String, Object> d = new LinkedHashMap<>();
            int slash = k.indexOf('/');
            d.put("list", k.substring(0, slash));
            d.put("entityId", k.substring(slash + 1));
            d.put("scoreThen", a);
            d.put("scoreNow", b);
            out.add(d);
        }
        return out;
    }

    private static Map<String, Double> scores(List<Map<String, Object>> hits) {
        Map<String, Double> m = new LinkedHashMap<>();
        for (Map<String, Object> h : hits) {
            Object s = h.get("score");
            m.put(key(h), s instanceof Number n ? n.doubleValue() : null);
        }
        return m;
    }
}
