package dev.sieve.ingest.dataset;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.SanctionedEntity;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Numbers every refresh that changed the data (roadmap 3.1) and records what it added, changed and
 * removed on each list, compared by record content ({@link EntityDigest}) rather than fetch time.
 *
 * <p>The first refresh compares against the records loaded when the log was opened: with a
 * database-backed index that is the previous run's data, so a restart does not count every record
 * as new. Versions are appended to a JSON-lines file when one is given, and numbering continues
 * from it after a restart. The most recent {@value #KEPT_IN_MEMORY} versions are kept in memory.
 */
public final class DatasetVersions {

    private static final Logger log = LoggerFactory.getLogger(DatasetVersions.class);

    /** Versions kept in memory for the API; older ones remain in the file. */
    public static final int KEPT_IN_MEMORY = 500;

    private final Path file;
    private final ObjectMapper json =
            new ObjectMapper()
                    .registerModule(new JavaTimeModule())
                    .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                    .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    private final Deque<DatasetVersion> versions = new ArrayDeque<>();
    private Map<String, Long> digests;
    private Map<String, ListSource> sourceOf;
    private long lastNumber;

    /**
     * Opens the log.
     *
     * @param file JSON-lines file to append versions to and read past ones from, or {@code null} to
     *     keep them in memory only
     */
    public DatasetVersions(Path file) {
        this.file = file;
        if (file != null && Files.exists(file)) {
            try {
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    if (line.isBlank()) {
                        continue;
                    }
                    DatasetVersion v = json.readValue(line, DatasetVersion.class);
                    remember(v);
                }
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot read dataset versions " + file, e);
            }
            log.info("Dataset versions loaded [file={}, latest={}]", file, lastNumber);
        }
    }

    /**
     * Takes the records loaded now as the point the next version is compared with, unless that
     * point was already taken.
     *
     * @param index the loaded records
     */
    public synchronized void baseline(EntityIndex index) {
        if (digests != null) {
            return;
        }
        digests = new HashMap<>(index.size() * 2);
        sourceOf = new HashMap<>(index.size() * 2);
        for (SanctionedEntity e : index.all()) {
            digests.put(e.id(), EntityDigest.of(e));
            sourceOf.put(e.id(), e.listSource());
        }
    }

    /**
     * Records a new version when the refreshed lists changed.
     *
     * @param index the loaded records after the refresh
     * @param refreshed the lists whose records were replaced in this refresh
     * @return the new version, or empty when nothing changed
     */
    public synchronized Optional<DatasetVersion> record(
            EntityIndex index, Collection<ListSource> refreshed) {
        if (digests == null) {
            digests = new HashMap<>();
            sourceOf = new HashMap<>();
        }
        Map<ListSource, DatasetVersion.SourceChange> changes = new EnumMap<>(ListSource.class);
        for (ListSource source : Set.copyOf(refreshed)) {
            Collection<SanctionedEntity> now = index.findBySource(source);
            Map<String, Long> current = new HashMap<>(now.size() * 2);
            List<String> added = new ArrayList<>();
            List<String> changed = new ArrayList<>();
            for (SanctionedEntity e : now) {
                long d = EntityDigest.of(e);
                current.put(e.id(), d);
                Long before = digests.get(e.id());
                if (before == null) {
                    added.add(e.id());
                } else if (before != d) {
                    changed.add(e.id());
                }
            }
            List<String> removed = new ArrayList<>();
            for (Map.Entry<String, ListSource> entry : sourceOf.entrySet()) {
                if (entry.getValue() == source && !current.containsKey(entry.getKey())) {
                    removed.add(entry.getKey());
                }
            }
            removed.forEach(
                    id -> {
                        digests.remove(id);
                        sourceOf.remove(id);
                    });
            current.forEach(
                    (id, d) -> {
                        digests.put(id, d);
                        sourceOf.put(id, source);
                    });
            DatasetVersion.SourceChange change =
                    new DatasetVersion.SourceChange(
                            now.size(), sorted(added), sorted(changed), sorted(removed));
            if (!change.isEmpty()) {
                changes.put(source, change);
            }
        }
        if (changes.isEmpty()) {
            return Optional.empty();
        }
        DatasetVersion version =
                new DatasetVersion(
                        lastNumber + 1, Instant.now(), digests.size(), contentDigest(), changes);
        remember(version);
        append(version);
        log.info(
                "Dataset version recorded [number={}, added={}, changed={}, removed={}, lists={}]",
                version.number(),
                version.added(),
                version.changed(),
                version.removed(),
                changes.keySet());
        return Optional.of(version);
    }

    /**
     * The latest version.
     *
     * @return the latest version, empty before the first
     */
    public synchronized Optional<DatasetVersion> current() {
        return Optional.ofNullable(versions.peekLast());
    }

    /**
     * Versions kept in memory, oldest first.
     *
     * @return the versions
     */
    public synchronized List<DatasetVersion> all() {
        return List.copyOf(versions);
    }

    /**
     * One version.
     *
     * @param number the version number
     * @return the version, empty when unknown or no longer kept in memory
     */
    public synchronized Optional<DatasetVersion> get(long number) {
        return versions.stream().filter(v -> v.number() == number).findFirst();
    }

    /**
     * Versions after a given one, oldest first.
     *
     * @param number the last version the caller has seen; 0 for all kept
     * @return the later versions
     */
    public synchronized List<DatasetVersion> since(long number) {
        return versions.stream().filter(v -> v.number() > number).toList();
    }

    private void remember(DatasetVersion v) {
        versions.addLast(v);
        while (versions.size() > KEPT_IN_MEMORY) {
            versions.removeFirst();
        }
        lastNumber = Math.max(lastNumber, v.number());
    }

    private void append(DatasetVersion v) {
        if (file == null) {
            return;
        }
        try {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            try (BufferedWriter w =
                    Files.newBufferedWriter(
                            file,
                            StandardCharsets.UTF_8,
                            StandardOpenOption.CREATE,
                            StandardOpenOption.APPEND)) {
                w.write(json.writeValueAsString(v));
                w.newLine();
            }
        } catch (IOException e) {
            log.error("Cannot append dataset version [file={}, number={}]", file, v.number(), e);
        }
    }

    private String contentDigest() {
        long sum = 0;
        for (Map.Entry<String, Long> e : digests.entrySet()) {
            sum += mix(e.getKey(), e.getValue());
        }
        return String.format("%016x", sum);
    }

    /**
     * The content digest of a set of records, as a version computed when it held exactly these
     * records. Lets a rebuilt past dataset be checked against the version it claims to be.
     *
     * @param entities the records
     * @return the digest, 16 hex digits
     */
    public static String contentDigestOf(Collection<SanctionedEntity> entities) {
        long sum = 0;
        for (SanctionedEntity e : entities) {
            sum += mix(e.id(), EntityDigest.of(e));
        }
        return String.format("%016x", sum);
    }

    private static long mix(String id, long digest) {
        long h = id.hashCode() * 0x9E3779B97F4A7C15L ^ digest;
        h ^= h >>> 33;
        h *= 0xff51afd7ed558ccdL;
        h ^= h >>> 33;
        return h;
    }

    private static List<String> sorted(List<String> ids) {
        ids.sort(null);
        return ids;
    }
}
