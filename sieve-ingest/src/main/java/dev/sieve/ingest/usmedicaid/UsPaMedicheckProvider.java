package dev.sieve.ingest.usmedicaid;

import dev.sieve.core.ListIngestionException;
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
import dev.sieve.core.model.ScriptType;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.CsvRows;
import dev.sieve.ingest.StableIds;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches Pennsylvania's Medicheck list: people and businesses the Department of Human Services has
 * precluded from the Medical Assistance (Medicaid) program.
 *
 * <p>The Medicheck search page offers the whole list as one CSV file with the provider's name in
 * parts, licence number, status, begin and end dates of the preclusion, the County Assistance
 * Office, an alternative name, the business the person worked for, the NPI and the federal employer
 * number. Rows with a name in parts are people; rows with only a business name are organisations.
 * Providers the department lists as reinstated are left out; every other status is kept with its
 * dates. Ids are {@code us-pa-med-} plus a hash of the listed name and begin date. Records are
 * tagged {@link RiskTopic#DEBARMENT}.
 *
 * @see <a href="https://www.pa.gov/agencies/dhs/report-fraud/medicheck-list">Pennsylvania DHS:
 *     Medicheck list</a>
 */
public final class UsPaMedicheckProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.humanservices.dhs.pa.gov/Medchk/MedchkSearch/Medchk";
    private static final String PROGRAM = "US-PA-MEDICHECK";
    private static final Pattern DATE = Pattern.compile("(\\d{1,2})/(\\d{1,2})/(\\d{4})");

    /** Creates a provider that reads the Medicheck CSV download. */
    public UsPaMedicheckProvider() {
        super(ListSource.US_PA_MEDICHECK, URI.create(DEFAULT_URL), "*/*");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the CSV URL
     * @param httpClient the HTTP client to use
     */
    public UsPaMedicheckProvider(URI uri, HttpClient httpClient) {
        super(ListSource.US_PA_MEDICHECK, uri, "*/*", httpClient, Duration.ofSeconds(120));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<List<String>> rows = CsvRows.parse(new String(body, StandardCharsets.UTF_8));
        if (rows.size() < 2) {
            throw new ListIngestionException(
                    "Medicheck CSV holds no providers; the download changed",
                    ListSource.US_PA_MEDICHECK);
        }
        Map<String, Integer> columns = new HashMap<>();
        List<String> header = rows.get(0);
        for (int i = 0; i < header.size(); i++) {
            columns.put(header.get(i).strip().replace("\uFEFF", ""), i);
        }
        if (!columns.containsKey("ProviderName") || !columns.containsKey("NAM_LAST_PROVR")) {
            throw new ListIngestionException(
                    "Medicheck CSV header changed: " + header, ListSource.US_PA_MEDICHECK);
        }
        StableIds ids = new StableIds("us-pa-med-");
        List<SanctionedEntity> entities = new ArrayList<>();
        for (List<String> row : rows.subList(1, rows.size())) {
            SanctionedEntity e = toEntity(new Row(row, columns), ids);
            if (e != null) {
                entities.add(e);
            }
        }
        return entities;
    }

    private record Row(List<String> fields, Map<String, Integer> columns) {
        String get(String column) {
            Integer i = columns.get(column);
            return i == null ? null : CsvRows.field(fields, i);
        }
    }

    private static SanctionedEntity toEntity(Row r, StableIds ids) {
        String listed = r.get("ProviderName");
        String status = r.get("Status");
        if (listed == null || "Reinstated".equalsIgnoreCase(status)) {
            return null;
        }
        String last = r.get("NAM_LAST_PROVR");
        String first = r.get("NAM_FIRST_PROVR");
        String middle = r.get("NAM_MIDDLE_PROVR");
        String suffix = r.get("NAM_SUFFIX_PROVR");
        String business = r.get("NAM_BUSNS_MP");
        EntityType type = last != null ? EntityType.INDIVIDUAL : EntityType.ENTITY;

        NameInfo name;
        List<NameInfo> aliases = new ArrayList<>();
        if (type == EntityType.INDIVIDUAL) {
            StringJoiner full = new StringJoiner(" ");
            for (String part : new String[] {first, middle, last, suffix}) {
                if (part != null) {
                    full.add(part);
                }
            }
            name =
                    new NameInfo(
                            full.toString(),
                            first,
                            last,
                            middle,
                            null,
                            NameType.PRIMARY,
                            NameStrength.STRONG,
                            ScriptType.LATIN);
            String alt = r.get("NAM_PROVR_ALT");
            if (alt != null) {
                aliases.add(alias(turnRound(alt)));
            }
        } else {
            name = org(business != null ? business : listed);
        }

        List<Identifier> identifiers = new ArrayList<>();
        String npi = r.get("IDN_NPI");
        if (npi != null) {
            identifiers.add(
                    new Identifier(
                            IdentifierType.OTHER, npi, "US", "National Provider Identifier (NPI)"));
        }
        String fein = r.get("NBR_FEIN");
        if (fein != null) {
            identifiers.add(
                    new Identifier(
                            IdentifierType.TAX_ID,
                            fein,
                            "US",
                            "Federal Employer Identification" + " Number"));
        }
        String licence = r.get("LicenseNumber");
        if (licence != null) {
            identifiers.add(new Identifier(IdentifierType.OTHER, licence, "US", "Licence number"));
        }

        LocalDate begin = date(r.get("BeginDate"));
        LocalDate end = date(r.get("EndDate"));
        List<String> remarks = new ArrayList<>();
        StringBuilder s = new StringBuilder(status == null ? "Listed" : status);
        if (begin != null) {
            s.append(" from ").append(begin);
        }
        if (end != null) {
            s.append(" to ").append(end);
        }
        remarks.add(s.toString());
        String title = r.get("NAM_TITLE_PROVR");
        if (title != null && type == EntityType.INDIVIDUAL) {
            remarks.add("Licence or role: " + title);
        }
        if (business != null && type == EntityType.INDIVIDUAL) {
            remarks.add("Business: " + business);
        }
        String office = r.get("CAO");
        if (office != null) {
            remarks.add("County Assistance Office: " + office);
        }

        return new SanctionedEntity(
                ids.next(listed, r.get("BeginDate")),
                type,
                ListSource.US_PA_MEDICHECK,
                name,
                aliases,
                List.of(),
                identifiers,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                String.join("\n", remarks),
                List.of(
                        new SanctionsProgram(
                                PROGRAM,
                                "Pennsylvania Medical Assistance program preclusion",
                                ListSource.US_PA_MEDICHECK)),
                begin == null ? null : begin.atStartOfDay(ZoneOffset.UTC).toInstant(),
                Instant.now(),
                Set.of(RiskTopic.DEBARMENT),
                List.of());
    }

    /** Turns "Last, First Middle" into "First Middle Last"; other text is kept as it is. */
    static String turnRound(String name) {
        int comma = name.indexOf(',');
        if (comma < 0 || name.indexOf(',', comma + 1) >= 0) {
            return name.strip();
        }
        return (name.substring(comma + 1).strip() + " " + name.substring(0, comma).strip()).strip();
    }

    private static NameInfo alias(String full) {
        return new NameInfo(
                full, null, null, null, null, NameType.AKA, NameStrength.STRONG, ScriptType.LATIN);
    }

    private static NameInfo org(String full) {
        return new NameInfo(
                full,
                null,
                null,
                null,
                null,
                NameType.PRIMARY,
                NameStrength.STRONG,
                ScriptType.LATIN);
    }

    private static LocalDate date(String value) {
        if (value == null) {
            return null;
        }
        Matcher m = DATE.matcher(value);
        if (!m.find()) {
            return null;
        }
        try {
            return LocalDate.of(
                    Integer.parseInt(m.group(3)),
                    Integer.parseInt(m.group(1)),
                    Integer.parseInt(m.group(2)));
        } catch (DateTimeException e) {
            return null;
        }
    }
}
