package dev.sieve.ingest.ussam;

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
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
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
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Fetches the public exclusions extract of the U.S. System for Award Management (SAM.gov).
 *
 * <p>SAM.gov lists the people, companies and vessels that federal agencies have suspended, debarred
 * or otherwise excluded from federal contracts, grants and other federal assistance. The General
 * Services Administration publishes the whole list every day as a zipped CSV file, the public V2
 * extract, which needs no API key. The file list is read first and the newest extract is
 * downloaded.
 *
 * <p>Each row becomes one entity with id {@code sam-} followed by its SAM number. Individuals,
 * firms, vessels and special entity designations are typed accordingly. The unique entity id (UEI),
 * CAGE code and NPI become identifiers, the excluding agency and exclusion type the program, and
 * the active date the listing date. Rows whose termination date has passed are left out. Every
 * entry is tagged {@link RiskTopic#DEBARMENT}.
 *
 * <p>The CSV is about 80 MB, so it is read as a stream rather than held as text.
 *
 * @see <a href="https://sam.gov/data-services/Exclusions/Public%20V2?privacy=Public">SAM.gov
 *     exclusions extracts</a>
 */
public final class SamExclusionsProvider extends AbstractListProvider {

    /** The SAM.gov file extract service. */
    public static final String DEFAULT_URL = "https://sam.gov/api/prod/fileextractservices/v1/api";

    private static final String DOMAIN = "Exclusions/Public V2";
    private static final Pattern KEY = Pattern.compile("\"key\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern EXTRACT_NUMBER = Pattern.compile("_(\\d+)\\.zip$");

    private final Clock clock;

    /** Creates a provider that reads SAM.gov. */
    public SamExclusionsProvider() {
        super(ListSource.US_SAM_EXCLUSIONS, URI.create(DEFAULT_URL), "*/*");
        this.clock = Clock.systemUTC();
    }

    /**
     * Creates a provider with a custom service URI, HTTP client and clock (for testing).
     *
     * @param serviceUri the file extract service base
     * @param httpClient the HTTP client to use for requests
     * @param clock the clock that gives today's date
     */
    public SamExclusionsProvider(URI serviceUri, HttpClient httpClient, Clock clock) {
        super(ListSource.US_SAM_EXCLUSIONS, serviceUri, "*/*", httpClient, Duration.ofSeconds(180));
        this.clock = clock;
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        URI list =
                URI.create(
                        sourceUri()
                                + "/listfiles?random="
                                + clock.millis()
                                + "&domain="
                                + encode(DOMAIN)
                                + "&privacy=Public");
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(list)
                                .timeout(Duration.ofSeconds(60))
                                .header("Accept", "*/*")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("SAM.gov file list answered HTTP " + response.statusCode());
        }
        String key = newestExtract(response.body());
        if (key == null) {
            throw new IOException("No exclusions extract in the SAM.gov file list");
        }
        // The key's slashes stay as path separators; SAM.gov answers 400 when they are escaped.
        StringBuilder path = new StringBuilder();
        for (String segment : key.split("/")) {
            path.append('/').append(encode(segment));
        }
        URI file = URI.create(sourceUri() + "/download" + path + "?privacy=Public");
        log.info("SAM.gov exclusions extract [key={}]", key);
        return builder.uri(file).GET().build();
    }

    /**
     * Picks the newest public V2 extract in a SAM.gov file list.
     *
     * @param json the file list answer
     * @return the file key, or {@code null} when there is none
     */
    static String newestExtract(String json) {
        String best = null;
        long bestNumber = -1;
        Matcher m = KEY.matcher(json);
        while (m.find()) {
            String key = m.group(1);
            Matcher n = EXTRACT_NUMBER.matcher(key.toLowerCase(Locale.ROOT));
            if (!key.contains("Exclusions_Public_Extract_V2") || !n.find()) {
                continue;
            }
            long number = Long.parseLong(n.group(1));
            if (number > bestNumber) {
                bestNumber = number;
                best = key;
            }
        }
        return best;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(responseBody))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.getName().toLowerCase(Locale.ROOT).endsWith(".csv")) {
                    return parseCsv(zip, LocalDate.now(clock));
                }
            }
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to read the SAM.gov extract: " + e.getMessage(),
                    ListSource.US_SAM_EXCLUSIONS,
                    e);
        }
        throw new ListIngestionException(
                "No CSV in the SAM.gov extract", ListSource.US_SAM_EXCLUSIONS);
    }

    /**
     * Reads the exclusions CSV.
     *
     * @param csv the CSV stream, UTF-8
     * @param today the day against which termination dates are checked
     * @return one entity per exclusion in force
     * @throws IOException if the stream cannot be read
     * @throws ListIngestionException if the header is not the expected one
     */
    static List<SanctionedEntity> parseCsv(InputStream csv, LocalDate today)
            throws IOException, ListIngestionException {
        CsvReader reader =
                new CsvReader(
                        new BufferedReader(
                                new InputStreamReader(csv, StandardCharsets.UTF_8), 1 << 16));
        List<String> header = reader.next();
        if (header == null) {
            throw new ListIngestionException(
                    "The SAM.gov extract is empty", ListSource.US_SAM_EXCLUSIONS);
        }
        Map<String, Integer> columns = new HashMap<>();
        for (int i = 0; i < header.size(); i++) {
            columns.putIfAbsent(header.get(i).replace("\uFEFF", "").strip(), i);
        }
        for (String required : List.of("Classification", "Name", "SAM Number")) {
            if (!columns.containsKey(required)) {
                throw new ListIngestionException(
                        "Unexpected SAM.gov header, no column " + required,
                        ListSource.US_SAM_EXCLUSIONS);
            }
        }
        Instant now = Instant.now();
        List<SanctionedEntity> entities = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        List<String> cells;
        while ((cells = reader.next()) != null) {
            Row r = new Row(cells, columns);
            SanctionedEntity entity = toEntity(r, today, ids, now);
            if (entity != null) {
                entities.add(entity);
            }
        }
        return entities;
    }

    private static SanctionedEntity toEntity(Row r, LocalDate today, Set<String> ids, Instant now) {
        LocalDate end = date(r.get("Termination Date"));
        if (end != null && end.isBefore(today)) {
            return null;
        }
        String status = r.get("Record Status");
        if (status != null && !status.equalsIgnoreCase("Active")) {
            return null;
        }
        String samNumber = r.get("SAM Number");
        if (samNumber == null || !ids.add(samNumber)) {
            return null;
        }
        EntityType type = type(r.get("Classification"));
        NameInfo name = name(r, type);
        if (name == null) {
            return null;
        }

        List<Address> addresses = new ArrayList<>();
        StringJoiner street = new StringJoiner(", ");
        for (String label : List.of("Address 1", "Address 2", "Address 3", "Address 4")) {
            String part = r.get(label);
            if (part != null) {
                street.add(part);
            }
        }
        String city = r.get("City");
        String state = r.get("State / Province");
        String zip = r.get("Zip Code");
        String country = r.get("Country");
        if (street.length() > 0 || city != null || state != null || country != null) {
            StringJoiner full = new StringJoiner(", ");
            for (String part :
                    new String[] {
                        street.length() == 0 ? null : street.toString(), city, state, zip, country
                    }) {
                if (part != null) {
                    full.add(part);
                }
            }
            addresses.add(
                    new Address(
                            street.length() == 0 ? null : street.toString(),
                            city,
                            state,
                            zip,
                            country,
                            full.toString()));
        }

        List<Identifier> identifiers = new ArrayList<>();
        String uei = r.get("Unique Entity ID");
        if (uei != null) {
            identifiers.add(
                    new Identifier(
                            IdentifierType.REGISTRATION_NUMBER, uei, "US", "SAM Unique Entity ID"));
        }
        String cage = r.get("CAGE");
        if (cage != null) {
            identifiers.add(new Identifier(IdentifierType.OTHER, cage, "US", "CAGE code"));
        }
        String npi = r.get("NPI");
        if (npi != null && !npi.chars().allMatch(c -> c == '0')) {
            identifiers.add(
                    new Identifier(
                            IdentifierType.OTHER, npi, "US", "National Provider Identifier (NPI)"));
        }

        String agency = r.get("Excluding Agency");
        String exclusionType = r.get("Exclusion Type");
        String program = r.get("Exclusion Program");
        String description =
                (exclusionType == null ? "Exclusion" : exclusionType)
                        + (agency == null ? "" : " (" + agency + ")");
        List<SanctionsProgram> programs =
                List.of(
                        new SanctionsProgram(
                                program == null ? "SAM" : "SAM " + program,
                                description,
                                ListSource.US_SAM_EXCLUSIONS));

        LocalDate active = date(r.get("Active Date"));
        StringJoiner remarks = new StringJoiner("\n");
        remarks.add(
                "Excluded"
                        + (agency == null ? "" : " by " + agency)
                        + (active == null ? "" : " from " + active)
                        + (end == null ? " indefinitely" : " to " + end));
        String ctCode = r.get("CT Code");
        if (ctCode != null) {
            remarks.add("Cause and treatment code: " + ctCode);
        }
        String crossReference = r.get("Cross-Reference");
        if (crossReference != null) {
            remarks.add("Cross-reference: " + crossReference);
        }
        String comments = r.get("Additional Comments");
        if (comments != null) {
            remarks.add(comments);
        }

        return new SanctionedEntity(
                "sam-" + samNumber.toLowerCase(Locale.ROOT),
                type,
                ListSource.US_SAM_EXCLUSIONS,
                name,
                List.of(),
                addresses,
                identifiers,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                remarks.toString(),
                programs,
                active == null ? null : active.atStartOfDay(ZoneOffset.UTC).toInstant(),
                now,
                Set.of(RiskTopic.DEBARMENT),
                List.of());
    }

    private static EntityType type(String classification) {
        if (classification == null) {
            return EntityType.ENTITY;
        }
        return switch (classification.strip().toLowerCase(Locale.ROOT)) {
            case "individual" -> EntityType.INDIVIDUAL;
            case "firm" -> EntityType.COMPANY;
            case "vessel" -> EntityType.VESSEL;
            default -> EntityType.ENTITY;
        };
    }

    private static NameInfo name(Row r, EntityType type) {
        String first = r.get("First");
        String middle = r.get("Middle");
        String last = r.get("Last");
        String suffix = r.get("Suffix");
        String full = r.get("Name");
        if (type == EntityType.INDIVIDUAL && (first != null || last != null)) {
            StringJoiner joiner = new StringJoiner(" ");
            for (String part : new String[] {first, middle, last, suffix}) {
                if (part != null) {
                    joiner.add(part);
                }
            }
            return new NameInfo(
                    joiner.toString(),
                    first,
                    last,
                    middle,
                    r.get("Prefix"),
                    NameType.PRIMARY,
                    NameStrength.STRONG,
                    null);
        }
        if (full == null) {
            return null;
        }
        return new NameInfo(
                full, null, null, null, null, NameType.PRIMARY, NameStrength.STRONG, null);
    }

    static LocalDate date(String value) {
        if (value == null) {
            return null;
        }
        String v = value.strip();
        try {
            if (v.matches("\\d{4}-\\d{2}-\\d{2}.*")) {
                return LocalDate.parse(v.substring(0, 10));
            }
            if (v.matches("\\d{2}/\\d{2}/\\d{4}")) {
                return LocalDate.of(
                        Integer.parseInt(v.substring(6)),
                        Integer.parseInt(v.substring(0, 2)),
                        Integer.parseInt(v.substring(3, 5)));
            }
        } catch (DateTimeException e) {
            return null;
        }
        return null;
    }

    /** One CSV row read by header label. */
    private record Row(List<String> cells, Map<String, Integer> columns) {
        String get(String label) {
            Integer i = columns.get(label);
            if (i == null || i >= cells.size()) {
                return null;
            }
            String v = cells.get(i).strip();
            return v.isEmpty() ? null : v;
        }
    }

    /** Reads comma-separated rows with double-quoted fields one at a time. */
    static final class CsvReader {
        private final Reader in;

        CsvReader(Reader in) {
            this.in = in;
        }

        /**
         * Reads the next row.
         *
         * @return the row's fields, or {@code null} at the end of the input
         * @throws IOException if the input cannot be read
         */
        List<String> next() throws IOException {
            List<String> row = new ArrayList<>();
            StringBuilder field = new StringBuilder();
            boolean quoted = false;
            boolean any = false;
            int c;
            while ((c = in.read()) != -1) {
                any = true;
                if (quoted) {
                    if (c == '"') {
                        in.mark(1);
                        int d = in.read();
                        if (d == '"') {
                            field.append('"');
                        } else {
                            quoted = false;
                            if (d != -1) {
                                in.reset();
                            }
                        }
                    } else {
                        field.append((char) c);
                    }
                } else if (c == '"') {
                    quoted = true;
                } else if (c == ',') {
                    row.add(field.toString());
                    field.setLength(0);
                } else if (c == '\n') {
                    row.add(field.toString());
                    return row;
                } else if (c != '\r') {
                    field.append((char) c);
                }
            }
            if (!any) {
                return null;
            }
            row.add(field.toString());
            return row;
        }
    }
}
