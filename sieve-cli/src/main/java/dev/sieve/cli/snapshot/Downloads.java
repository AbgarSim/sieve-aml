package dev.sieve.cli.snapshot;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.sieve.core.model.Address;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.ingest.SourceCatalog;
import dev.sieve.ingest.SourceInfo;
import dev.sieve.ingest.ftm.FtmWriter;
import java.io.BufferedOutputStream;
import java.io.BufferedWriter;
import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;

/**
 * Writes the bulk download files of a snapshot into {@code downloads/}: every published record of
 * the lists whose publishers allow republishing (see {@link SourceInfo.Reuse}), and the records
 * that appeared, left or changed tonight.
 *
 * <pre>
 *   downloads/targets.csv        one row per record, multi-valued fields joined by "; "
 *   downloads/targets.jsonl.gz   one record per line, the same fields as the entity shards
 *   downloads/entities.jsonl.gz  the same records in the FollowTheMoney entity format: one object
 *                                per line with id, schema and properties, plus sanction, relation
 *                                and position objects
 *   downloads/changes.csv        tonight's added, removed and changed records, complete
 *   downloads/changes.jsonl      the same, one change per line
 *   downloads/index.json         the files, their sizes and checksums, and per list the licence,
 *                                the credit to give and how many records the files hold
 * </pre>
 *
 * <p>Records of lists whose terms are unclear or restricted are left out of every file, and
 * politically exposed persons never reach this class: the snapshot does not publish them.
 */
final class Downloads implements Closeable {

    /** Format version of the download files, bumped on incompatible changes. */
    static final int FORMAT_VERSION = 1;

    static final List<String> TARGET_COLUMNS =
            List.of(
                    "key",
                    "source",
                    "id",
                    "type",
                    "name",
                    "aliases",
                    "birth_dates",
                    "birth_places",
                    "gender",
                    "deceased",
                    "nationalities",
                    "citizenships",
                    "countries",
                    "addresses",
                    "identifiers",
                    "programs",
                    "topics",
                    "listed_on",
                    "first_seen",
                    "last_change",
                    "remarks");

    static final List<String> CHANGE_COLUMNS =
            List.of("date", "change", "key", "source", "name", "type", "countries", "programs");

    private static final String SEPARATOR = "; ";

    private final ObjectMapper mapper;
    private final Path dir;
    private final Instant now;
    private final Function<ListSource, SourceInfo.Reuse> reuse;
    private final Writer csv;
    private final Writer jsonl;
    private final OutputStream entities;
    private final FtmWriter ftm = new FtmWriter();
    private final Set<String> positions = new HashSet<>();
    private long entityObjects;
    private final Map<ListSource, Integer> records = new EnumMap<>(ListSource.class);
    private int changes;
    private boolean closed;

    private Downloads(
            ObjectMapper mapper,
            Path dir,
            Instant now,
            Function<ListSource, SourceInfo.Reuse> reuse)
            throws IOException {
        this.mapper = mapper;
        this.dir = dir;
        this.now = now;
        this.reuse = reuse;
        Files.createDirectories(dir);
        this.csv = writer(Files.newOutputStream(dir.resolve("targets.csv")));
        this.jsonl =
                writer(
                        new GZIPOutputStream(
                                Files.newOutputStream(dir.resolve("targets.jsonl.gz"))));
        this.entities =
                new BufferedOutputStream(
                        new GZIPOutputStream(
                                Files.newOutputStream(dir.resolve("entities.jsonl.gz"))),
                        1 << 16);
        row(csv, TARGET_COLUMNS);
    }

    /**
     * Opens the download files in {@code outDir/downloads}, taking each list's terms from the
     * {@link SourceCatalog}.
     */
    static Downloads open(ObjectMapper mapper, Path outDir, Instant now) throws IOException {
        return open(mapper, outDir, now, source -> SourceCatalog.info(source).reuse());
    }

    static Downloads open(
            ObjectMapper mapper,
            Path outDir,
            Instant now,
            Function<ListSource, SourceInfo.Reuse> reuse)
            throws IOException {
        return new Downloads(
                Objects.requireNonNull(mapper),
                outDir.resolve("downloads"),
                Objects.requireNonNull(now),
                Objects.requireNonNull(reuse));
    }

    private static Writer writer(OutputStream out) {
        return new BufferedWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8), 1 << 16);
    }

    /** Whether a list's records go into the files. */
    boolean includes(ListSource source) {
        return reuse.apply(source).republishable();
    }

    /**
     * Adds one published record.
     *
     * @param entity the record
     * @param record the record as written to the entity shards, with its history dates
     * @param countries the record's country codes
     */
    void add(SanctionedEntity entity, ObjectNode record, Collection<String> countries)
            throws IOException {
        if (!includes(entity.listSource())) {
            return;
        }
        String key = SnapshotWriter.key(entity);
        ObjectNode line = mapper.createObjectNode();
        line.put("key", key);
        line.setAll(record);
        jsonl.write(mapper.writeValueAsString(line));
        jsonl.write('\n');
        for (ObjectNode node : ftm.toFtm(entity)) {
            if (node.path("schema").asText().equals("Position")
                    && !positions.add(node.path("id").asText())) {
                continue;
            }
            entities.write(mapper.writeValueAsBytes(node));
            entities.write('\n');
            entityObjects++;
        }

        List<String> values = new ArrayList<>(TARGET_COLUMNS.size());
        values.add(key);
        values.add(entity.listSource().name());
        values.add(entity.id());
        values.add(entity.entityType().name().toLowerCase());
        values.add(entity.primaryName().fullName());
        values.add(
                join(
                        entity.aliases().stream()
                                .map(NameInfo::fullName)
                                .filter(n -> !n.equals(entity.primaryName().fullName()))
                                .distinct()));
        values.add(join(entity.datesOfBirth().stream().map(LocalDate::toString).distinct()));
        values.add(join(entity.placesOfBirth().stream().distinct()));
        values.add(entity.gender() == null ? "" : entity.gender().name().toLowerCase());
        values.add(entity.deceased() == null ? "" : entity.deceased().toString());
        values.add(join(entity.nationalities().stream().distinct()));
        values.add(join(entity.citizenships().stream().distinct()));
        values.add(join(countries.stream()));
        values.add(join(entity.addresses().stream().map(Downloads::address).distinct()));
        values.add(join(entity.identifiers().stream().map(Downloads::identifier).distinct()));
        values.add(join(entity.programs().stream().map(SanctionsProgram::code).distinct()));
        values.add(join(entity.topics().stream().map(RiskTopic::name)));
        values.add(
                entity.listedDate() == null
                        ? ""
                        : LocalDate.ofInstant(entity.listedDate(), ZoneOffset.UTC).toString());
        values.add(record.path("firstSeen").asText(""));
        values.add(record.path("lastChange").asText(""));
        values.add(entity.remarks() == null ? "" : entity.remarks());
        row(csv, values);
        records.merge(entity.listSource(), 1, Integer::sum);
    }

    /**
     * Writes tonight's changes of the included lists, complete (the change log on the site keeps
     * only the first records of each kind).
     */
    void writeChanges(
            LocalDate date,
            List<ChangeLog.Entry> added,
            List<ChangeLog.Entry> removed,
            List<ChangeLog.Entry> changed)
            throws IOException {
        try (Writer changesCsv = writer(Files.newOutputStream(dir.resolve("changes.csv")));
                Writer changesJsonl = writer(Files.newOutputStream(dir.resolve("changes.jsonl")))) {
            row(changesCsv, CHANGE_COLUMNS);
            changes = 0;
            for (Map.Entry<String, List<ChangeLog.Entry>> kind :
                    List.of(
                            Map.entry("added", added),
                            Map.entry("removed", removed),
                            Map.entry("changed", changed))) {
                for (ChangeLog.Entry entry : kind.getValue()) {
                    Optional<ListSource> source = sourceOf(entry);
                    if (source.isEmpty() || !includes(source.get())) {
                        continue;
                    }
                    String type = entry.type() == null ? "" : typeName(entry.type());
                    String name = entry.name() == null ? "" : entry.name();
                    row(
                            changesCsv,
                            List.of(
                                    date.toString(),
                                    kind.getKey(),
                                    entry.key(),
                                    source.get().name(),
                                    name,
                                    type,
                                    join(entry.countries().stream()),
                                    join(entry.programs().stream())));
                    Map<String, Object> line = new LinkedHashMap<>();
                    line.put("date", date.toString());
                    line.put("change", kind.getKey());
                    line.put("key", entry.key());
                    line.put("source", source.get().name());
                    line.put("name", name);
                    line.put("type", type);
                    line.put("countries", entry.countries());
                    line.put("programs", entry.programs());
                    changesJsonl.write(mapper.writeValueAsString(line));
                    changesJsonl.write('\n');
                    changes++;
                }
            }
        }
    }

    /**
     * Closes the record files and writes {@code index.json}.
     *
     * @param loaded the lists that loaded tonight
     */
    void finish(Collection<ListSource> loaded) throws IOException {
        close();
        List<Map<String, Object>> files = new ArrayList<>();
        int total = records.values().stream().mapToInt(Integer::intValue).sum();
        files.add(
                file(
                        "targets.csv",
                        "csv",
                        total,
                        "Every published record of the included lists, one row each"));
        files.add(
                file(
                        "targets.jsonl.gz",
                        "jsonl+gzip",
                        total,
                        "The same records with every field, one JSON object per line, gzipped"));
        files.add(
                file(
                        "entities.jsonl.gz",
                        "jsonl+gzip",
                        Math.toIntExact(entityObjects),
                        "The same records in the FollowTheMoney entity format (id, schema,"
                                + " properties), with their sanctions, relations and positions as"
                                + " objects of their own, one per line, gzipped"));
        if (Files.exists(dir.resolve("changes.csv"))) {
            files.add(
                    file(
                            "changes.csv",
                            "csv",
                            changes,
                            "The records that were added, removed or changed tonight"));
            files.add(
                    file(
                            "changes.jsonl",
                            "jsonl",
                            changes,
                            "The same changes, one JSON object per line"));
        }

        List<Map<String, Object>> sources = new ArrayList<>();
        for (SourceInfo info : SourceCatalog.all()) {
            SourceInfo.Reuse terms = reuse.apply(info.source());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("source", info.source().name());
            row.put("displayName", info.source().displayName());
            row.put("authority", info.authority());
            row.put("homepage", info.homepage().toString());
            row.put("status", terms.status().name());
            row.put("included", terms.republishable());
            row.put("loaded", loaded.contains(info.source()));
            row.put("licence", terms.licence());
            if (terms.terms() != null) {
                row.put("terms", terms.terms().toString());
            }
            row.put("attribution", terms.attribution());
            row.put("records", records.getOrDefault(info.source(), 0));
            sources.add(row);
        }

        Map<String, Object> index = new LinkedHashMap<>();
        index.put("formatVersion", FORMAT_VERSION);
        index.put("generatedAt", now.toString());
        index.put("date", LocalDate.ofInstant(now, ZoneOffset.UTC).toString());
        index.put("records", total);
        index.put("columns", Map.of("targets", TARGET_COLUMNS, "changes", CHANGE_COLUMNS));
        index.put("files", files);
        index.put("sources", sources);
        mapper.writerWithDefaultPrettyPrinter()
                .writeValue(dir.resolve("index.json").toFile(), index);
    }

    private Map<String, Object> file(String name, String format, int rows, String description)
            throws IOException {
        Path path = dir.resolve(name);
        Map<String, Object> file = new LinkedHashMap<>();
        file.put("path", name);
        file.put("format", format);
        file.put("records", rows);
        file.put("bytes", Files.size(path));
        file.put("sha256", sha256(path));
        file.put("description", description);
        return file;
    }

    @Override
    public void close() throws IOException {
        if (closed) {
            return;
        }
        closed = true;
        try (csv;
                jsonl;
                entities) {
            csv.flush();
            jsonl.flush();
            entities.flush();
        }
    }

    private static Optional<ListSource> sourceOf(ChangeLog.Entry entry) {
        try {
            return Optional.of(ListSource.valueOf(entry.source()));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private static String typeName(String code) {
        return switch (code) {
            case "I" -> "individual";
            case "E" -> "entity";
            case "V" -> "vessel";
            case "A" -> "aircraft";
            case "C" -> "company";
            default -> code.toLowerCase();
        };
    }

    private static String address(Address a) {
        if (a.fullAddress() != null && !a.fullAddress().isBlank()) {
            return a.fullAddress();
        }
        return String.join(
                ", ",
                Stream.of(a.street(), a.city(), a.stateOrProvince(), a.postalCode(), a.country())
                        .filter(p -> p != null && !p.isBlank())
                        .toList());
    }

    private static String identifier(Identifier id) {
        String text = id.type().name() + " " + id.value();
        if (id.issuingCountry() != null && !id.issuingCountry().isBlank()) {
            text += " (" + id.issuingCountry() + ")";
        }
        return text;
    }

    private static String join(Stream<String> values) {
        return String.join(
                SEPARATOR,
                values.filter(v -> v != null && !v.isBlank()).map(String::strip).toList());
    }

    /** Writes one CSV row (RFC 4180): fields with commas, quotes or line breaks are quoted. */
    static void row(Writer out, List<String> values) throws IOException {
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                out.write(',');
            }
            out.write(field(values.get(i)));
        }
        out.write("\r\n");
    }

    static String field(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        String flat = value.replaceAll("\\s*[\\r\\n]+\\s*", " ");
        if (flat.indexOf(',') < 0 && flat.indexOf('"') < 0) {
            return flat;
        }
        return '"' + flat.replace("\"", "\"\"") + '"';
    }

    private static String sha256(Path path) throws IOException {
        try (DigestInputStream in =
                new DigestInputStream(
                        Files.newInputStream(path), MessageDigest.getInstance("SHA-256"))) {
            in.transferTo(OutputStream.nullOutputStream());
            return HexFormat.of().formatHex(in.getMessageDigest().digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
