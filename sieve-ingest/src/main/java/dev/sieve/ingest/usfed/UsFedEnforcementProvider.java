package dev.sieve.ingest.usfed;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.core.model.ScriptType;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.CsvRows;
import dev.sieve.ingest.StableIds;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Fetches the enforcement actions of the U.S. Federal Reserve Board against banking organisations
 * and the people affiliated with them.
 *
 * <p>The Board publishes every action it lists on its enforcement page as one CSV file: effective
 * and termination dates, the person and their affiliation or the banking organisations, the action
 * and a link to the press release, order or letter. A row against several organisations names them
 * in one field, separated by semicolons and written "Name, City, State"; each becomes a record of
 * its own. The actions of one subject become one record: a person is keyed by name and affiliation,
 * an organisation by name. Each action goes into the remarks with its dates and link. Terminated
 * actions are kept, as the Board keeps them, and say so. Ids are {@code us-frb-} plus a hash of the
 * subject key. Records are tagged {@link RiskTopic#REGULATORY}.
 *
 * @see <a href="https://www.federalreserve.gov/supervisionreg/enforcementactions.htm">Federal
 *     Reserve: enforcement actions</a>
 */
public final class UsFedEnforcementProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.federalreserve.gov/supervisionreg/files/enforcementactions.csv";
    private static final String SITE = "https://www.federalreserve.gov";
    private static final String PROGRAM = "US-FRB-ENFORCEMENT";

    /** Creates a provider that reads the Board's CSV file. */
    public UsFedEnforcementProvider() {
        super(ListSource.US_FED_ENFORCEMENT, URI.create(DEFAULT_URL), "text/csv");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the CSV URL
     * @param httpClient the HTTP client to use
     */
    public UsFedEnforcementProvider(URI uri, HttpClient httpClient) {
        super(ListSource.US_FED_ENFORCEMENT, uri, "text/csv", httpClient, Duration.ofSeconds(120));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<List<String>> rows = CsvRows.parse(new String(body, StandardCharsets.UTF_8));
        if (rows.size() < 2) {
            throw new ListIngestionException(
                    "Federal Reserve enforcement CSV holds no actions; the file changed",
                    ListSource.US_FED_ENFORCEMENT);
        }
        Columns c = Columns.of(rows.get(0));
        Map<String, Subject> subjects = new LinkedHashMap<>();
        for (List<String> row : rows.subList(1, rows.size())) {
            String individual = CsvRows.field(row, c.individual);
            Action action =
                    new Action(
                            date(CsvRows.field(row, c.effective)),
                            date(CsvRows.field(row, c.termination)),
                            CsvRows.field(row, c.action),
                            link(CsvRows.field(row, c.url)),
                            CsvRows.field(row, c.note));
            if (individual != null) {
                String affiliation = CsvRows.field(row, c.affiliation);
                String key = "person|" + individual + "|" + nullToEmpty(affiliation);
                subjects.computeIfAbsent(
                                key.toLowerCase(Locale.ROOT),
                                k -> new Subject(EntityType.INDIVIDUAL, individual, null))
                        .add(action, affiliation);
                continue;
            }
            String orgs = CsvRows.field(row, c.organisation);
            if (orgs == null) {
                continue;
            }
            for (String[] org : organisations(orgs)) {
                String key = "org|" + org[0];
                subjects.computeIfAbsent(
                                key.toLowerCase(Locale.ROOT),
                                k -> new Subject(EntityType.ENTITY, org[0], org[1]))
                        .add(action, orgs.contains(";") ? orgs : null);
            }
        }
        StableIds ids = new StableIds("us-frb-");
        List<SanctionedEntity> entities = new ArrayList<>(subjects.size());
        for (Map.Entry<String, Subject> e : subjects.entrySet()) {
            entities.add(e.getValue().toEntity(ids.next(e.getKey())));
        }
        return entities;
    }

    /**
     * Splits the banking-organisation field into names and places. Organisations are separated by
     * semicolons, the last one often after "and"; each is "Name, City, State" when it has a place.
     */
    static List<String[]> organisations(String field) {
        List<String[]> out = new ArrayList<>();
        for (String part : field.split("\\s*;\\s*")) {
            String p = part.replaceFirst("(?i)^and\\s+", "").replaceAll("\\s+", " ").strip();
            if (p.isEmpty()) {
                continue;
            }
            String[] pieces = p.split("\\s*,\\s*");
            if (pieces.length >= 3) {
                String name = String.join(", ", List.of(pieces).subList(0, pieces.length - 2));
                String place = pieces[pieces.length - 2] + ", " + pieces[pieces.length - 1];
                out.add(new String[] {name, place});
            } else {
                out.add(new String[] {p, null});
            }
        }
        return out;
    }

    private record Columns(
            int effective,
            int termination,
            int individual,
            int affiliation,
            int organisation,
            int action,
            int url,
            int note) {

        static Columns of(List<String> header) throws ListIngestionException {
            List<String> h = header.stream().map(s -> s.strip().replace("\uFEFF", "")).toList();
            Columns c =
                    new Columns(
                            h.indexOf("Effective Date"),
                            h.indexOf("Termination Date"),
                            h.indexOf("Individual"),
                            h.indexOf("Individual Affiliation"),
                            h.indexOf("Banking Organization"),
                            h.indexOf("Action"),
                            h.indexOf("URL"),
                            h.indexOf("Note"));
            if (c.individual < 0 || c.organisation < 0 || c.action < 0 || c.effective < 0) {
                throw new ListIngestionException(
                        "Federal Reserve enforcement CSV header changed: " + h,
                        ListSource.US_FED_ENFORCEMENT);
            }
            return c;
        }
    }

    private record Action(
            LocalDate effective, LocalDate terminated, String action, String link, String note) {}

    private record Entry(Action action, String context) {}

    private static final class Subject {
        private final EntityType type;
        private final String name;
        private final String place;
        private final List<Entry> entries = new ArrayList<>();

        Subject(EntityType type, String name, String place) {
            this.type = type;
            this.name = name;
            this.place = place;
        }

        void add(Action action, String context) {
            entries.add(new Entry(action, context));
        }

        SanctionedEntity toEntity(String id) {
            List<Entry> sorted = new ArrayList<>(entries);
            sorted.sort(
                    Comparator.comparing(
                            (Entry e) -> e.action().effective(),
                            Comparator.nullsLast(Comparator.reverseOrder())));
            List<String> remarks = new ArrayList<>();
            for (Entry e : sorted) {
                Action a = e.action();
                StringBuilder s = new StringBuilder();
                s.append(a.effective() == null ? "Undated" : a.effective().toString())
                        .append(": ")
                        .append(a.action() == null ? "Enforcement action" : a.action());
                if (e.context() != null) {
                    s.append(type == EntityType.INDIVIDUAL ? " (" : " (with ")
                            .append(e.context())
                            .append(')');
                }
                if (a.terminated() != null) {
                    s.append(", terminated ").append(a.terminated());
                }
                if (a.note() != null) {
                    s.append(". ").append(a.note());
                }
                if (a.link() != null) {
                    s.append(". ").append(a.link());
                }
                remarks.add(s.toString());
            }
            LocalDate earliest =
                    entries.stream()
                            .map(e -> e.action().effective())
                            .filter(d -> d != null)
                            .min(Comparator.naturalOrder())
                            .orElse(null);
            List<Address> addresses = new ArrayList<>();
            if (place != null) {
                String[] p = place.split(",\\s*", 2);
                addresses.add(
                        new Address(null, p[0], p.length > 1 ? p[1] : null, null, null, place));
            }
            return new SanctionedEntity(
                    id,
                    type,
                    ListSource.US_FED_ENFORCEMENT,
                    new NameInfo(
                            name,
                            null,
                            null,
                            null,
                            null,
                            NameType.PRIMARY,
                            NameStrength.STRONG,
                            ScriptType.LATIN),
                    List.of(),
                    addresses,
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    String.join("\n", remarks),
                    List.of(
                            new SanctionsProgram(
                                    PROGRAM,
                                    "Federal Reserve Board enforcement actions",
                                    ListSource.US_FED_ENFORCEMENT)),
                    earliest == null ? null : earliest.atStartOfDay(ZoneOffset.UTC).toInstant(),
                    Instant.now(),
                    Set.of(RiskTopic.REGULATORY),
                    List.of());
        }
    }

    private static String link(String url) {
        if (url == null || !url.contains("/")) {
            return null;
        }
        return url.startsWith("/") ? SITE + url : url;
    }

    private static LocalDate date(String value) {
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(value.strip());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }
}
