package dev.sieve.mcp;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.index.InMemoryEntityIndex;
import dev.sieve.core.match.MatchEngine;
import dev.sieve.core.match.MatchResult;
import dev.sieve.core.match.ScreeningRequest;
import dev.sieve.core.model.Address;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.match.CompositeMatchEngine;
import dev.sieve.match.ExactMatchEngine;
import dev.sieve.match.FuzzyMatchEngine;
import dev.sieve.match.NgramIndex;
import dev.sieve.match.NormalizedNameCache;
import dev.sieve.match.PhoneticMatchEngine;
import dev.sieve.match.TokenMatchEngine;
import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * One loaded copy of the published Sieve data: the search index, screened with the same match
 * engines as the REST servers, and on-demand access to full records and the other snapshot files.
 *
 * <p>Screening runs on the search index ({@code search-index.json}), which carries every published
 * record's names, type, list, countries, programs, topics, birth dates, places of birth,
 * identifiers, addresses and gender: everything the engines and the evidence scorer weigh. Full
 * records (remarks, listing reasons, relations, history) are read from the entity shards when a
 * record is asked for.
 *
 * <p>A record's key is {@code SOURCE/id}, since raw ids repeat across lists; the entities built for
 * matching carry that key as their id.
 */
final class Snapshot {

    private static final Logger log = LoggerFactory.getLogger(Snapshot.class);

    /** Shard files kept in memory; a shard holds a few hundred records. */
    private static final int SHARD_CACHE = 64;

    /**
     * How long a screening waits for the indexes right after start-up before it answers with the
     * {@link QuickScan} instead. Clients and directories time a call out after 10 to 60 seconds.
     */
    static final long SCREEN_WAIT_MILLIS = 2_000;

    private final DataSource data;
    private final ObjectMapper mapper;
    private final String generatedAt;
    private final String digest;
    private final Map<String, IndexEntry> entries;
    private final Map<String, List<String>> groups;
    private final InMemoryEntityIndex index;
    private final MatchEngine engine;
    private final NormalizedNameCache nameCache;
    private final NgramIndex ngramIndex;
    private final PhoneticMatchEngine phonetic;
    private final CompletableFuture<Void> ready = new CompletableFuture<>();
    private final Map<String, JsonNode> shards;
    private final Map<String, Optional<JsonNode>> files = new ConcurrentHashMap<>();

    private Snapshot(DataSource data, ObjectMapper mapper, IndexFile file, String digest) {
        this.data = data;
        this.mapper = mapper;
        this.generatedAt = file.generatedAt();
        this.digest = digest;
        this.entries = new LinkedHashMap<>();
        this.groups = new HashMap<>();
        this.index = new InMemoryEntityIndex();
        int skipped = 0;
        List<SanctionedEntity> entities = new ArrayList<>(file.entries().size());
        for (IndexEntry entry : file.entries()) {
            Optional<SanctionedEntity> entity = toEntity(entry);
            if (entity.isEmpty()) {
                skipped++;
                continue;
            }
            entities.add(entity.get());
            entries.put(entry.key(), entry);
            if (entry.group() != null) {
                groups.computeIfAbsent(entry.group(), g -> new ArrayList<>()).add(entry.key());
            }
        }
        index.addAll(entities);
        if (skipped > 0) {
            log.warn("Index entries skipped, unknown list or type [count={}]", skipped);
        }
        this.nameCache = new NormalizedNameCache();
        this.ngramIndex = new NgramIndex();
        this.phonetic = new PhoneticMatchEngine(nameCache, ngramIndex);
        this.engine =
                new CompositeMatchEngine(
                        List.of(
                                new ExactMatchEngine(nameCache, ngramIndex),
                                new FuzzyMatchEngine(nameCache, ngramIndex),
                                phonetic,
                                new TokenMatchEngine(nameCache, ngramIndex)));
        this.shards =
                Collections.synchronizedMap(
                        new LinkedHashMap<>(16, 0.75f, true) {
                            @Override
                            protected boolean removeEldestEntry(Map.Entry<String, JsonNode> e) {
                                return size() > SHARD_CACHE;
                            }
                        });
    }

    /**
     * Loads the search index and starts building the matching structures in the background.
     *
     * <p>The records can be looked up as soon as this returns; {@link #screen} waits until the name
     * cache and the trigram and phonetic indexes are built (see {@link #awaitReady}).
     *
     * @param data where the snapshot is read from
     * @param mapper the JSON mapper
     * @return the loaded snapshot
     * @throws IOException if the search index cannot be read
     */
    static Snapshot load(DataSource data, ObjectMapper mapper) throws IOException {
        return load(data, mapper, null);
    }

    /**
     * Loads the search index unless it is byte for byte the one {@code previous} was loaded from,
     * so a long-running server does not rebuild its indexes for data it already holds.
     *
     * @param data where the snapshot is read from
     * @param mapper the JSON mapper
     * @param previous the snapshot answering now, or null
     * @return a new snapshot, or {@code previous} when the search index has not changed
     * @throws IOException if the search index cannot be read
     */
    static Snapshot load(DataSource data, ObjectMapper mapper, Snapshot previous)
            throws IOException {
        long start = System.nanoTime();
        byte[] bytes = data.read("search-index.json");
        String digest = digest(bytes);
        if (previous != null && digest.equals(previous.digest)) {
            log.info("Snapshot unchanged [generatedAt={}]", previous.generatedAt);
            return previous;
        }
        IndexFile file = mapper.readValue(bytes, IndexFile.class);
        Snapshot snapshot = new Snapshot(data, mapper, file, digest);
        log.info(
                "Snapshot loaded [from={}, generatedAt={}, records={}, ms={}]",
                data.location(),
                snapshot.generatedAt,
                snapshot.entries.size(),
                (System.nanoTime() - start) / 1_000_000);
        Thread.ofPlatform().daemon().name("sieve-mcp-index").start(snapshot::buildIndexes);
        return snapshot;
    }

    /**
     * Builds the name cache, then the trigram and phonetic indexes side by side (both read only the
     * name cache), then runs one screening so every engine is ready.
     */
    private void buildIndexes() {
        long start = System.nanoTime();
        try {
            nameCache.ensureBuilt(index);
            CompletableFuture<Void> trigrams =
                    CompletableFuture.runAsync(() -> ngramIndex.ensureBuilt(index, nameCache));
            phonetic.screen(ScreeningRequest.of("warm up", 0.99), index);
            trigrams.join();
            engine.screen(ScreeningRequest.of("warm up", 0.99), index);
            log.info(
                    "Matching indexes built [records={}, ms={}]",
                    entries.size(),
                    (System.nanoTime() - start) / 1_000_000);
            ready.complete(null);
        } catch (RuntimeException | Error e) {
            // An OutOfMemoryError on a small machine must not leave screening waiting forever:
            // once the build has failed, screening keeps answering with the quick scan.
            log.error("Matching indexes could not be built [error={}]", e.toString());
            ready.completeExceptionally(e);
        }
    }

    /**
     * Waits until the matching indexes are built.
     *
     * @param timeoutMillis how long to wait
     * @throws NotReadyException if they are still being built after the wait
     */
    void awaitReady(long timeoutMillis) {
        try {
            ready.get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            throw new NotReadyException(entries.size());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new NotReadyException(entries.size());
        } catch (ExecutionException e) {
            throw new IllegalStateException("Matching indexes could not be built", e.getCause());
        }
    }

    private static String digest(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is missing", e);
        }
    }

    /** Whether the matching indexes are built and screening answers without waiting. */
    boolean isReady() {
        return ready.isDone() && !ready.isCompletedExceptionally();
    }

    /** Thrown when a screening arrives before the matching indexes are built. */
    static final class NotReadyException extends RuntimeException {
        NotReadyException(int records) {
            super(
                    "Sieve is still indexing "
                            + records
                            + " records after starting up. This takes a few seconds once per"
                            + " start; try the same call again shortly.");
        }
    }

    /** When the snapshot was generated, as the site states it. */
    String generatedAt() {
        return generatedAt == null ? "" : generatedAt;
    }

    /** Where the snapshot was read from. */
    String location() {
        return data.location();
    }

    /** Number of published records loaded. */
    int size() {
        return entries.size();
    }

    /**
     * Screens a name.
     *
     * @param request the screening request
     * @return matches, best first
     */
    List<MatchResult> screen(ScreeningRequest request) {
        return screening(request).results();
    }

    /**
     * Screens a name with the full engines, or with the {@link QuickScan} while their indexes are
     * still being built (or could not be built), so a call right after start-up still answers.
     *
     * @param request the screening request
     * @return the matches, best first, and whether the quick scan produced them
     */
    Screening screening(ScreeningRequest request) {
        if (indexesReady(SCREEN_WAIT_MILLIS)) {
            return new Screening(engine.screen(request, index), false);
        }
        return new Screening(QuickScan.screen(request, index.all()), true);
    }

    /**
     * The result of a screening.
     *
     * @param results matches, best first
     * @param quick whether the quick scan produced them because the full indexes were not ready
     */
    record Screening(List<MatchResult> results, boolean quick) {}

    /** Screens with the {@link QuickScan} alone, whatever the state of the full indexes. */
    List<MatchResult> quickScreen(ScreeningRequest request) {
        return QuickScan.screen(request, index.all());
    }

    private boolean indexesReady(long timeoutMillis) {
        try {
            ready.get(timeoutMillis, TimeUnit.MILLISECONDS);
            return true;
        } catch (TimeoutException | ExecutionException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * Looks up a record's index entry.
     *
     * @param key the record's key, {@code SOURCE/id}
     * @return the entry, empty when no published record has that key
     */
    Optional<IndexEntry> entry(String key) {
        return Optional.ofNullable(entries.get(key));
    }

    /**
     * Finds the published records that carry an identifier.
     *
     * @param identifierKey the identifier in the index's form: upper case letters and digits only
     * @return the entries carrying it, in index order
     */
    List<IndexEntry> withIdentifier(String identifierKey) {
        List<IndexEntry> found = new ArrayList<>();
        for (IndexEntry entry : entries.values()) {
            if (entry.identifiers().contains(identifierKey)) {
                found.add(entry);
            }
        }
        return found;
    }

    /**
     * The keys of the other published records matched to the same person or company on other lists.
     *
     * @param entry a record's index entry
     * @return the other records' keys, empty when the record is on one list only
     */
    List<String> sameEntityElsewhere(IndexEntry entry) {
        if (entry.group() == null) {
            return List.of();
        }
        return groups.getOrDefault(entry.group(), List.of()).stream()
                .filter(k -> !k.equals(entry.key()))
                .toList();
    }

    /**
     * Reads a record's full published form from its entity shard.
     *
     * @param entry the record's index entry
     * @return the record as published, empty when the shard does not hold it
     * @throws IOException if the shard cannot be read
     */
    Optional<JsonNode> record(IndexEntry entry) throws IOException {
        String path = "entities/" + entry.source() + "/" + entry.shard() + ".json";
        JsonNode shard = shards.get(path);
        if (shard == null) {
            shard = mapper.readTree(data.read(path));
            shards.put(path, shard);
        }
        String id = entry.id();
        for (JsonNode record : shard) {
            if (id.equals(record.path("id").asText())) {
                return Optional.of(record);
            }
        }
        return Optional.empty();
    }

    /**
     * Reads one of the snapshot's aggregate files, such as {@code sources.json}, once per snapshot.
     *
     * @param path the file's path
     * @return the parsed file, empty when the snapshot has no such file
     * @throws IOException if the file exists but cannot be read
     */
    Optional<JsonNode> file(String path) throws IOException {
        Optional<JsonNode> cached = files.get(path);
        if (cached != null) {
            return cached;
        }
        Optional<JsonNode> read;
        try {
            read = Optional.of(mapper.readTree(data.read(path)));
        } catch (NoSuchFileException e) {
            read = Optional.empty();
        } catch (IOException e) {
            if (e.getMessage() != null && e.getMessage().startsWith("HTTP 404")) {
                read = Optional.empty();
            } else {
                throw e;
            }
        }
        files.put(path, read);
        return read;
    }

    /**
     * A link to a record's page on the public dashboard.
     *
     * @param entry the record's index entry
     * @return the URL, empty when the data is not the public site's
     */
    Optional<String> pageUrl(IndexEntry entry) {
        String site = data.siteUrl();
        if (site.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(
                site
                        + "#/entity/"
                        + entry.source()
                        + "/"
                        + java.net.URLEncoder.encode(
                                        entry.id(), java.nio.charset.StandardCharsets.UTF_8)
                                .replace("+", "%20"));
    }

    private static Optional<SanctionedEntity> toEntity(IndexEntry entry) {
        ListSource source;
        EntityType type;
        try {
            source = ListSource.valueOf(entry.source());
            type = typeOf(entry.type());
        } catch (IllegalArgumentException | NullPointerException e) {
            return Optional.empty();
        }
        List<NameInfo> aliases = entry.aliases().stream().map(a -> name(a, NameType.AKA)).toList();
        List<Address> addresses =
                entry.addresses().stream()
                        .map(a -> new Address(null, null, null, null, null, a))
                        .toList();
        List<Identifier> identifiers =
                entry.identifiers().stream()
                        .map(i -> new Identifier(IdentifierType.OTHER, i, null, null))
                        .toList();
        List<LocalDate> births = new ArrayList<>();
        for (String b : entry.birthDates()) {
            try {
                births.add(LocalDate.parse(b));
            } catch (DateTimeParseException e) {
                // A date the site could not write in full is left out of the evidence
            }
        }
        Set<RiskTopic> topics = EnumSet.noneOf(RiskTopic.class);
        for (String topic : entry.topics()) {
            try {
                topics.add(RiskTopic.valueOf(topic));
            } catch (IllegalArgumentException e) {
                // A topic this version does not know is not needed for matching
            }
        }
        if (topics.isEmpty()) {
            topics.add(RiskTopic.SANCTION);
        }
        List<SanctionsProgram> programs =
                entry.programs().stream().map(p -> new SanctionsProgram(p, p, source)).toList();
        return Optional.of(
                new SanctionedEntity(
                        entry.key(),
                        type,
                        source,
                        name(entry.name(), NameType.PRIMARY),
                        aliases,
                        addresses,
                        identifiers,
                        entry.countries(),
                        List.of(),
                        births,
                        entry.birthPlaces(),
                        genderOf(entry.gender()),
                        null,
                        null,
                        List.of(),
                        null,
                        programs,
                        null,
                        null,
                        topics,
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of()));
    }

    private static NameInfo name(String fullName, NameType type) {
        return new NameInfo(fullName, null, null, null, null, type, NameStrength.STRONG, null);
    }

    static EntityType typeOf(String code) {
        return switch (code) {
            case "I" -> EntityType.INDIVIDUAL;
            case "E" -> EntityType.ENTITY;
            case "V" -> EntityType.VESSEL;
            case "A" -> EntityType.AIRCRAFT;
            case "C" -> EntityType.COMPANY;
            case "O" -> EntityType.ORGANIZATION;
            case "W" -> EntityType.CRYPTO_WALLET;
            case "S" -> EntityType.SECURITY;
            default -> throw new IllegalArgumentException("Unknown type code " + code);
        };
    }

    private static Gender genderOf(String code) {
        if (code == null) {
            return null;
        }
        return switch (code) {
            case "M" -> Gender.MALE;
            case "F" -> Gender.FEMALE;
            case "O" -> Gender.OTHER;
            default -> null;
        };
    }

    /** The search index file. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record IndexFile(String generatedAt, int shardSize, List<IndexEntry> entries) {
        IndexFile {
            entries = entries == null ? List.of() : entries;
        }
    }

    /**
     * One record of the search index, in the index's short field names.
     *
     * @param key {@code SOURCE/id}
     * @param group key of the first record of the same person or company across lists, or null
     * @param name primary name
     * @param aliases other names
     * @param type type code (I, E, V, A, C, O, W, S)
     * @param source list
     * @param countries ISO country codes
     * @param programs program codes
     * @param topics risk topics; absent means sanctioned only
     * @param shard shard number of the full record
     * @param birthDates dates of birth
     * @param birthPlaces places of birth
     * @param identifiers identifier values, upper case letters and digits only
     * @param addresses addresses as text
     * @param gender M, F or O
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record IndexEntry(
            @JsonProperty("k") String key,
            @JsonProperty("g") String group,
            @JsonProperty("n") String name,
            @JsonProperty("a") List<String> aliases,
            @JsonProperty("t") String type,
            @JsonProperty("s") String source,
            @JsonProperty("c") List<String> countries,
            @JsonProperty("p") List<String> programs,
            @JsonProperty("o") List<String> topics,
            @JsonProperty("f") int shard,
            @JsonProperty("b") List<String> birthDates,
            @JsonProperty("pb") List<String> birthPlaces,
            @JsonProperty("i") List<String> identifiers,
            @JsonProperty("ad") List<String> addresses,
            @JsonProperty("x") String gender) {

        IndexEntry {
            Objects.requireNonNull(key, "key must not be null");
            name = name == null ? "" : name;
            aliases = aliases == null ? List.of() : aliases;
            countries = countries == null ? List.of() : countries;
            programs = programs == null ? List.of() : programs;
            topics = topics == null || topics.isEmpty() ? List.of("SANCTION") : topics;
            birthDates = birthDates == null ? List.of() : birthDates;
            birthPlaces = birthPlaces == null ? List.of() : birthPlaces;
            identifiers = identifiers == null ? List.of() : identifiers;
            addresses = addresses == null ? List.of() : addresses;
        }

        /** The record's id on its list: the key without the list prefix. */
        String id() {
            int slash = key.indexOf('/');
            return slash < 0 ? key : key.substring(slash + 1);
        }

        /** The record's type as a name, such as INDIVIDUAL. */
        String typeName() {
            try {
                return typeOf(type).name();
            } catch (IllegalArgumentException | NullPointerException e) {
                return String.valueOf(type);
            }
        }
    }
}
