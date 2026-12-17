package dev.sieve.ingest.privacy;

import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.Relation;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Records removed at the request of the person they describe (roadmap 4.6).
 *
 * <p>A politically exposed person or a relative or close associate who is not otherwise listed may
 * ask to be removed. The removal is applied to every fetch of the list, so the record leaves the
 * screening index, the published snapshot, the bulk downloads and the MCP server with the next
 * refresh, and stays out when the source still holds it. Only records whose topics are {@link
 * RiskTopic#PEP} or {@link RiskTopic#RCA} and nothing else can be removed; an official sanctions,
 * wanted, debarment, export-control or crime listing is kept and a warning is logged, since
 * screening against it is a legal duty.
 *
 * <p>Removing a person also removes what other records say about them: relations to them, the
 * programs and remark lines that name them, and a relative whose only link was to them.
 *
 * <p>The list ships in {@code dev/sieve/ingest/privacy/removals.tsv}. It holds ids, never names.
 */
public final class Removals {

    private static final Logger log = LoggerFactory.getLogger(Removals.class);
    private static final String RESOURCE = "/dev/sieve/ingest/privacy/removals.tsv";
    private static final Set<RiskTopic> REMOVABLE = EnumSet.of(RiskTopic.PEP, RiskTopic.RCA);
    private static final Set<String> GROUNDS =
            Set.of("erasure", "objection", "inaccurate", "no-longer-pep");

    private static volatile Removals standard;

    private final Map<ListSource, Map<String, Entry>> bySource;

    /**
     * One removed record.
     *
     * @param source the list
     * @param id the record's id on that list
     * @param removed when it was removed
     * @param ground {@code erasure}, {@code objection}, {@code inaccurate} or {@code no-longer-pep}
     */
    public record Entry(ListSource source, String id, LocalDate removed, String ground) {}

    private Removals(List<Entry> entries) {
        Map<ListSource, Map<String, Entry>> map = new EnumMap<>(ListSource.class);
        for (Entry e : entries) {
            map.computeIfAbsent(e.source(), s -> new HashMap<>()).put(e.id(), e);
        }
        this.bySource = map;
    }

    /**
     * No removals.
     *
     * @return an empty set
     */
    public static Removals none() {
        return new Removals(List.of());
    }

    /**
     * The removals Sieve ships.
     *
     * @return the shipped removals
     */
    public static Removals standard() {
        Removals r = standard;
        if (r == null) {
            try (InputStream in = Removals.class.getResourceAsStream(RESOURCE)) {
                r = in == null ? none() : parse(new InputStreamReader(in, StandardCharsets.UTF_8));
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot read " + RESOURCE, e);
            }
            standard = r;
        }
        return r;
    }

    /**
     * Reads removals from a file in the shipped format.
     *
     * @param file the file
     * @return the removals
     * @throws IOException if it cannot be read
     */
    public static Removals load(Path file) throws IOException {
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return parse(reader);
        }
    }

    /**
     * Parses removals: one record per line, {@code list<TAB>id<TAB>date<TAB>ground}; lines starting
     * with {@code #} and blank lines are skipped.
     *
     * @param reader the text
     * @return the removals
     * @throws IOException if it cannot be read
     * @throws IllegalArgumentException if a line is malformed
     */
    public static Removals parse(Reader reader) throws IOException {
        List<Entry> entries = new ArrayList<>();
        BufferedReader lines = new BufferedReader(reader);
        String line;
        int number = 0;
        while ((line = lines.readLine()) != null) {
            number++;
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            String[] f = line.split("\t", -1);
            if (f.length != 4) {
                throw new IllegalArgumentException(
                        "Removal line " + number + " needs 4 tab-separated fields");
            }
            String ground = f[3].strip();
            if (!GROUNDS.contains(ground)) {
                throw new IllegalArgumentException(
                        "Removal line " + number + " has unknown ground: " + ground);
            }
            entries.add(
                    new Entry(
                            ListSource.fromString(f[0].strip()),
                            f[1].strip(),
                            LocalDate.parse(f[2].strip()),
                            ground));
        }
        return new Removals(entries);
    }

    /**
     * These removals together with others, such as a deployment's own.
     *
     * @param other the other removals
     * @return both
     */
    public Removals plus(Removals other) {
        List<Entry> all = new ArrayList<>();
        bySource.values().forEach(m -> all.addAll(m.values()));
        other.bySource.values().forEach(m -> all.addAll(m.values()));
        return new Removals(all);
    }

    /**
     * Number of removed records.
     *
     * @return the count
     */
    public int size() {
        return bySource.values().stream().mapToInt(Map::size).sum();
    }

    /**
     * Whether a removal names this record, for sources that keep entries other than records, such
     * as the owners the UK company register names.
     *
     * @param source the list
     * @param id the entry's id
     * @return {@code true} when a removal names it
     */
    public boolean removed(ListSource source, String id) {
        Map<String, Entry> entries = bySource.get(source);
        return entries != null && entries.containsKey(id);
    }

    /**
     * Applies the removals to one fetch of a list.
     *
     * @param source the list
     * @param fetched the records the source returned
     * @return the records to load
     */
    public List<SanctionedEntity> apply(ListSource source, List<SanctionedEntity> fetched) {
        Map<String, Entry> entries = bySource.get(source);
        if (entries == null || entries.isEmpty()) {
            return fetched;
        }
        Map<String, String> removedNames = new HashMap<>();
        List<SanctionedEntity> kept = new ArrayList<>(fetched.size());
        for (SanctionedEntity e : fetched) {
            if (!entries.containsKey(e.id())) {
                kept.add(e);
            } else if (removable(e)) {
                removedNames.put(e.id(), e.primaryName().fullName());
            } else {
                log.warn(
                        "Removal request not applied: the record is an official listing"
                                + " [source={}, id={}]",
                        source,
                        e.id());
                kept.add(e);
            }
        }
        if (removedNames.isEmpty()) {
            return fetched;
        }
        List<SanctionedEntity> result = new ArrayList<>(kept.size());
        int dropped = 0;
        for (SanctionedEntity e : kept) {
            SanctionedEntity cleaned = withoutLinksTo(e, removedNames);
            if (cleaned == null) {
                dropped++;
            } else {
                result.add(cleaned);
            }
        }
        log.info(
                "Removals applied [source={}, removed={}, relativesDropped={}]",
                source,
                removedNames.size(),
                dropped);
        return result;
    }

    private static boolean removable(SanctionedEntity e) {
        return !e.topics().isEmpty() && REMOVABLE.containsAll(e.topics());
    }

    /**
     * The record without anything that names a removed person, or {@code null} when it was only
     * listed as their relative or associate.
     */
    private static SanctionedEntity withoutLinksTo(
            SanctionedEntity e, Map<String, String> removed) {
        Set<String> targets = new HashSet<>();
        List<Relation> relations = new ArrayList<>();
        for (Relation r : e.relations()) {
            String target = r.targetId();
            if (target != null && removed.containsKey(target)) {
                targets.add(target);
            } else {
                relations.add(r);
            }
        }
        if (targets.isEmpty()) {
            return e;
        }
        boolean stillRca =
                relations.stream()
                        .anyMatch(r -> r.targetId() != null && !removed.containsKey(r.targetId()));
        Set<RiskTopic> topics = EnumSet.noneOf(RiskTopic.class);
        topics.addAll(e.topics());
        if (!stillRca) {
            topics.remove(RiskTopic.RCA);
        }
        if (topics.isEmpty()) {
            return null;
        }
        List<String> names = targets.stream().map(removed::get).toList();
        List<SanctionsProgram> programs = new ArrayList<>();
        for (SanctionsProgram p : e.programs()) {
            if (!mentions(p.code(), names, targets) && !mentions(p.name(), names, targets)) {
                programs.add(p);
            }
        }
        String remarks = e.remarks();
        if (remarks != null) {
            List<String> lines = new ArrayList<>();
            for (String l : remarks.split("\n", -1)) {
                if (!mentions(l, names, targets)) {
                    lines.add(l);
                }
            }
            remarks = String.join("\n", lines);
        }
        return new SanctionedEntity(
                e.id(),
                e.entityType(),
                e.listSource(),
                e.primaryName(),
                e.aliases(),
                e.addresses(),
                e.identifiers(),
                e.nationalities(),
                e.citizenships(),
                e.datesOfBirth(),
                e.placesOfBirth(),
                e.gender(),
                e.deceased(),
                remarks,
                e.listingReasons(),
                e.vessel(),
                programs,
                e.listedDate(),
                e.lastUpdated(),
                topics,
                relations,
                e.provenance(),
                e.images(),
                e.links());
    }

    private static boolean mentions(String text, List<String> names, Set<String> ids) {
        if (text == null) {
            return false;
        }
        for (String n : names) {
            if (n != null && !n.isBlank() && text.contains(n)) {
                return true;
            }
        }
        for (String id : ids) {
            String bare = id.startsWith("wd-") ? id.substring(3) : id;
            if (text.contains(id)
                    || text.matches("(?s).*\\b" + java.util.regex.Pattern.quote(bare) + "\\b.*")) {
                return true;
            }
        }
        return false;
    }
}
