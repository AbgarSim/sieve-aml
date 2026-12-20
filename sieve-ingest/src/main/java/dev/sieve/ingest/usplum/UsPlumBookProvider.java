package dev.sieve.ingest.usplum;

import dev.sieve.core.ListIngestionException;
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
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Fetches the Office of Personnel Management's PLUM data (Periodically Listing Updates to
 * Management): the policy and supporting positions in the US executive branch and other federal
 * entities under 5 U.S.C. 3330f, with the people who hold them, as politically exposed persons.
 *
 * <p>OPM serves the whole data set as one CSV file: agency, organisation, position title, placement
 * (acting, performing the duties of), status (filled, vacant, historical), appointment type, term
 * expiry, level or pay, duty location, the incumbent's first and last name and unique id, pay plan,
 * tenure, and begin and vacate dates. Only filled positions with a named incumbent are kept; vacant
 * and historical rows are left out. A person holding several positions becomes one record listing
 * each of them. Ids are {@code us-plum-} plus OPM's individual unique id. Tagged {@link
 * RiskTopic#PEP}.
 *
 * @see <a href="https://www.opm.gov/about-us/open-government/plum-reporting/plum-data/">OPM: PLUM
 *     Data</a>
 */
public final class UsPlumBookProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://escs.opm.gov/escs-net/api/pbpub/download-data";
    private static final String PROGRAM = "US-PLUM";

    private static final DateTimeFormatter US_DATE = DateTimeFormatter.ofPattern("MM/dd/uuuu");

    /** Creates a provider that reads OPM's full PLUM CSV download. */
    public UsPlumBookProvider() {
        super(ListSource.US_PLUM_BOOK, URI.create(DEFAULT_URL), "text/csv");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the CSV URL
     * @param httpClient the HTTP client to use
     */
    public UsPlumBookProvider(URI uri, HttpClient httpClient) {
        super(ListSource.US_PLUM_BOOK, uri, "text/csv", httpClient, Duration.ofSeconds(120));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<List<String>> rows = CsvRows.parse(new String(body, StandardCharsets.UTF_8));
        if (rows.size() < 2) {
            throw new ListIngestionException(
                    "PLUM CSV holds no rows; the download changed", ListSource.US_PLUM_BOOK);
        }
        List<String> header =
                rows.get(0).stream()
                        .map(s -> s.replace("\uFEFF", "").strip().toLowerCase(Locale.ROOT))
                        .toList();
        int agency = header.indexOf("agency");
        int organization = header.indexOf("organization");
        int title = header.indexOf("position title");
        int placement = header.indexOf("position placement");
        int status = header.indexOf("position status");
        int appointment = header.indexOf("appointment type");
        int expiration = header.indexOf("expiration date");
        int level = header.indexOf("level, grade, or pay");
        int location = header.indexOf("duty location");
        int first = header.indexOf("first name");
        int last = header.indexOf("last name");
        int uid = header.indexOf("individual unique id");
        int payPlan = header.indexOf("pay plan");
        int begin = header.indexOf("begin date");
        if (title < 0 || status < 0 || first < 0 || last < 0 || uid < 0) {
            throw new ListIngestionException(
                    "PLUM CSV header changed: " + header, ListSource.US_PLUM_BOOK);
        }
        Map<String, Person> people = new LinkedHashMap<>();
        for (List<String> row : rows.subList(1, rows.size())) {
            if (!"filled".equalsIgnoreCase(clean(CsvRows.field(row, status)))) {
                continue;
            }
            String given = clean(CsvRows.field(row, first));
            String family = clean(CsvRows.field(row, last));
            String id = clean(CsvRows.field(row, uid));
            if (family == null || id == null) {
                continue;
            }
            Person p =
                    people.computeIfAbsent(
                            id.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", ""),
                            k -> new Person(given, family));
            LocalDate since = date(clean(CsvRows.field(row, begin)));
            p.add(
                    position(
                            clean(CsvRows.field(row, title)),
                            clean(CsvRows.field(row, organization)),
                            clean(CsvRows.field(row, agency)),
                            clean(CsvRows.field(row, placement)),
                            clean(CsvRows.field(row, appointment)),
                            clean(CsvRows.field(row, payPlan)),
                            clean(CsvRows.field(row, level)),
                            clean(CsvRows.field(row, location)),
                            since,
                            date(clean(CsvRows.field(row, expiration)))),
                    since);
        }
        List<SanctionedEntity> entities = new ArrayList<>(people.size());
        for (Map.Entry<String, Person> e : people.entrySet()) {
            entities.add(e.getValue().toEntity("us-plum-" + e.getKey()));
        }
        return entities;
    }

    private static String position(
            String title,
            String organization,
            String agency,
            String placement,
            String appointment,
            String payPlan,
            String level,
            String location,
            LocalDate since,
            LocalDate expires) {
        StringBuilder s = new StringBuilder(title == null ? "Position" : title);
        if (organization != null && !organization.equalsIgnoreCase(agency)) {
            s.append(", ").append(organization);
        }
        if (agency != null) {
            s.append(", ").append(agency);
        }
        List<String> details = new ArrayList<>();
        if (placement != null) {
            details.add("placement " + placement);
        }
        if (appointment != null) {
            details.add("appointment type " + appointment);
        }
        if (payPlan != null || level != null) {
            details.add(
                    "pay plan "
                            + (payPlan == null ? "-" : payPlan)
                            + (level == null ? "" : ", level " + level));
        }
        if (location != null) {
            details.add("duty location " + location);
        }
        if (since != null) {
            details.add("since " + since);
        }
        if (expires != null) {
            details.add("term expires " + expires);
        }
        if (!details.isEmpty()) {
            s.append(" (").append(String.join("; ", details)).append(')');
        }
        return s.toString();
    }

    private static final class Person {
        private final String given;
        private final String family;
        private final Set<String> positions = new LinkedHashSet<>();
        private LocalDate earliest;

        Person(String given, String family) {
            this.given = given;
            this.family = family;
        }

        void add(String position, LocalDate since) {
            positions.add(position);
            if (since != null && (earliest == null || since.isBefore(earliest))) {
                earliest = since;
            }
        }

        SanctionedEntity toEntity(String id) {
            String full = given == null ? family : given + " " + family;
            return new SanctionedEntity(
                    id,
                    EntityType.INDIVIDUAL,
                    ListSource.US_PLUM_BOOK,
                    new NameInfo(
                            full,
                            given,
                            family,
                            null,
                            null,
                            NameType.PRIMARY,
                            NameStrength.STRONG,
                            ScriptType.LATIN),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    String.join("\n", positions),
                    List.of(
                            new SanctionsProgram(
                                    PROGRAM,
                                    "US federal policy and supporting position (PLUM)",
                                    ListSource.US_PLUM_BOOK)),
                    earliest == null ? null : earliest.atStartOfDay(ZoneOffset.UTC).toInstant(),
                    Instant.now(),
                    Set.of(RiskTopic.PEP),
                    List.of());
        }
    }

    private static LocalDate date(String s) {
        if (s == null) {
            return null;
        }
        try {
            return LocalDate.parse(s, US_DATE);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String clean(String s) {
        if (s == null) {
            return null;
        }
        String c = s.replaceAll("\\s+", " ").strip();
        return c.chars().anyMatch(Character::isLetterOrDigit) ? c : null;
    }
}
