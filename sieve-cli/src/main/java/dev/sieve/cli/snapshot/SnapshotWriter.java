package dev.sieve.cli.snapshot;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import dev.sieve.core.dedup.CanonicalEntity;
import dev.sieve.core.dedup.DeduplicationResult;
import dev.sieve.core.dedup.EntityDeduplicator;
import dev.sieve.core.geo.CountryNormalizer;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.Relation;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.core.stats.CountryStats;
import dev.sieve.core.stats.DatasetStats;
import dev.sieve.core.stats.SourceStats;
import dev.sieve.core.stats.StatsAggregator;
import dev.sieve.ingest.ListMetadata;
import dev.sieve.ingest.SourceCatalog;
import dev.sieve.ingest.SourceInfo;
import dev.sieve.match.EvidenceScorer;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Writes a dashboard snapshot: aggregate JSON files, entity shards and a search index.
 *
 * <p>Layout of the output directory:
 *
 * <pre>
 *   overview.json             headline numbers, type mix, scripts, identifiers, top programs
 *   sources.json              one row per list: catalog facts, fetch outcome, aggregates
 *   countries.json            per-country counts for the map, plus unresolved country values
 *   search-index.json         names, aliases, type, source, countries and shard of every entity,
 *                             and the facts search weighs beyond the name (birth dates, places
 *                             of birth, identifiers, gender, addresses)
 *   entities/SOURCE/N.json    full entity records, sorted by id, {@code shardSize} per file
 *   history.json              one row per day with totals per list; rows are kept across runs
 *   relations.json            links between published records, and the country each is placed at
 *   seen.json                 when each record was first seen and last changed; kept across runs
 *   changes.json              per night, the records that appeared, left or changed; last 30 nights
 *   downloads/                bulk CSV and JSON Lines files of the lists whose terms allow
 *                             republishing, tonight's changes, and their index; see {@link Downloads}
 * </pre>
 *
 * <p>An entity's key is {@code SOURCE/id}, because raw ids repeat across lists.
 *
 * <p>One person or company is often listed by several authorities. The published records are
 * matched across lists by name, identifiers and date of birth (see {@link EntityDeduplicator}), and
 * every index entry of an entity found on more than one list carries the group's id in {@code g}:
 * the key of the group's first record in list order. {@code overview.json} counts the distinct
 * entities in {@code dedup}, and each list's row in {@code sources.json} says in {@code
 * onOtherLists} how many of its records another list also carries.
 *
 * <p>Politically exposed persons and their relatives or close associates are never written as
 * records or index entries: the public dashboard shows how many there are, not who they are. They
 * are counted in their list's row of {@code sources.json} (whose {@code published} field says how
 * many of a list's records were written), in the history and in the overview's {@code byTopic}, but
 * stay out of the headline totals, the country map and the top programs, which describe the
 * sanctions-style lists.
 *
 * <p>Each record in the entity shards carries, besides the entity's own fields, the dates of its
 * history in {@code firstSeen}, {@code lastSeen} and {@code lastChange}, read from and kept in
 * {@code seen.json} (records whose list did not load keep their row, and every row also keeps the
 * record's name and type, so that a record that leaves a list can still be named). The records that
 * appeared, left or changed go to {@code changes.json}; see {@link ChangeLog}. A relation whose
 * target is a published record carries that record's key in {@code targetKey}, looked up on the
 * holder's own list first and then by id across lists, and the target lists the relation in {@code
 * linkedFrom}. Index entries carry the record's risk topics in {@code o}, left out for a record
 * that is only sanctioned, the topic of nearly every record.
 *
 * <p>{@code relations.json} holds the links the lists state between records (ownership,
 * directorship, family, associate and plain links), for the association graph; see {@link
 * RelationGraph}.
 */
public final class SnapshotWriter {

    /** Addresses per record in the search index; a few records list dozens of branch offices. */
    private static final int MAX_INDEX_ADDRESSES = 5;

    /** Format version of the files, bumped on incompatible changes. */
    public static final int FORMAT_VERSION = 1;

    /**
     * Version of the record digest kept in {@code seen.json}, carried as a prefix of each digest: 2
     * leaves {@code lastUpdated} out, which several lists fill with the fetch time. A row whose
     * digest has an older version says nothing about whether the record changed, so the night that
     * reads it is a baseline: no record is marked changed and its last change date is kept.
     */
    static final int DIGEST_VERSION = 2;

    private static final Logger log = LoggerFactory.getLogger(SnapshotWriter.class);

    private final ObjectMapper mapper;
    private final StatsAggregator aggregator;
    private final CountryNormalizer countries;
    private final EntityDeduplicator deduplicator;
    private final int shardSize;
    private final Clock clock;

    /**
     * Creates a writer.
     *
     * @param countries resolves free-text country values to ISO codes
     * @param deduplicator finds the records that are one entity on several lists
     * @param shardSize entity records per shard file
     * @param clock source of the snapshot time
     */
    public SnapshotWriter(
            CountryNormalizer countries,
            EntityDeduplicator deduplicator,
            int shardSize,
            Clock clock) {
        if (shardSize < 1) {
            throw new IllegalArgumentException("shardSize must be positive");
        }
        this.countries = Objects.requireNonNull(countries, "countries must not be null");
        this.deduplicator = Objects.requireNonNull(deduplicator, "deduplicator must not be null");
        this.aggregator = new StatsAggregator(countries);
        this.shardSize = shardSize;
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.mapper =
                new ObjectMapper()
                        .registerModule(new JavaTimeModule())
                        .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                        .setSerializationInclusion(JsonInclude.Include.NON_EMPTY);
    }

    /**
     * Writes a snapshot of the fetched lists.
     *
     * @param fetched one outcome per list
     * @param outDir directory to write into; created if missing
     * @param commit the source commit the snapshot was built from, if known
     * @return the aggregates written to {@code overview.json}
     * @throws IOException when a file cannot be written
     */
    public DatasetStats write(List<FetchedSource> fetched, Path outDir, Optional<String> commit)
            throws IOException {
        Objects.requireNonNull(fetched, "fetched must not be null");
        Objects.requireNonNull(outDir, "outDir must not be null");
        Files.createDirectories(outDir);
        Instant now = clock.instant();

        List<SanctionedEntity> all = fetched.stream().flatMap(f -> f.entities().stream()).toList();
        List<SanctionedEntity> published = all.stream().filter(SnapshotWriter::isPublic).toList();
        DatasetStats everything = aggregator.aggregate(all);
        DatasetStats stats = aggregator.aggregate(published);
        Overlap overlap = Overlap.of(deduplicator.deduplicate(published));

        writeJson(
                outDir.resolve("overview.json"),
                overview(stats, byTopic(all), overlap, fetched, now, commit));
        writeJson(outDir.resolve("sources.json"), sources(everything, overlap, fetched, now));
        writeJson(outDir.resolve("countries.json"), countries(stats, now));
        Links links = Links.of(published);
        Path seenFile = outDir.resolve("seen.json");
        Seen seen = Seen.read(mapper, seenFile, fetched, LocalDate.ofInstant(now, ZoneOffset.UTC));
        try (Downloads downloads = Downloads.open(mapper, outDir, now)) {
            writeJson(
                    outDir.resolve("search-index.json"),
                    writeEntities(fetched, overlap, links, seen, downloads, outDir, now));
            downloads.writeChanges(seen.today(), seen.added(), seen.removed(), seen.changed());
            downloads.finish(
                    fetched.stream()
                            .filter(f -> f.status() == FetchedSource.Status.LOADED)
                            .map(FetchedSource::source)
                            .toList());
        }
        List<ChangeLog.Entry> removed = seen.removed();
        Map<String, Object> seenJson = header(now);
        seenJson.put("records", seen.rows());
        writeJson(seenFile, seenJson);
        ChangeLog.write(
                mapper,
                outDir.resolve("changes.json"),
                now,
                seen.added(),
                removed,
                seen.changed(),
                new ChangeLog.Notes(seen.firstLoads(), seen.restored(), seen.suspect()));
        writeHistory(outDir.resolve("history.json"), stats, everything, overlap, now);
        RelationGraph graph = RelationGraph.of(all, published, countries);
        Map<String, Object> relations = header(now);
        relations.putAll(graph.toJson());
        writeJson(outDir.resolve("relations.json"), relations);

        log.info(
                "Snapshot written [dir={}, entities={}, distinct={}, links={}, countries={},"
                        + " relations={}, linkedRecords={}, newRecords={}, removedRecords={},"
                        + " changedRecords={}]",
                outDir,
                stats.totalEntities(),
                overlap.distinctEntities(),
                graph.edges().size(),
                stats.linkedCountries(),
                published.stream().mapToInt(e -> e.relations().size()).sum(),
                links.linkedFrom().size(),
                seen.added().size(),
                removed.size(),
                seen.changed().size());
        return stats;
    }

    private Map<String, Object> overview(
            DatasetStats stats,
            Map<String, Integer> byTopic,
            Overlap overlap,
            List<FetchedSource> fetched,
            Instant now,
            Optional<String> commit) {
        long loaded =
                fetched.stream().filter(f -> f.status() == FetchedSource.Status.LOADED).count();
        long sumMs = fetched.stream().mapToLong(f -> f.duration().toMillis()).sum();
        long wallMs = fetched.stream().mapToLong(f -> f.duration().toMillis()).max().orElse(0);

        Map<String, Object> map = header(now);
        commit.ifPresent(c -> map.put("commit", c));
        map.put("totalEntities", stats.totalEntities());
        map.put("totalNames", stats.totalNames());
        map.put("sourcesTotal", ListSource.values().length);
        map.put("sourcesLoaded", loaded);
        map.put("countries", stats.linkedCountries());
        map.put("distinctPrograms", stats.distinctPrograms());
        map.put("byType", stats.byType());
        map.put("byTopic", byTopic);
        map.put("namesByScript", stats.namesByScript());
        map.put("identifiersByType", stats.identifiersByType());
        map.put("topPrograms", stats.topPrograms());
        map.put("ingest", Map.of("sumMs", sumMs, "longestMs", wallMs));
        Map<String, Object> dedup = new LinkedHashMap<>();
        dedup.put("distinctEntities", overlap.distinctEntities());
        dedup.put("onSeveralLists", overlap.groups());
        dedup.put("ms", overlap.result().duration().toMillis());
        map.put("dedup", dedup);
        return map;
    }

    private Map<String, Object> sources(
            DatasetStats stats, Overlap overlap, List<FetchedSource> fetched, Instant now) {
        Map<ListSource, FetchedSource> bySource = new EnumMap<>(ListSource.class);
        fetched.forEach(f -> bySource.put(f.source(), f));

        List<Map<String, Object>> rows = new ArrayList<>();
        for (SourceInfo info : SourceCatalog.all()) {
            ListSource source = info.source();
            Optional<FetchedSource> outcome = Optional.ofNullable(bySource.get(source));
            Optional<ListMetadata> metadata = outcome.flatMap(FetchedSource::metadata);
            SourceStats sourceStats = stats.bySource().get(source);

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("source", source.name());
            row.put("displayName", source.displayName());
            row.put("authority", info.authority());
            row.put("jurisdiction", info.jurisdiction());
            row.put("format", info.format());
            row.put("homepage", info.homepage());
            row.put("description", info.description());
            Map<String, Object> reuse = new LinkedHashMap<>();
            reuse.put("status", info.reuse().status());
            reuse.put("licence", info.reuse().licence());
            if (info.reuse().terms() != null) {
                reuse.put("terms", info.reuse().terms());
            }
            reuse.put("attribution", info.reuse().attribution());
            row.put("reuse", reuse);
            row.put(
                    "status",
                    outcome.map(FetchedSource::status).orElse(FetchedSource.Status.SKIPPED));
            outcome.flatMap(FetchedSource::error).ifPresent(e -> row.put("error", e));
            outcome.flatMap(FetchedSource::staleSince).ifPresent(t -> row.put("staleSince", t));
            outcome.ifPresent(o -> row.put("fetchMs", o.duration().toMillis()));
            metadata.ifPresent(
                    m -> {
                        row.put("listUri", m.sourceUri());
                        row.put("lastFetched", m.lastFetched());
                        row.put("contentHash", m.contentHash());
                        row.put("etag", m.etag());
                    });
            if (sourceStats != null) {
                List<SanctionedEntity> entities =
                        outcome.map(FetchedSource::entities).orElse(List.of());
                row.put("entities", sourceStats.entities());
                row.put("published", entities.stream().filter(SnapshotWriter::isPublic).count());
                row.put("onOtherLists", overlap.onOtherLists().getOrDefault(source, 0));
                row.put("names", sourceStats.names());
                row.put("byType", sourceStats.byType());
                row.put("byTopic", byTopic(entities));
                row.put("countries", sourceStats.countries());
                row.put("completeness", sourceStats.completeness());
                row.put("topPrograms", sourceStats.topPrograms());
            } else {
                row.put("entities", 0);
            }
            rows.add(row);
        }

        Map<String, Object> map = header(now);
        map.put("sources", rows);
        return map;
    }

    private Map<String, Object> countries(DatasetStats stats, Instant now) {
        Map<String, Object> byCountry = new TreeMap<>();
        stats.byCountry()
                .forEach((code, country) -> byCountry.put(code, countryRow(code, country)));

        Map<String, Object> map = header(now);
        map.put("countries", byCountry);
        map.put("unresolved", stats.unresolvedCountries());
        return map;
    }

    private Map<String, Object> countryRow(String code, CountryStats country) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("name", countries.displayName(code));
        row.put("entities", country.entities());
        row.put("byNationality", country.byNationality());
        row.put("byAddress", country.byAddress());
        row.put("bySource", country.bySource());
        row.put("byType", country.byType());
        if (!country.byListedYear().isEmpty()) {
            row.put("byListedYear", new TreeMap<>(country.byListedYear()));
        }
        if (!country.byTopic().isEmpty()) {
            Map<String, Integer> topics = new LinkedHashMap<>();
            new EnumMap<>(country.byTopic()).forEach((t, n) -> topics.put(t.name(), n));
            row.put("byTopic", topics);
        }
        if (country.vesselsFlagged() > 0) {
            row.put("vesselsFlagged", country.vesselsFlagged());
        }
        return row;
    }

    private Map<String, Object> writeEntities(
            List<FetchedSource> fetched,
            Overlap overlap,
            Links links,
            Seen seen,
            Downloads downloads,
            Path outDir,
            Instant now)
            throws IOException {
        Path entitiesDir = outDir.resolve("entities");
        List<Map<String, Object>> index = new ArrayList<>();

        for (FetchedSource source : fetched) {
            List<SanctionedEntity> sorted =
                    source.entities().stream()
                            .filter(SnapshotWriter::isPublic)
                            .sorted(Comparator.comparing(SanctionedEntity::id))
                            .toList();
            if (sorted.isEmpty()) {
                continue;
            }
            Path sourceDir = entitiesDir.resolve(source.source().name());
            Files.createDirectories(sourceDir);
            for (int shard = 0; shard * shardSize < sorted.size(); shard++) {
                List<SanctionedEntity> page =
                        sorted.subList(
                                shard * shardSize,
                                Math.min((shard + 1) * shardSize, sorted.size()));
                List<ObjectNode> records = new ArrayList<>(page.size());
                for (SanctionedEntity entity : page) {
                    ObjectNode record = record(entity, links, seen);
                    records.add(record);
                    downloads.add(entity, record, aggregator.countryCodes(entity));
                    index.add(indexEntry(entity, overlap, shard));
                }
                writeJson(sourceDir.resolve(shard + ".json"), records);
            }
        }

        Map<String, Object> map = header(now);
        map.put("shardSize", shardSize);
        map.put("entries", index);
        return map;
    }

    /** An entity's record as published: its fields, its history and its resolved relations. */
    private ObjectNode record(SanctionedEntity entity, Links links, Seen seen) throws IOException {
        // Through bytes rather than valueToTree, which needs a newer jackson-core than the
        // classpath has
        byte[] json = mapper.writeValueAsBytes(entity);
        ObjectNode node = (ObjectNode) mapper.readTree(json);
        String key = key(entity);
        String[] dates =
                seen.stamp(
                        key,
                        digest(contentOf(json, node)),
                        new ChangeLog.Entry(
                                key,
                                entity.primaryName().fullName(),
                                typeCode(entity.entityType()),
                                List.copyOf(aggregator.countryCodes(entity)),
                                entity.programs().stream()
                                        .map(SanctionsProgram::code)
                                        .distinct()
                                        .toList()));
        node.put("firstSeen", dates[0]);
        node.put("lastSeen", seen.today().toString());
        node.put("lastChange", dates[1]);
        if (node.get("relations") instanceof ArrayNode relations) {
            for (int i = 0; i < entity.relations().size(); i++) {
                int at = i;
                links.target(entity, entity.relations().get(i))
                        .ifPresent(t -> ((ObjectNode) relations.get(at)).put("targetKey", t));
            }
        }
        List<Map<String, Object>> incoming = links.linkedFrom().get(key);
        if (incoming != null) {
            node.set("linkedFrom", mapper.readTree(mapper.writeValueAsBytes(incoming)));
        }
        return node;
    }

    /**
     * The bytes a record's change date is computed from: its fields without the pictures and links,
     * which say where the entity is shown or written about rather than what the list states, and
     * without {@code lastUpdated}, which several lists fill with the fetch time, so that neither
     * marks a record as changed; a real update changes the fields the list states.
     */
    private byte[] contentOf(byte[] json, ObjectNode record) throws IOException {
        if (!record.has("images") && !record.has("links") && !record.has("lastUpdated")) {
            return json;
        }
        ObjectNode content = record.deepCopy();
        content.remove("images");
        content.remove("links");
        content.remove("lastUpdated");
        return mapper.writeValueAsBytes(content);
    }

    /** The content digest with its {@link #DIGEST_VERSION version} as a prefix. */
    private static String digest(byte[] bytes) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(bytes);
            return DIGEST_VERSION + ":" + HexFormat.of().formatHex(hash, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    /** Whether an entity's record may be published; PEP and RCA records are counted only. */
    static boolean isPublic(SanctionedEntity entity) {
        return !entity.topics().contains(RiskTopic.PEP) && !entity.topics().contains(RiskTopic.RCA);
    }

    /** Entities per risk topic, in topic order; an entity with several topics counts for each. */
    static Map<String, Integer> byTopic(Collection<SanctionedEntity> entities) {
        Map<RiskTopic, Integer> counts = new EnumMap<>(RiskTopic.class);
        for (SanctionedEntity entity : entities) {
            for (RiskTopic topic : entity.topics()) {
                counts.merge(topic, 1, Integer::sum);
            }
        }
        Map<String, Integer> byTopic = new LinkedHashMap<>();
        counts.forEach((topic, n) -> byTopic.put(topic.name(), n));
        return byTopic;
    }

    private static void putIfAny(Map<String, Object> entry, String key, List<String> values) {
        if (!values.isEmpty()) {
            entry.put(key, values);
        }
    }

    private Map<String, Object> indexEntry(SanctionedEntity entity, Overlap overlap, int shard) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("k", key(entity));
        entry.put("g", overlap.groupOf().get(key(entity)));
        entry.put("n", entity.primaryName().fullName());
        entry.put(
                "a",
                entity.aliases().stream()
                        .map(NameInfo::fullName)
                        .filter(name -> !name.equals(entity.primaryName().fullName()))
                        .distinct()
                        .toList());
        entry.put("t", typeCode(entity.entityType()));
        entry.put("s", entity.listSource().name());
        entry.put("c", aggregator.countryCodes(entity));
        entry.put("p", entity.programs().stream().map(SanctionsProgram::code).distinct().toList());
        if (!entity.topics().equals(Set.of(RiskTopic.SANCTION))) {
            entry.put("o", entity.topics().stream().map(RiskTopic::name).toList());
        }
        entry.put("f", shard);
        putIfAny(
                entry,
                "b",
                entity.datesOfBirth().stream().map(LocalDate::toString).distinct().toList());
        putIfAny(
                entry,
                "pb",
                entity.placesOfBirth().stream().filter(p -> !p.isBlank()).distinct().toList());
        putIfAny(
                entry,
                "i",
                entity.identifiers().stream()
                        .map(id -> EvidenceScorer.identifierKey(id.value()))
                        .filter(k -> !k.isEmpty())
                        .distinct()
                        .toList());
        putIfAny(
                entry,
                "ad",
                entity.addresses().stream()
                        .map(EvidenceScorer::addressText)
                        .filter(a -> !a.isBlank())
                        .distinct()
                        .limit(MAX_INDEX_ADDRESSES)
                        .toList());
        if (entity.gender() != null) {
            entry.put("x", entity.gender().name().substring(0, 1));
        }
        return entry;
    }

    private void writeHistory(
            Path file, DatasetStats stats, DatasetStats everything, Overlap overlap, Instant now)
            throws IOException {
        List<Map<String, Object>> rows = new ArrayList<>();
        if (Files.exists(file)) {
            rows.addAll(mapper.readValue(file.toFile(), new TypeReference<>() {}));
        }
        String today = LocalDate.ofInstant(now, ZoneOffset.UTC).toString();
        rows.removeIf(row -> today.equals(row.get("date")));

        Map<String, Integer> bySource = new TreeMap<>();
        everything.bySource().forEach((source, s) -> bySource.put(source.name(), s.entities()));
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("date", today);
        row.put("totalEntities", stats.totalEntities());
        row.put("distinctEntities", overlap.distinctEntities());
        row.put("totalNames", stats.totalNames());
        row.put("countries", stats.linkedCountries());
        row.put("bySource", bySource);
        rows.add(row);
        rows.sort(Comparator.comparing(r -> String.valueOf(r.get("date"))));

        writeJson(file, rows);
    }

    private Map<String, Object> header(Instant now) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("formatVersion", FORMAT_VERSION);
        map.put("generatedAt", now);
        return map;
    }

    private void writeJson(Path file, Object value) throws IOException {
        mapper.writeValue(file.toFile(), value);
    }

    /**
     * Returns the snapshot key of an entity, unique across lists.
     *
     * @param entity the entity
     * @return {@code SOURCE/id}
     */
    public static String key(SanctionedEntity entity) {
        return entity.listSource().name() + "/" + entity.id();
    }

    /**
     * The records that are one entity on several lists, from one deduplication of the published
     * records.
     *
     * @param result the deduplication
     * @param groupOf group id by record key, for the records of groups with more than one member
     * @param onOtherLists per list, how many of its records another list also carries
     */
    private record Overlap(
            DeduplicationResult result,
            Map<String, String> groupOf,
            Map<ListSource, Integer> onOtherLists) {

        /** Lists in {@link ListSource} order, then ids, so a group's id is the same every night. */
        private static final Comparator<SanctionedEntity> LEAD_FIRST =
                Comparator.comparing(SanctionedEntity::listSource)
                        .thenComparing(SanctionedEntity::id);

        static Overlap of(DeduplicationResult result) {
            Map<String, String> groupOf = new HashMap<>();
            Map<ListSource, Integer> onOtherLists = new EnumMap<>(ListSource.class);
            for (CanonicalEntity canonical : result.canonicalEntities().values()) {
                if (canonical.sourceCount() < 2) {
                    continue;
                }
                List<SanctionedEntity> members =
                        canonical.sourceEntities().values().stream()
                                .flatMap(List::stream)
                                .sorted(LEAD_FIRST)
                                .toList();
                String group = key(members.getFirst());
                for (SanctionedEntity member : members) {
                    groupOf.put(key(member), group);
                    onOtherLists.merge(member.listSource(), 1, Integer::sum);
                }
            }
            return new Overlap(result, Map.copyOf(groupOf), Map.copyOf(onOtherLists));
        }

        int distinctEntities() {
            return result.totalCanonicalEntities();
        }

        /** Entities found on more than one list. */
        int groups() {
            return result.mergedGroups();
        }
    }

    /**
     * Resolves relation targets to published records, and collects every record's incoming links.
     *
     * @param byKey published records by key
     * @param keysById keys of the published records with each raw id
     * @param linkedFrom per target key, the links pointing at it: holder key, type, role, share and
     *     dates
     */
    private record Links(
            Set<String> byKey,
            Map<String, List<String>> keysById,
            Map<String, List<Map<String, Object>>> linkedFrom) {

        static Links of(List<SanctionedEntity> published) {
            Set<String> keys = new HashSet<>();
            Map<String, List<String>> keysById = new HashMap<>();
            for (SanctionedEntity entity : published) {
                keys.add(key(entity));
                keysById.computeIfAbsent(entity.id(), id -> new ArrayList<>()).add(key(entity));
            }
            Links links = new Links(keys, keysById, new HashMap<>());
            for (SanctionedEntity holder : published) {
                for (Relation relation : holder.relations()) {
                    links.target(holder, relation)
                            .ifPresent(
                                    target -> {
                                        Map<String, Object> link = new LinkedHashMap<>();
                                        link.put("key", key(holder));
                                        link.put("type", relation.type().name());
                                        link.put("role", relation.role());
                                        link.put("sharePercentage", relation.sharePercentage());
                                        link.put("startDate", relation.startDate());
                                        link.put("endDate", relation.endDate());
                                        links.linkedFrom
                                                .computeIfAbsent(target, t -> new ArrayList<>())
                                                .add(link);
                                    });
                }
            }
            return links;
        }

        /** The key of a relation's target, if it is a published record other than the holder. */
        Optional<String> target(SanctionedEntity holder, Relation relation) {
            String sameList = holder.listSource().name() + "/" + relation.targetId();
            String target = null;
            if (byKey.contains(sameList)) {
                target = sameList;
            } else {
                List<String> candidates = keysById.get(relation.targetId());
                if (candidates != null && candidates.size() == 1) {
                    target = candidates.getFirst();
                }
            }
            return Optional.ofNullable(target).filter(t -> !t.equals(key(holder)));
        }
    }

    /**
     * When each record was first seen and last changed, carried over from the previous snapshot's
     * {@code seen.json}. A row is the first seen date, the last change date, a digest of the
     * record's content prefixed with its {@link #DIGEST_VERSION version} (rows written before the
     * prefix carry a bare digest of an older version), and the record's name and type code (missing
     * in rows written before they were kept).
     */
    private static final class Seen {

        /** Days a delisted record's row is kept, so that a record which comes back is not new. */
        static final int TOMBSTONE_DAYS = 30;

        /**
         * A list that loses more than this share of its records in one night, and at least {@link
         * #SUSPECT_MIN} of them, is marked suspect: more often a partial download than a delisting.
         */
        static final double SUSPECT_SHARE = 0.5;

        static final int SUSPECT_MIN = 100;

        private final Map<String, List<String>> previous;
        private final Map<String, List<String>> gone;
        private final Set<String> knownSources = new HashSet<>();
        private final Map<String, List<String>> rows = new TreeMap<>();
        private final LocalDate today;
        private final List<ChangeLog.Entry> added = new ArrayList<>();
        private final List<ChangeLog.Entry> changed = new ArrayList<>();
        private final Map<String, Integer> firstLoads = new TreeMap<>();
        private final Set<String> suspect = new TreeSet<>();
        private int restored;
        private List<ChangeLog.Entry> removed;

        private Seen(
                Map<String, List<String>> previous,
                Map<String, List<String>> gone,
                LocalDate today) {
            this.previous = previous;
            this.gone = gone;
            this.today = today;
            previous.keySet().forEach(k -> knownSources.add(sourceOf(k)));
            gone.keySet().forEach(k -> knownSources.add(sourceOf(k)));
        }

        private static String sourceOf(String key) {
            return key.substring(0, key.indexOf('/'));
        }

        private static boolean isTombstone(List<String> row) {
            return row.size() > 5 && !row.get(5).isBlank();
        }

        /**
         * Reads the previous rows; rows of lists that did not load tonight are kept as they are.
         */
        static Seen read(
                ObjectMapper mapper, Path file, List<FetchedSource> fetched, LocalDate today) {
            Map<String, List<String>> previous = new HashMap<>();
            Map<String, List<String>> gone = new HashMap<>();
            if (Files.exists(file)) {
                try {
                    mapper.readTree(file.toFile())
                            .path("records")
                            .fields()
                            .forEachRemaining(
                                    e -> {
                                        List<String> row = new ArrayList<>();
                                        e.getValue().forEach(v -> row.add(v.asText()));
                                        if (row.size() >= 3 && e.getKey().contains("/")) {
                                            (isTombstone(row) ? gone : previous)
                                                    .put(e.getKey(), row);
                                        }
                                    });
                } catch (IOException e) {
                    log.warn("Ignoring unreadable record history [file={}]", file, e);
                }
            }
            Seen seen = new Seen(previous, gone, today);
            Set<String> loaded = new HashSet<>();
            fetched.stream()
                    .filter(f -> f.status() == FetchedSource.Status.LOADED)
                    .forEach(f -> loaded.add(f.source().name()));
            previous.forEach(
                    (key, row) -> {
                        if (!loaded.contains(sourceOf(key))) {
                            seen.rows.put(key, row);
                        }
                    });
            String oldest = today.minusDays(TOMBSTONE_DAYS).toString();
            gone.forEach(
                    (key, row) -> {
                        if (!loaded.contains(sourceOf(key)) || row.get(5).compareTo(oldest) > 0) {
                            seen.rows.put(key, row);
                        }
                    });
            return seen;
        }

        /**
         * Records a record's digest and returns its first seen and last change dates. A previous
         * digest of an older version is not compared: the record keeps its last change date and is
         * not reported as changed.
         *
         * @param key the record's key
         * @param digest a digest of the record's content, with its version prefix
         * @param entry the record as the change log names it
         */
        String[] stamp(String key, String digest, ChangeLog.Entry entry) {
            List<String> old = previous.get(key);
            String now = today.toString();
            String first = old == null ? now : old.get(0);
            String change = old == null ? now : old.get(1);
            List<String> tomb = old == null ? gone.get(key) : null;
            if (tomb != null) {
                // Back after a delisting within the last days: most often a list that briefly
                // dropped records, so it keeps its first seen date and is not new
                first = tomb.get(0);
                restored++;
            } else if (old == null && !knownSources.contains(entry.source())) {
                firstLoads.merge(entry.source(), 1, Integer::sum);
            } else if (old == null) {
                added.add(entry);
            } else if (comparable(old.get(2)) && !digest.equals(old.get(2))) {
                change = now;
                changed.add(entry);
            }
            rows.put(key, List.of(first, change, digest, entry.name(), entry.type()));
            return new String[] {first, change};
        }

        /** Whether a stored digest was computed the way tonight's are. */
        private static boolean comparable(String digest) {
            return digest.startsWith(DIGEST_VERSION + ":");
        }

        /** Records first seen tonight. */
        List<ChangeLog.Entry> added() {
            return added;
        }

        /** Records seen before whose content changed tonight. */
        List<ChangeLog.Entry> changed() {
            return changed;
        }

        /**
         * Records seen before, on a list that loaded tonight, that are no longer published: their
         * name and type come from the previous row, when it kept them. Each is kept as a dated
         * tombstone row for {@value #TOMBSTONE_DAYS} days, and a list that lost more than half its
         * records is marked {@link #suspect() suspect}. Call after every record of the night has
         * been stamped; later calls return the same list.
         */
        List<ChangeLog.Entry> removed() {
            if (removed == null) {
                removed = findRemoved();
            }
            return removed;
        }

        private List<ChangeLog.Entry> findRemoved() {
            List<ChangeLog.Entry> removed = new ArrayList<>();
            Map<String, Integer> before = new HashMap<>();
            Map<String, Integer> lost = new HashMap<>();
            previous.forEach(
                    (key, row) -> {
                        before.merge(sourceOf(key), 1, Integer::sum);
                        if (rows.containsKey(key)) {
                            return;
                        }
                        String name = row.size() > 3 && !row.get(3).isEmpty() ? row.get(3) : null;
                        String type = row.size() > 4 && !row.get(4).isEmpty() ? row.get(4) : null;
                        removed.add(new ChangeLog.Entry(key, name, type, List.of(), List.of()));
                        lost.merge(sourceOf(key), 1, Integer::sum);
                    });
            for (ChangeLog.Entry e : removed) {
                List<String> row = previous.get(e.key());
                rows.put(
                        e.key(),
                        List.of(
                                row.get(0),
                                row.get(1),
                                row.get(2),
                                e.name() == null ? "" : e.name(),
                                e.type() == null ? "" : e.type(),
                                today.toString()));
            }
            lost.forEach(
                    (source, n) -> {
                        if (n >= SUSPECT_MIN && n > SUSPECT_SHARE * before.get(source)) {
                            suspect.add(source);
                        }
                    });
            return removed;
        }

        /** Records of lists Sieve had never loaded before tonight, per list: not new listings. */
        Map<String, Integer> firstLoads() {
            return firstLoads;
        }

        /** Records back on their list within {@value #TOMBSTONE_DAYS} days of leaving it. */
        int restored() {
            return restored;
        }

        /** Lists that lost more than half their records tonight. */
        Set<String> suspect() {
            return suspect;
        }

        LocalDate today() {
            return today;
        }

        Map<String, List<String>> rows() {
            return rows;
        }
    }

    /** The one-letter type code of the search index. */
    static String typeCode(EntityType type) {
        return switch (type) {
            case INDIVIDUAL -> "I";
            case ENTITY -> "E";
            case VESSEL -> "V";
            case AIRCRAFT -> "A";
            case COMPANY -> "C";
            case ORGANIZATION -> "O";
            case CRYPTO_WALLET -> "W";
            case SECURITY -> "S";
        };
    }
}
