package dev.sieve.ingest.idb;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.CsvRows;
import dev.sieve.ingest.StableIds;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the firms and individuals sanctioned by the Inter-American Development Bank (IDB) Group.
 *
 * <p>The IDB publishes the list as an open dataset on IDB Open Data (CC BY 4.0), as one CSV file
 * from the data portal's datastore. Besides the IDB's own sanctions, the file carries the
 * cross-debarments the IDB enforces under the 2010 Agreement for Mutual Enforcement of Debarment
 * Decisions: debarments by the World Bank Group, the Asian Development Bank, the African
 * Development Bank Group and the European Bank for Reconstruction and Development.
 *
 * <p>Every row becomes one entity tagged {@link RiskTopic#DEBARMENT}. The row's source (the IDB or
 * the bank whose debarment it enforces) is the program; the prohibited practices are the listing
 * reasons; the sanction period, the type of IDB sanction and the IDB body that imposed it go into
 * remarks. Rows whose sanction period has already ended are left out. The file's row numbers change
 * when the dataset is republished, so ids are {@code idb-} plus a hash of name, source and start
 * date.
 *
 * @see <a href="https://data.iadb.org/dataset/dataset-of-sanctioned-firms-and-individuals">IDB Open
 *     Data: Dataset of sanctioned firms and individuals</a>
 */
public final class IdbSanctionsProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://data.iadb.org/datastore/dump/cd0bd9ac-18c6-44bc-8592-9be468c2efd9?format=csv";

    /** Honorifics written before some individuals' names, such as {@code Mr.}. */
    private static final Pattern HONORIFIC =
            Pattern.compile("(?i)^(MR|MRS|MS|MISS|DR|PROF|ENG|ENGR|SR|SRA)\\.?\\s+");

    /** Words that introduce a former, other or trading name, such as {@code f/k/a}. */
    private static final String MARKER =
            "(?:(?:currently|formerly|previously|now)\\s+)?(?:f/k/a|a/k/a|a\\.k\\.a\\.?|d/b/a|aka|formerly known as|formerly"
                    + "|also known as|also know as|known as|(?:also\\s+)?doing business (?:as|under)"
                    + "|trading as|operating as)";

    /** A marker at the start of a bracketed note, such as {@code (formerly X)}. */
    private static final Pattern LEADING_MARKER = Pattern.compile("(?i)^" + MARKER + "\\s*:?\\s*");

    /** A tax or registration number in brackets, such as {@code (TIN No. 304332224)}. */
    private static final Pattern NUMBER =
            Pattern.compile("(?i)^(TIN|Reg\\.?|Registration)\\s*No\\.?\\s*:?\\s*([A-Z0-9-]+)$");

    /** A marker inside the name, such as {@code X, f/k/a Y}. */
    private static final Pattern INLINE_MARKER =
            Pattern.compile("(?i)\\s*[,;]\\s*" + MARKER + "\\s*:?\\s+");

    private static final Map<String, String> SOURCES =
            Map.of(
                    "IDB", "Inter-American Development Bank",
                    "WBG cross debarment", "World Bank Group debarment (cross-debarment)",
                    "ADB cross debarment", "Asian Development Bank debarment (cross-debarment)",
                    "AfDB cross debarment",
                            "African Development Bank Group debarment (cross-debarment)",
                    "EBRD cross debarment",
                            "European Bank for Reconstruction and Development debarment"
                                    + " (cross-debarment)");

    private final Clock clock;

    /** Creates a provider that reads the dataset from IDB Open Data. */
    public IdbSanctionsProvider() {
        super(ListSource.IDB_SANCTIONS, URI.create(DEFAULT_URL), "text/csv");
        this.clock = Clock.systemUTC();
    }

    /**
     * Creates a provider with a custom URI, HTTP client and clock (for testing).
     *
     * @param uri the CSV file to read
     * @param httpClient the HTTP client to use for requests
     * @param clock the clock that decides which sanctions have ended
     */
    public IdbSanctionsProvider(URI uri, HttpClient httpClient, Clock clock) {
        super(ListSource.IDB_SANCTIONS, uri, "text/csv", httpClient, Duration.ofSeconds(120));
        this.clock = clock;
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        List<List<String>> rows = CsvRows.parse(new String(responseBody, StandardCharsets.UTF_8));
        if (rows.isEmpty()) {
            throw new ListIngestionException(
                    "IDB sanctions file is empty", ListSource.IDB_SANCTIONS);
        }
        Map<String, Integer> columns = new HashMap<>();
        List<String> header = rows.get(0);
        for (int i = 0; i < header.size(); i++) {
            columns.put(header.get(i).strip().toLowerCase(Locale.ROOT), i);
        }
        for (String required : List.of("title", "entity", "from", "to", "source")) {
            if (!columns.containsKey(required)) {
                throw new ListIngestionException(
                        "IDB sanctions file has no '" + required + "' column; the layout changed",
                        ListSource.IDB_SANCTIONS);
            }
        }
        LocalDate today = LocalDate.now(clock);
        StableIds ids = new StableIds("idb-");
        List<SanctionedEntity> entities = new ArrayList<>();
        for (List<String> row : rows.subList(1, rows.size())) {
            SanctionedEntity entity = parseRow(new Row(row, columns), today, ids);
            if (entity != null) {
                entities.add(entity);
            }
        }
        return entities;
    }

    private static SanctionedEntity parseRow(Row row, LocalDate today, StableIds ids) {
        String title = row.get("title");
        if (title == null) {
            return null;
        }
        LocalDate from = date(row.get("from"));
        String toText = row.get("to");
        LocalDate to = date(toText);
        if (to != null && to.isBefore(today)) {
            return null;
        }
        EntityType type =
                "individual".equalsIgnoreCase(row.get("entity"))
                        ? EntityType.INDIVIDUAL
                        : EntityType.ENTITY;

        String nationality = row.get("nationality");
        String country = row.get("country");
        Set<String> places = new HashSet<>();
        for (String place : new String[] {nationality, country}) {
            if (place != null) {
                places.add(place.toLowerCase(Locale.ROOT));
            }
        }
        Names names = Names.of(title.replaceAll("\\s+", " "), places);
        String name = names.primary();
        String honorific = null;
        if (type == EntityType.INDIVIDUAL) {
            Matcher m = HONORIFIC.matcher(name);
            if (m.find() && m.end() < name.length()) {
                honorific = m.group().strip();
                name = name.substring(m.end()).strip();
            }
        }
        NameInfo primary =
                new NameInfo(
                        name,
                        null,
                        null,
                        null,
                        honorific,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        null);
        List<NameInfo> aliases = new ArrayList<>();
        for (String alias : names.others()) {
            if (type == EntityType.INDIVIDUAL) {
                Matcher m = HONORIFIC.matcher(alias);
                if (m.find() && m.end() < alias.length()) {
                    alias = alias.substring(m.end()).strip();
                }
            }
            aliases.add(alias(alias, NameStrength.STRONG));
        }
        if (type == EntityType.ENTITY) {
            for (String alias : names.shortNames()) {
                aliases.add(alias(alias, shortNameStrength(alias)));
            }
        }

        List<Address> addresses =
                country == null
                        ? List.of()
                        : List.of(new Address(null, null, null, null, country, country));
        List<String> nationalities =
                type == EntityType.INDIVIDUAL && nationality != null
                        ? List.of(nationality)
                        : List.of();

        String source = row.get("source");
        String sourceName = source == null ? null : SOURCES.getOrDefault(source, source);
        List<SanctionsProgram> programs =
                source == null
                        ? List.of()
                        : List.of(
                                new SanctionsProgram(source, sourceName, ListSource.IDB_SANCTIONS));
        List<String> practices = new ArrayList<>();
        String practice = row.get("prohibited practice");
        if (practice != null) {
            for (String part : practice.split(",")) {
                if (!part.isBlank()) {
                    practices.add(part.strip());
                }
            }
        }

        StringJoiner remarks = new StringJoiner("\n");
        if (from != null) {
            remarks.add(
                    "Sanctioned from "
                            + from
                            + (to == null
                                    ? ("ongoing".equalsIgnoreCase(toText) ? ", ongoing" : "")
                                    : " to " + to));
        }
        if (type == EntityType.ENTITY && nationality != null) {
            remarks.add("Nationality: " + nationality);
        }
        String sanction = row.get("tipo de sancion del bid");
        if (sanction != null) {
            remarks.add("IDB sanction: " + sanction);
        }
        String body = row.get("other name");
        if (body != null) {
            remarks.add("Imposed by: " + body);
        }

        return new SanctionedEntity(
                        ids.next(title, source, row.get("from")),
                        type,
                        ListSource.IDB_SANCTIONS,
                        primary,
                        aliases,
                        addresses,
                        identifiers(names.numbers(), country),
                        nationalities,
                        List.of(),
                        List.of(),
                        List.of(),
                        remarks.length() == 0 ? null : remarks.toString(),
                        programs,
                        from == null ? null : from.atStartOfDay(ZoneOffset.UTC).toInstant(),
                        Instant.now(),
                        Set.of(RiskTopic.DEBARMENT),
                        List.of())
                .withListingReasons(practices);
    }

    /** A one-word short name such as an acronym is weak; a longer or native-script one is not. */
    private static NameStrength shortNameStrength(String name) {
        boolean latin = name.codePoints().filter(Character::isLetter).allMatch(c -> c < 0x250);
        return latin && !name.contains(" ") ? NameStrength.WEAK : NameStrength.STRONG;
    }

    private static List<Identifier> identifiers(
            List<Map.Entry<IdentifierType, String>> numbers, String country) {
        List<Identifier> identifiers = new ArrayList<>();
        for (Map.Entry<IdentifierType, String> number : numbers) {
            identifiers.add(new Identifier(number.getKey(), number.getValue(), country, null));
        }
        return identifiers;
    }

    private static NameInfo alias(String name, NameStrength strength) {
        return new NameInfo(name, null, null, null, null, NameType.AKA, strength, null);
    }

    /**
     * The names written into one title: the name itself, other names introduced by words such as
     * {@code formerly} or {@code f/k/a}, and short names in brackets, such as {@code (CITECO)}.
     */
    record Names(
            String primary,
            List<String> others,
            List<String> shortNames,
            List<Map.Entry<IdentifierType, String>> numbers) {

        static Names of(String title, Set<String> ignored) {
            String rest = title.strip().replaceAll("[\\s,;(]+$", "");
            List<Map.Entry<IdentifierType, String>> numbers = new ArrayList<>();
            List<String> bracketed = new ArrayList<>();
            List<String> shortNames = new ArrayList<>();
            while (rest.endsWith(")")) {
                int open = matchingOpen(rest);
                if (open <= 0) {
                    break;
                }
                String note = unquote(rest.substring(open + 1, rest.length() - 1));
                rest = rest.substring(0, open).strip().replaceAll("[,;]$", "").strip();
                Matcher marker = LEADING_MARKER.matcher(note);
                Matcher number = NUMBER.matcher(note);
                List<String> group = new ArrayList<>();
                if (number.find()) {
                    numbers.add(
                            0,
                            Map.entry(
                                    number.group(1).equalsIgnoreCase("TIN")
                                            ? IdentifierType.TAX_ID
                                            : IdentifierType.REGISTRATION_NUMBER,
                                    number.group(2)));
                } else if (ignored.contains(note.toLowerCase(Locale.ROOT))) {
                    continue;
                } else if (marker.find()) {
                    for (String other : note.substring(marker.end()).split("(?i)\\s+or\\s+")) {
                        addName(group, unquote(other));
                    }
                    bracketed.addAll(0, group);
                } else {
                    addName(group, note);
                    shortNames.addAll(0, group);
                }
            }
            List<String> others = new ArrayList<>();
            String[] parts = INLINE_MARKER.split(rest);
            String primary = parts[0].strip();
            for (int i = 1; i < parts.length; i++) {
                addName(others, parts[i]);
            }
            if (primary.isEmpty()) {
                primary = title.strip();
            }
            for (String other : bracketed) {
                addName(others, other);
            }
            others.remove(primary);
            shortNames.remove(primary);
            shortNames.removeAll(others);
            return new Names(
                    primary, List.copyOf(others), List.copyOf(shortNames), List.copyOf(numbers));
        }

        private static int matchingOpen(String text) {
            int depth = 0;
            for (int i = text.length() - 1; i >= 0; i--) {
                char c = text.charAt(i);
                if (c == ')') {
                    depth++;
                } else if (c == '(' && --depth == 0) {
                    return i;
                }
            }
            return -1;
        }

        private static String unquote(String text) {
            return text.strip().replaceAll("^[\"'\u201c\u2018]+|[\"'\u201d\u2019]+$", "").strip();
        }

        private static void addName(List<String> names, String name) {
            String clean = name.strip().replaceAll("[,;]$", "").strip();
            if (!clean.isEmpty() && !names.contains(clean)) {
                names.add(clean);
            }
        }
    }

    private static LocalDate date(String value) {
        if (value == null || value.length() < 10) {
            return null;
        }
        try {
            return LocalDate.parse(value.substring(0, 10));
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private record Row(List<String> fields, Map<String, Integer> columns) {
        String get(String column) {
            Integer i = columns.get(column);
            if (i == null || i >= fields.size()) {
                return null;
            }
            String value = fields.get(i).strip();
            return value.isEmpty() ? null : value;
        }
    }
}
