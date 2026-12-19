package dev.sieve.ingest.afdb;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import dev.sieve.ingest.DebarmentNames;
import dev.sieve.ingest.StableIds;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the firms and individuals debarred by the African Development Bank Group (AfDB).
 *
 * <p>The AfDB publishes its list of debarred entities on its debarment and sanctions procedures
 * page, with CSV, XML and JSON exports of the same rows; this provider reads the JSON feed. Each
 * row has a type (firm or individual), name, nationality, the start and end of the debarment, its
 * basis (the AfDB's own debarment, or the World Bank, ADB, IDB or EBRD debarment the AfDB enforces
 * under the cross-debarment agreement) and a note, {@code ONGOING} or {@code INDEFINITE} for some
 * rows.
 *
 * <p>Rows whose end date has passed are left out, unless the AfDB marks them {@code ONGOING} or
 * {@code INDEFINITE}: the feed keeps the original end date of a debarment that is still in force,
 * so the note wins over the date. Other names written in brackets or after words such as {@code
 * also known as} become aliases. The feed has no row ids, so ids are {@code afdb-} plus a hash of
 * name, basis and start date.
 *
 * <p>The site refuses GitHub's cloud runners, so this list is fetched by the Blocked sources
 * workflow on the project's own runner.
 *
 * @see <a
 *     href="https://www.afdb.org/en/projects-operations/debarment-and-sanctions-procedures">AfDB
 *     debarment and sanctions procedures</a>
 */
public final class AfdbDebarredProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.afdb.org/en/debarred-entities-json-feed";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** A basis such as {@code CROSS DEBARMENT : WBG} or {@code DEBARMENT:AFDB}. */
    private static final Pattern BASIS =
            Pattern.compile("(?i)^\\s*(CROSS[\\s-]*)?DEBARMENT\\s*:\\s*([A-Z]+)\\s*$");

    private static final Map<String, String> BANKS =
            Map.of(
                    "AFDB", "African Development Bank Group",
                    "WBG", "World Bank Group",
                    "ADB", "Asian Development Bank",
                    "IDB", "Inter-American Development Bank",
                    "EBRD", "European Bank for Reconstruction and Development");

    private static final Map<String, String> ENTITIES =
            Map.of(
                    "&amp;", "&", "&quot;", "\"", "&#039;", "'", "&#39;", "'", "&lt;", "<", "&gt;",
                    ">");

    private final Clock clock;

    /** Creates a provider that reads the AfDB's JSON feed. */
    public AfdbDebarredProvider() {
        super(ListSource.AFDB_DEBARRED, URI.create(DEFAULT_URL), "application/json");
        this.clock = Clock.systemUTC();
    }

    /**
     * Creates a provider with a custom URI, HTTP client and clock (for testing).
     *
     * @param uri the JSON feed to read
     * @param httpClient the HTTP client to use for requests
     * @param clock the clock that decides which debarments have ended
     */
    public AfdbDebarredProvider(URI uri, HttpClient httpClient, Clock clock) {
        super(
                ListSource.AFDB_DEBARRED,
                uri,
                "application/json",
                httpClient,
                Duration.ofSeconds(60));
        this.clock = clock;
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        JsonNode rows;
        try {
            rows = MAPPER.readTree(responseBody);
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse AfDB debarred JSON: " + e.getMessage(),
                    ListSource.AFDB_DEBARRED,
                    e);
        }
        if (rows == null || !rows.isArray()) {
            throw new ListIngestionException(
                    "AfDB debarred feed is not a JSON array; the layout changed",
                    ListSource.AFDB_DEBARRED);
        }
        LocalDate today = LocalDate.now(clock);
        StableIds ids = new StableIds("afdb-");
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode row : rows) {
            SanctionedEntity entity = parseRow(row, today, ids);
            if (entity != null) {
                entities.add(entity);
            }
        }
        return entities;
    }

    private static SanctionedEntity parseRow(JsonNode row, LocalDate today, StableIds ids) {
        String rawName = text(row, "Name");
        if (rawName == null) {
            return null;
        }
        String note = text(row, "Notes");
        boolean ongoing = "ONGOING".equalsIgnoreCase(note);
        boolean indefinite = "INDEFINITE".equalsIgnoreCase(note);
        LocalDate from = date(text(row, "From"));
        LocalDate to = date(text(row, "To"));
        if (to != null && to.isBefore(today) && !ongoing && !indefinite) {
            return null;
        }
        boolean individual = "INDIVIDUAL".equalsIgnoreCase(text(row, "Type"));
        EntityType type = individual ? EntityType.INDIVIDUAL : EntityType.ENTITY;
        String nationality = text(row, "Nationality");
        String place = nationality == null ? "" : nationality.toLowerCase(Locale.ROOT);

        String name = rawName.replaceAll("\\s+", " ").strip();
        DebarmentNames.Parsed names =
                DebarmentNames.parse(
                        name, individual, n -> n.toLowerCase(Locale.ROOT).equals(place));
        String primaryText = names.primary() == null ? name : names.primary();
        NameInfo primary =
                new NameInfo(
                        primaryText,
                        null,
                        null,
                        null,
                        names.title(),
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        DebarmentNames.script(primaryText));
        List<NameInfo> aliases = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        seen.add(primaryText.toLowerCase(Locale.ROOT));
        for (String other : names.others()) {
            if (seen.add(other.toLowerCase(Locale.ROOT))) {
                aliases.add(DebarmentNames.alias(other));
            }
        }
        List<Identifier> identifiers = new ArrayList<>();
        for (Map.Entry<IdentifierType, String> number : names.numbers()) {
            identifiers.add(new Identifier(number.getKey(), number.getValue(), nationality, null));
        }

        String basisText = text(row, "Basis");
        List<SanctionsProgram> programs = new ArrayList<>();
        List<String> reasons = new ArrayList<>();
        if (basisText != null) {
            Matcher basis = BASIS.matcher(basisText);
            if (basis.matches()) {
                String bank = basis.group(2).toUpperCase(Locale.ROOT);
                boolean cross = basis.group(1) != null;
                String bankName = BANKS.getOrDefault(bank, bank);
                String code = (cross ? "CROSS-DEBARMENT: " : "DEBARMENT: ") + bank;
                programs.add(
                        new SanctionsProgram(
                                code,
                                bankName + " debarment" + (cross ? " (cross-debarment)" : ""),
                                ListSource.AFDB_DEBARRED));
                reasons.add(code);
            } else {
                programs.add(new SanctionsProgram(basisText, basisText, ListSource.AFDB_DEBARRED));
                reasons.add(basisText);
            }
        }

        StringJoiner remarks = new StringJoiner("\n");
        if (from != null) {
            String period = "Debarred from " + from + (to == null ? "" : " to " + to);
            if (ongoing) {
                period += ", marked ongoing";
            } else if (indefinite) {
                period += ", marked indefinite";
            }
            remarks.add(period);
        }
        if (!individual && nationality != null) {
            remarks.add("Nationality: " + nationality);
        }
        if (!name.equals(primaryText)) {
            remarks.add("Name as published: " + name);
        }

        List<Address> addresses =
                !individual && nationality != null
                        ? List.of(new Address(null, null, null, null, nationality, nationality))
                        : List.of();
        return new SanctionedEntity(
                        ids.next(rawName, basisText, text(row, "From")),
                        type,
                        ListSource.AFDB_DEBARRED,
                        primary,
                        aliases,
                        addresses,
                        identifiers,
                        individual && nationality != null ? List.of(nationality) : List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        remarks.length() == 0 ? null : remarks.toString(),
                        programs,
                        from == null ? null : from.atStartOfDay(ZoneOffset.UTC).toInstant(),
                        Instant.now(),
                        Set.of(RiskTopic.DEBARMENT),
                        List.of())
                .withListingReasons(reasons);
    }

    /** Reads a field, with the HTML entities the feed keeps (such as {@code &amp;}) decoded. */
    static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || value.isContainerNode()) {
            return null;
        }
        String s = value.asText();
        for (Map.Entry<String, String> entity : ENTITIES.entrySet()) {
            s = s.replace(entity.getKey(), entity.getValue());
        }
        s = s.strip();
        return s.isEmpty() ? null : s;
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
}
