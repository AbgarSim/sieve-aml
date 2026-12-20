package dev.sieve.ingest.usfda;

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
import dev.sieve.ingest.HtmlTables;
import dev.sieve.ingest.StableIds;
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
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Fetches the U.S. Food and Drug Administration's Clinical Investigators - Disqualification
 * Proceedings list: clinical investigators whom the FDA has disqualified, or restricted, from
 * receiving investigational drugs, biologics, devices or animal drugs.
 *
 * <p>The FDA's data export ({@code sdExportData.cfm}, asked for as "msexcel") answers an HTML table
 * with one row per investigator: name, FDA center, city, state, status, date of status and the
 * dates of and links to the proceeding's letters, report and decision. Only rows whose status is
 * "Disqualified", "Restricted" or "Totally Restricted" are read; rows whose restrictions were
 * removed, who were reinstated or not disqualified, or who gave adequate assurances are skipped.
 * Names are written "Last, First M., MD"; the credentials are dropped and suffixes such as Jr. or
 * III move to the end. Ids are {@code us-fda-ci-} plus a hash of the name as listed and the center.
 * Records are tagged {@link RiskTopic#DEBARMENT}.
 *
 * @see <a
 *     href="https://www.accessdata.fda.gov/scripts/SDA/sdExportData.cfm?sd=clinicalinvestigatorsdisqualificationproceedings&amp;exportType=msexcel">FDA
 *     export: Clinical Investigators - Disqualification Proceedings</a>
 */
public final class UsFdaDisqualifiedInvestigatorsProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.accessdata.fda.gov/scripts/SDA/sdExportData.cfm"
                    + "?sd=clinicalinvestigatorsdisqualificationproceedings&exportType=msexcel";
    private static final String PROGRAM = "US-FDA-CI-DISQUALIFICATION";
    private static final String PROGRAM_NAME =
            "FDA clinical investigator disqualification proceedings";
    private static final Set<String> LISTED =
            Set.of("disqualified", "restricted", "totally restricted");
    private static final Set<String> CREDENTIALS =
            Set.of("MD", "DO", "PHD", "DVM", "DDS", "DMD", "RN", "NP", "PA", "PHARMD", "MPH");
    private static final Set<String> SUFFIXES = Set.of("JR", "SR", "II", "III", "IV");
    private static final Set<String> CANADIAN_PROVINCES =
            Set.of("AB", "BC", "MB", "NB", "NL", "NS", "ON", "PE", "PQ", "QC", "SK");
    private static final DateTimeFormatter US_DATE =
            DateTimeFormatter.ofPattern("M/d/yyyy", Locale.US);

    /** Creates a provider that reads the FDA data export. */
    public UsFdaDisqualifiedInvestigatorsProvider() {
        super(ListSource.US_FDA_DISQUALIFIED_INVESTIGATORS, URI.create(DEFAULT_URL), "*/*");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the export URL
     * @param httpClient the HTTP client to use
     */
    public UsFdaDisqualifiedInvestigatorsProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.US_FDA_DISQUALIFIED_INVESTIGATORS,
                uri,
                "*/*",
                httpClient,
                Duration.ofSeconds(120));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        String html = new String(body, StandardCharsets.UTF_8);
        StableIds ids = new StableIds("us-fda-ci-");
        for (List<List<String>> table : HtmlTables.tables(html)) {
            if (table.isEmpty()) {
                continue;
            }
            Map<String, Integer> columns = header(table.get(0));
            if (!columns.containsKey("name") || !columns.containsKey("status")) {
                continue;
            }
            List<SanctionedEntity> entities = new ArrayList<>();
            for (List<String> row : table.subList(1, table.size())) {
                String name = column(row, columns, "name");
                String status = column(row, columns, "status");
                if (name == null
                        || status == null
                        || !LISTED.contains(status.toLowerCase(Locale.ROOT))) {
                    continue;
                }
                entities.add(toEntity(row, columns, name, status, ids));
            }
            return entities;
        }
        throw new ListIngestionException(
                "FDA clinical investigator export has no table with Name and Status columns;"
                        + " the export changed",
                ListSource.US_FDA_DISQUALIFIED_INVESTIGATORS);
    }

    private static SanctionedEntity toEntity(
            List<String> row,
            Map<String, Integer> columns,
            String listed,
            String status,
            StableIds ids) {
        String center = column(row, columns, "center");
        String city = column(row, columns, "city");
        if (city != null && city.equalsIgnoreCase("NO DATA")) {
            city = null;
        }
        String state = column(row, columns, "state");
        LocalDate since = date(column(row, columns, "date of status"));
        List<Address> addresses = new ArrayList<>();
        if (city != null || state != null) {
            String full = city == null ? state : state == null ? city : city + ", " + state;
            String country = state != null && CANADIAN_PROVINCES.contains(state) ? "CA" : "US";
            addresses.add(new Address(null, city, state, null, country, full));
        }
        StringBuilder remarks = new StringBuilder(status).append(" clinical investigator");
        if (center != null) {
            remarks.append(" (FDA ").append(center).append(')');
        }
        if (since != null) {
            remarks.append(", status since ").append(since);
        }
        return new SanctionedEntity(
                ids.next(listed, center),
                EntityType.INDIVIDUAL,
                ListSource.US_FDA_DISQUALIFIED_INVESTIGATORS,
                person(listed),
                List.of(),
                addresses,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                remarks.toString(),
                List.of(
                        new SanctionsProgram(
                                PROGRAM,
                                PROGRAM_NAME,
                                ListSource.US_FDA_DISQUALIFIED_INVESTIGATORS)),
                since == null ? null : since.atStartOfDay(ZoneOffset.UTC).toInstant(),
                Instant.now(),
                Set.of(RiskTopic.DEBARMENT),
                List.of());
    }

    /**
     * Reads "Last, First M., MD" (also "Last, Jr., First", "Last III, First" and "Last, MD, First")
     * as given and family names, without the credentials.
     */
    static NameInfo person(String listed) {
        List<String> parts = new ArrayList<>();
        for (String p : listed.split(",")) {
            if (!p.isBlank()) {
                parts.add(p.strip());
            }
        }
        String family = parts.isEmpty() ? listed.strip() : parts.get(0);
        List<String> suffix = new ArrayList<>();
        String[] familyTokens = family.split(" ");
        if (familyTokens.length > 1 && isSuffix(familyTokens[familyTokens.length - 1])) {
            suffix.add(familyTokens[familyTokens.length - 1]);
            family = family.substring(0, family.lastIndexOf(' ')).strip();
        }
        String given = null;
        for (String p : parts.subList(Math.min(1, parts.size()), parts.size())) {
            if (isCredential(p)) {
                continue;
            }
            if (isSuffix(p)) {
                suffix.add(p);
                continue;
            }
            if (given == null) {
                List<String> tokens = new ArrayList<>(List.of(p.split(" ")));
                while (tokens.size() > 1 && isCredential(tokens.get(tokens.size() - 1))) {
                    tokens.remove(tokens.size() - 1);
                }
                given = String.join(" ", tokens);
            }
        }
        String full =
                ((given == null ? "" : given + " ")
                                + family
                                + (suffix.isEmpty() ? "" : " " + String.join(" ", suffix)))
                        .strip();
        return new NameInfo(
                full,
                given,
                family,
                null,
                suffix.isEmpty() ? null : String.join(" ", suffix),
                NameType.PRIMARY,
                NameStrength.STRONG,
                ScriptType.LATIN);
    }

    private static boolean isCredential(String token) {
        return CREDENTIALS.contains(token.replace(".", "").toUpperCase(Locale.ROOT));
    }

    private static boolean isSuffix(String token) {
        return SUFFIXES.contains(token.replace(".", "").toUpperCase(Locale.ROOT));
    }

    private static Map<String, Integer> header(List<String> row) {
        Map<String, Integer> header = new HashMap<>();
        for (int i = 0; i < row.size(); i++) {
            String value = HtmlTables.text(row.get(i)).toLowerCase(Locale.ROOT);
            if (!value.isEmpty()) {
                header.putIfAbsent(value, i);
            }
        }
        return header;
    }

    private static String column(List<String> row, Map<String, Integer> columns, String name) {
        Integer index = columns.get(name);
        if (index == null || index >= row.size()) {
            return null;
        }
        String value = HtmlTables.text(row.get(index));
        return value.isEmpty() ? null : value;
    }

    private static LocalDate date(String value) {
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(value, US_DATE);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
