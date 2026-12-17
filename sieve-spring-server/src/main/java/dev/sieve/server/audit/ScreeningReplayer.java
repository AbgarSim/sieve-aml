package dev.sieve.server.audit;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.address.AddressMatchService;
import dev.sieve.address.AddressMatchService.AddressMatchResult;
import dev.sieve.core.crypto.WalletLookup;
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
import dev.sieve.match.onboarding.OnboardingHit;
import dev.sieve.match.onboarding.OnboardingResult;
import dev.sieve.match.onboarding.OnboardingScreener;
import dev.sieve.match.onboarding.PartyResult;
import dev.sieve.match.resolution.EntityResolver;
import dev.sieve.server.config.SieveConfiguration;
import dev.sieve.server.config.SieveProperties;
import dev.sieve.server.controller.OnboardingController;
import dev.sieve.server.dto.AddressScreeningRequestDto;
import dev.sieve.server.dto.IdentifierScreeningRequestDto;
import dev.sieve.server.dto.OnboardingRequestDto;
import dev.sieve.server.dto.ScreeningRequestDto;
import dev.sieve.server.dto.WalletScreeningRequestDto;
import dev.sieve.server.mapper.ScreeningMapper;
import dev.sieve.server.persistence.EntityRevisionStore;
import dev.sieve.store.audit.AuditEntry;
import dev.sieve.store.audit.AuditRecord;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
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
    private final AddressMatchService addresses;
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
     * @param addresses re-runs address screenings
     */
    public ScreeningReplayer(
            EntityRevisionStore revisions,
            ScreeningMapper mapper,
            SieveProperties properties,
            ScreeningAuditRecorder recorder,
            ObjectMapper objectMapper,
            AddressMatchService addresses) {
        this.revisions = Objects.requireNonNull(revisions, "revisions must not be null");
        this.mapper = Objects.requireNonNull(mapper, "mapper must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.recorder = Objects.requireNonNull(recorder, "recorder must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        this.addresses = Objects.requireNonNull(addresses, "addresses must not be null");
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
        if (!Set.of(
                        "NAME",
                        "BATCH_NAME",
                        "IDENTIFIER",
                        "ADDRESS",
                        "WALLET",
                        "ONBOARDING",
                        "MONITORING")
                .contains(e.kind())) {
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
            Compared c = compare(e, snapshot);
            List<Map<String, Object>> then = c.then();
            List<Map<String, Object>> now = c.now();
            List<Map<String, Object>> differences = new ArrayList<>(c.differences());
            differences.addAll(differences(then, now));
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

    /** Stored and re-run results as comparable hits, plus differences beyond the hits. */
    private record Compared(
            List<Map<String, Object>> then,
            List<Map<String, Object>> now,
            List<Map<String, Object>> differences) {}

    private Compared compare(AuditEntry e, Snapshot snapshot) throws IOException {
        int max = properties.screening().maxResults();
        switch (e.kind()) {
            case "ADDRESS" -> {
                AddressScreeningRequestDto dto =
                        objectMapper.readValue(e.request(), AddressScreeningRequestDto.class);
                List<Map<String, Object>> now = new ArrayList<>();
                for (AddressMatchResult r :
                        addresses.screen(dto.address(), snapshot.index(), e.threshold(), max)) {
                    now.add(hit(r.entity(), r.score()));
                }
                return new Compared(objectMapper.readValue(e.result(), HITS), now, List.of());
            }
            case "WALLET" -> {
                WalletScreeningRequestDto dto =
                        objectMapper.readValue(e.request(), WalletScreeningRequestDto.class);
                WalletLookup.Result r =
                        WalletLookup.screen(
                                dto.address(),
                                snapshot.index().all(),
                                sources(dto.sources()),
                                snapshot.index()::findById);
                Map<String, Object> stored =
                        objectMapper.readValue(e.result(), new TypeReference<>() {});
                List<Map<String, Object>> then = new ArrayList<>();
                for (Object key : (List<?>) stored.getOrDefault("matches", List.of())) {
                    then.add(hit(String.valueOf(key), 1.0));
                }
                List<Map<String, Object>> now = new ArrayList<>();
                for (SanctionedEntity m : r.matches()) {
                    now.add(hit(m, 1.0));
                }
                List<Map<String, Object>> extra = new ArrayList<>();
                List<String> linkedThen =
                        ((List<?>) stored.getOrDefault("linkedTo", List.of()))
                                .stream().map(String::valueOf).toList();
                List<String> linkedNow =
                        r.holders().stream()
                                .map(h -> h.listSource().name() + "/" + h.id())
                                .toList();
                if (!linkedThen.equals(linkedNow)) {
                    extra.add(field("linkedTo", linkedThen, linkedNow));
                }
                return new Compared(then, now, extra);
            }
            case "ONBOARDING" -> {
                OnboardingRequestDto dto =
                        objectMapper.readValue(e.request(), OnboardingRequestDto.class);
                int maxHits =
                        properties.onboarding() == null ? 10 : properties.onboarding().maxHits();
                OnboardingResult r =
                        new OnboardingScreener(snapshot.engine(e))
                                .screen(
                                        OnboardingController.profile(dto),
                                        snapshot.index(),
                                        e.threshold(),
                                        maxHits);
                Map<String, Object> stored =
                        objectMapper.readValue(e.result(), new TypeReference<>() {});
                List<Map<String, Object>> then = new ArrayList<>();
                for (Object party : (List<?>) stored.getOrDefault("parties", List.of())) {
                    for (Object h :
                            ((Map<?, ?>) party).get("hits") instanceof List<?> l ? l : List.of()) {
                        Map<?, ?> hit = (Map<?, ?>) h;
                        Object score = hit.get("score");
                        then.add(
                                hit(
                                        String.valueOf(hit.get("key")),
                                        score instanceof Number n ? n.doubleValue() : null));
                    }
                }
                List<Map<String, Object>> now = new ArrayList<>();
                for (PartyResult p : r.parties()) {
                    for (OnboardingHit h : p.hits()) {
                        now.add(hit(h.entity(), Math.round(h.score() * 100) / 100.0));
                    }
                }
                String verdictThen = String.valueOf(stored.get("verdict"));
                String verdictNow = r.verdict().name().toLowerCase(Locale.ROOT);
                return new Compared(
                        then,
                        now,
                        verdictThen.equals(verdictNow)
                                ? List.of()
                                : List.of(field("verdict", verdictThen, verdictNow)));
            }
            default -> {
                return new Compared(
                        objectMapper.readValue(e.result(), HITS),
                        ScreeningAuditRecorder.hits(run(e, snapshot)),
                        List.of());
            }
        }
    }

    private static Optional<Set<ListSource>> sources(Set<String> names) {
        return names == null || names.isEmpty()
                ? Optional.empty()
                : Optional.of(
                        names.stream().map(ListSource::fromString).collect(Collectors.toSet()));
    }

    private static Map<String, Object> hit(SanctionedEntity entity, Double score) {
        return hit(entity.listSource().name() + "/" + entity.id(), score);
    }

    private static Map<String, Object> hit(String key, Double score) {
        int slash = key.indexOf('/');
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("entityId", slash < 0 ? key : key.substring(slash + 1));
        m.put("list", slash < 0 ? null : key.substring(0, slash));
        m.put("score", score);
        return m;
    }

    private static Map<String, Object> field(String name, Object then, Object now) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("field", name);
        m.put("then", then);
        m.put("now", now);
        return m;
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
