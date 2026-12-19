package dev.sieve.cli.snapshot;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.ingest.ListMetadata;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Keeps the last published copy of a list whose fetch failed tonight, so that a list a publisher's
 * site refuses for one night does not drop out of the snapshot.
 *
 * <p>Some publishers block part of the network GitHub's runners use, so a list loads on one night
 * and fails on the next. For each failed list, this reads the previous snapshot's {@code
 * sources.json} and the list's entity shards ({@code entities/SOURCE/N.json}) and marks the list
 * {@link FetchedSource.Status#STALE}, with the time it last loaded. A copy older than {@link
 * #MAX_AGE} is not kept: the list then stays failed, so that a list that has stopped loading for
 * good is not shown as current forever. Records the previous snapshot left unpublished are not in
 * its shards, so they are not carried over.
 *
 * <p>{@link #prefetched(String)} reads a snapshot of a few lists that another machine fetched
 * shortly before (the Blocked sources workflow on the project's own runner, whose address the
 * publishers do not refuse). A failed list that loaded there within {@link #PREFETCH_MAX_AGE}
 * counts as loaded tonight, with that machine's fetch time.
 */
public final class CarryOver {

    /** How long a list's last copy is kept while it keeps failing. */
    static final Duration MAX_AGE = Duration.ofDays(14);

    /** How old a copy fetched on another machine may be and still count as tonight's. */
    static final Duration PREFETCH_MAX_AGE = Duration.ofHours(36);

    private static final Logger log = LoggerFactory.getLogger(CarryOver.class);
    private static final int MAX_SHARDS = 10_000;
    private static final TypeReference<List<SanctionedEntity>> SHARD = new TypeReference<>() {};

    /** Reads a file of the previous snapshot by its path relative to the snapshot directory. */
    @FunctionalInterface
    interface PreviousFiles {
        Optional<byte[]> read(String path) throws IOException, InterruptedException;
    }

    private final PreviousFiles files;
    private final boolean prefetch;
    private final ObjectMapper mapper =
            new ObjectMapper()
                    .registerModule(new JavaTimeModule())
                    .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    CarryOver(PreviousFiles files) {
        this(files, false);
    }

    private CarryOver(PreviousFiles files, boolean prefetch) {
        this.files = Objects.requireNonNull(files, "files");
        this.prefetch = prefetch;
    }

    /**
     * Reads a snapshot of lists fetched on another machine shortly before tonight's run. A list
     * that fails tonight and loaded there within {@link #PREFETCH_MAX_AGE} is taken from it as
     * {@link FetchedSource.Status#LOADED}; lists it did not load stay failed.
     *
     * @param location a directory, or an http(s) URL of a snapshot's data directory
     * @return the carry-over that takes recent loaded copies only
     */
    public static CarryOver prefetched(String location) {
        return new CarryOver(from(location).files, true);
    }

    /**
     * Reads the previous snapshot from a published site's data directory or from a local directory.
     *
     * @param location an http(s) URL such as {@code https://sieveaml.org/data}, or a directory
     * @return the carry-over
     */
    public static CarryOver from(String location) {
        if (location.startsWith("http://") || location.startsWith("https://")) {
            String base = location.endsWith("/") ? location : location + "/";
            HttpClient client =
                    HttpClient.newBuilder()
                            .connectTimeout(Duration.ofSeconds(30))
                            .followRedirects(HttpClient.Redirect.NORMAL)
                            .build();
            return new CarryOver(
                    path -> {
                        HttpRequest request =
                                HttpRequest.newBuilder(URI.create(base + path))
                                        .timeout(Duration.ofSeconds(120))
                                        .header("User-Agent", "sieve-aml/1.0")
                                        .GET()
                                        .build();
                        HttpResponse<byte[]> response =
                                client.send(request, HttpResponse.BodyHandlers.ofByteArray());
                        if (response.statusCode() == 404) {
                            return Optional.empty();
                        }
                        if (response.statusCode() != 200) {
                            throw new IOException(
                                    "status " + response.statusCode() + " for " + base + path);
                        }
                        return Optional.of(response.body());
                    });
        }
        Path dir = Path.of(location);
        return new CarryOver(
                path -> {
                    Path file = dir.resolve(path);
                    return Files.isRegularFile(file)
                            ? Optional.of(Files.readAllBytes(file))
                            : Optional.empty();
                });
    }

    /**
     * Replaces each failed list with its last published copy, where one is recent enough.
     *
     * @param fetched tonight's outcomes
     * @param now the snapshot time
     * @return the outcomes, with failed lists that have a recent copy marked stale
     */
    public List<FetchedSource> apply(List<FetchedSource> fetched, Instant now) {
        if (fetched.stream().noneMatch(f -> f.status() == FetchedSource.Status.FAILED)) {
            return fetched;
        }
        JsonNode previous;
        try {
            previous = files.read("sources.json").map(this::tree).orElse(null);
        } catch (Exception e) {
            log.warn("Previous snapshot unreadable, no list carried over [error={}]", e.toString());
            return fetched;
        }
        if (previous == null) {
            log.warn("No previous sources.json, no list carried over");
            return fetched;
        }
        List<FetchedSource> out = new ArrayList<>(fetched.size());
        for (FetchedSource f : fetched) {
            out.add(f.status() == FetchedSource.Status.FAILED ? carry(f, previous, now) : f);
        }
        return out;
    }

    private FetchedSource carry(FetchedSource failed, JsonNode previous, Instant now) {
        String name = failed.source().name();
        JsonNode row = null;
        for (JsonNode r : previous.path("sources")) {
            if (name.equals(r.path("source").asText())) {
                row = r;
            }
        }
        if (prefetch && row != null && !"LOADED".equals(row.path("status").asText())) {
            log.info("List not loaded on the other machine either [source={}]", name);
            return failed;
        }
        Instant since = row == null ? null : lastLoaded(row, previous);
        if (since == null) {
            log.info("No earlier copy of a failed list [source={}]", name);
            return failed;
        }
        if (Duration.between(since, now).compareTo(prefetch ? PREFETCH_MAX_AGE : MAX_AGE) > 0) {
            log.info(
                    "Last copy of a failed list too old to keep [source={}, since={}]",
                    name,
                    since);
            return failed;
        }
        List<SanctionedEntity> entities = new ArrayList<>();
        try {
            for (int shard = 0; shard < MAX_SHARDS; shard++) {
                Optional<byte[]> bytes = files.read("entities/" + name + "/" + shard + ".json");
                if (bytes.isEmpty()) {
                    break;
                }
                JsonNode records = tree(bytes.get());
                for (JsonNode record : records) {
                    keepComponents(record, SanctionedEntity.class);
                }
                // Through bytes, and with the published-only fields removed: both treeToValue
                // and skipping unknown properties need a newer jackson-core than the classpath has
                entities.addAll(mapper.readValue(mapper.writeValueAsBytes(records), SHARD));
            }
        } catch (Exception e) {
            log.warn(
                    "Last copy of a failed list unreadable [source={}, error={}]",
                    name,
                    e.toString());
            return failed;
        }
        if (entities.isEmpty()) {
            return failed;
        }
        if (prefetch) {
            log.info(
                    "Took a list fetched on another machine [source={}, entities={}, at={}]",
                    name,
                    entities.size(),
                    since);
            return new FetchedSource(
                    failed.source(),
                    FetchedSource.Status.LOADED,
                    entities,
                    metadata(failed, row, since, entities.size()),
                    failed.duration(),
                    Optional.empty());
        }
        log.info(
                "Kept the last copy of a failed list [source={}, entities={}, since={}]",
                name,
                entities.size(),
                since);
        return new FetchedSource(
                failed.source(),
                FetchedSource.Status.STALE,
                entities,
                failed.metadata(),
                failed.duration(),
                failed.error(),
                Optional.of(since));
    }

    /** The other machine's fetch details, so that sources.json shows when the list was read. */
    private static Optional<ListMetadata> metadata(
            FetchedSource failed, JsonNode row, Instant at, int count) {
        String uri = row.path("listUri").asText("");
        if (uri.isEmpty()) {
            return failed.metadata();
        }
        try {
            return Optional.of(
                    new ListMetadata(
                            failed.source(),
                            at,
                            row.path("etag").isTextual() ? row.path("etag").asText() : null,
                            row.path("contentHash").isTextual()
                                    ? row.path("contentHash").asText()
                                    : null,
                            URI.create(uri),
                            count));
        } catch (IllegalArgumentException e) {
            return failed.metadata();
        }
    }

    /** When the list last really loaded: a loaded row's fetch time, or a stale row's own date. */
    private static Instant lastLoaded(JsonNode row, JsonNode previous) {
        String status = row.path("status").asText();
        String at;
        if ("STALE".equals(status)) {
            at = row.path("staleSince").asText(null);
        } else if ("LOADED".equals(status)) {
            at = row.path("lastFetched").asText(previous.path("generatedAt").asText(null));
        } else {
            return null;
        }
        try {
            return at == null || at.isEmpty() ? null : instant(at);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Instant instant(String value) {
        // Jackson writes an Instant either as ISO text or as epoch seconds with a fraction
        if (value.matches("-?\\d+(\\.\\d+)?")) {
            java.math.BigDecimal seconds = new java.math.BigDecimal(value);
            return Instant.ofEpochSecond(
                    seconds.longValue(),
                    seconds.remainder(java.math.BigDecimal.ONE).movePointRight(9).intValue());
        }
        return Instant.parse(value);
    }

    /**
     * Removes the fields a published record adds to an entity ({@code firstSeen}, {@code
     * linkedFrom}, a relation's {@code targetKey} and the like), keeping only the components of the
     * record type, at every level.
     */
    static void keepComponents(JsonNode node, java.lang.reflect.Type type) {
        Class<?> raw =
                type instanceof java.lang.reflect.ParameterizedType p
                        ? (Class<?>) p.getRawType()
                        : type instanceof Class<?> c ? c : null;
        if (raw == null) {
            return;
        }
        if (node.isArray()
                && java.util.Collection.class.isAssignableFrom(raw)
                && type instanceof java.lang.reflect.ParameterizedType p) {
            for (JsonNode element : node) {
                keepComponents(element, p.getActualTypeArguments()[0]);
            }
            return;
        }
        if (!node.isObject() || !raw.isRecord()) {
            return;
        }
        java.util.Map<String, java.lang.reflect.Type> components = new java.util.HashMap<>();
        for (var component : raw.getRecordComponents()) {
            components.put(component.getName(), component.getGenericType());
        }
        var fields = ((com.fasterxml.jackson.databind.node.ObjectNode) node).fields();
        while (fields.hasNext()) {
            var field = fields.next();
            java.lang.reflect.Type componentType = components.get(field.getKey());
            if (componentType == null) {
                fields.remove();
            } else {
                keepComponents(field.getValue(), componentType);
            }
        }
    }

    private JsonNode tree(byte[] bytes) {
        try {
            return mapper.readTree(bytes);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
