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
import dev.sieve.ingest.StableIds;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;

/**
 * Fetches the Washington State Health Care Authority (HCA) Provider Termination and Exclusion List:
 * people and businesses whose Apple Health (Medicaid) participation was terminated or who are
 * excluded, with the reason.
 *
 * <p>The workbook has title rows, then a header with name, licence number, NPI or ProviderOne
 * number, date of exclusion and action. One name cell can hold several lines: a practitioner and
 * the practices they ran ("Smith, Jay A. PT" over "Evergreen Physical Therapy"), or a business and
 * its trade names. Each line becomes its own record sharing the row's numbers and date, and the
 * remarks name the others. Lines written "Last, First" are people, without the trailing credential;
 * other lines are businesses, and "dba" text is split off as its own business. Ids are {@code
 * us-wa-med-} plus a hash of the line, date and licence. Records are tagged {@link
 * RiskTopic#DEBARMENT}.
 *
 * @see <a
 *     href="https://www.hca.wa.gov/billers-providers-partners/become-apple-health-provider/provider-termination-and-exclusion-list">Washington
 *     HCA: provider termination and exclusion list</a>
 */
public final class UsWaMedicaidTerminationsProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.hca.wa.gov/assets/billers-and-providers/termination-exclusion.xlsx";
    private static final String PROGRAM = "US-WA-MEDICAID-TERMINATION";
    private static final DataFormatter FORMAT = new DataFormatter(Locale.ROOT);
    private static final Pattern DBA = Pattern.compile("(?i)\\s*\\bdba\\b:?\\s*");
    private static final Pattern PROVIDER_ONE = Pattern.compile("(?i)^P1\\s*-\\s*(\\d+)$");
    private static final Pattern NPI = Pattern.compile("^\\d{10}$");
    private static final Set<String> CREDENTIALS =
            Set.of(
                    "MD", "DDS", "ARNP", "DO", "LMHC", "PAC", "PA-C", "DMD", "LMFT", "LD", "PSY",
                    "PT", "AAC", "DN", "PA", "PHD", "RN", "DC", "MW", "CNA", "LPN", "AUD", "ML",
                    "SUDP", "DPM", "OT", "RPH", "OD", "LM", "SW", "MHC");
    private static final Set<String> SUFFIXES = Set.of("JR", "SR", "II", "III", "IV");

    /** Creates a provider that reads the authority's workbook. */
    public UsWaMedicaidTerminationsProvider() {
        super(ListSource.US_WA_MEDICAID_TERMINATIONS, URI.create(DEFAULT_URL), "*/*");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the workbook URL
     * @param httpClient the HTTP client to use
     */
    public UsWaMedicaidTerminationsProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.US_WA_MEDICAID_TERMINATIONS,
                uri,
                "*/*",
                httpClient,
                Duration.ofSeconds(120));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<SanctionedEntity> entities = new ArrayList<>();
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(body))) {
            Sheet sheet = workbook.getSheetAt(0);
            Map<String, Integer> columns = null;
            StableIds ids = new StableIds("us-wa-med-");
            for (Row row : sheet) {
                if (columns == null) {
                    Map<String, Integer> header = header(row);
                    if (header.containsKey("name") && header.containsKey("action")) {
                        columns = header;
                    }
                    continue;
                }
                entities.addAll(toEntities(row, columns, ids));
            }
            if (columns == null) {
                throw new ListIngestionException(
                        "Washington termination workbook has no Name/Action header; the file"
                                + " changed",
                        ListSource.US_WA_MEDICAID_TERMINATIONS);
            }
        } catch (ListIngestionException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new ListIngestionException(
                    "Failed to read Washington termination workbook: " + e.getMessage(),
                    ListSource.US_WA_MEDICAID_TERMINATIONS,
                    e);
        }
        return entities;
    }

    private static List<SanctionedEntity> toEntities(
            Row row, Map<String, Integer> columns, StableIds ids) {
        String cell = raw(row, columns.get("name"));
        if (cell == null) {
            return List.of();
        }
        List<NameInfo> names = new ArrayList<>();
        for (String line : cell.split("\\R")) {
            for (String part : names(line)) {
                if (names.stream().noneMatch(n -> n.fullName().equals(part))) {
                    names.add(parse(part));
                }
            }
        }
        if (names.isEmpty()) {
            return List.of();
        }
        String licence = licence(raw(row, columns.get("license #")));
        LocalDate date = date(row, columns.get("date of exclusion"));
        String action = clean(raw(row, columns.get("action")));

        List<Identifier> identifiers = new ArrayList<>();
        if (licence != null) {
            identifiers.add(
                    new Identifier(IdentifierType.OTHER, licence, "US", "Washington licence"));
        }
        String numbers = raw(row, columns.get("npi # or p1 #"));
        if (numbers != null) {
            for (String n : numbers.split("\\R")) {
                String value = n.replace('\u00a0', ' ').strip();
                Matcher p1 = PROVIDER_ONE.matcher(value);
                if (p1.matches()) {
                    identifiers.add(
                            new Identifier(
                                    IdentifierType.OTHER,
                                    p1.group(1),
                                    "US",
                                    "Washington ProviderOne id"));
                } else if (NPI.matcher(value).matches()) {
                    identifiers.add(
                            new Identifier(
                                    IdentifierType.OTHER,
                                    value,
                                    "US",
                                    "National Provider Identifier (NPI)"));
                }
            }
        }
        List<SanctionedEntity> out = new ArrayList<>();
        for (NameInfo name : names) {
            StringBuilder remarks = new StringBuilder("Terminated or excluded by Washington HCA");
            if (date != null) {
                remarks.append(" on ").append(date);
            }
            if (action != null) {
                remarks.append("; action: ").append(action);
            }
            List<String> others =
                    names.stream()
                            .map(NameInfo::fullName)
                            .filter(n -> !n.equals(name.fullName()))
                            .toList();
            if (!others.isEmpty()) {
                remarks.append("; listed together with ").append(String.join(", ", others));
            }
            out.add(
                    new SanctionedEntity(
                            ids.next(name.fullName(), String.valueOf(date), licence),
                            name.givenName() != null ? EntityType.INDIVIDUAL : EntityType.ENTITY,
                            ListSource.US_WA_MEDICAID_TERMINATIONS,
                            name,
                            List.of(),
                            List.of(),
                            identifiers,
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of(),
                            remarks.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            PROGRAM,
                                            "Washington Apple Health terminated or excluded"
                                                    + " provider",
                                            ListSource.US_WA_MEDICAID_TERMINATIONS)),
                            date == null ? null : date.atStartOfDay(ZoneOffset.UTC).toInstant(),
                            Instant.now(),
                            Set.of(RiskTopic.DEBARMENT),
                            List.of()));
        }
        return out;
    }

    /** Splits one line of the name cell at "dba" into its names. */
    private static List<String> names(String line) {
        List<String> parts = new ArrayList<>();
        for (String part : DBA.split(line)) {
            String c = clean(part);
            if (c != null) {
                c = c.replaceAll("[/,]+$", "").strip();
                if (!c.isEmpty()) {
                    parts.add(c);
                }
            }
        }
        return parts;
    }

    /** Reads "Last, First M. CREDENTIAL" as a person and anything else as a business. */
    static NameInfo parse(String name) {
        int comma = name.indexOf(',');
        if (comma > 0
                && name.indexOf(',', comma + 1) < 0
                && !name.matches("(?i).*\\b(llc|inc)\\b.*")) {
            String family = name.substring(0, comma).strip();
            List<String> given =
                    new ArrayList<>(Arrays.asList(name.substring(comma + 1).strip().split(" ")));
            given.removeIf(String::isBlank);
            while (given.size() > 1 && isCredential(given.get(given.size() - 1))) {
                given.remove(given.size() - 1);
            }
            String suffix = null;
            if (given.size() > 1
                    && SUFFIXES.contains(
                            given.get(given.size() - 1)
                                    .toUpperCase(Locale.ROOT)
                                    .replace(".", ""))) {
                suffix = given.remove(given.size() - 1);
            }
            String givenName = String.join(" ", given);
            if (!givenName.isEmpty()) {
                return new NameInfo(
                        givenName + " " + family + (suffix == null ? "" : " " + suffix),
                        givenName,
                        family,
                        null,
                        suffix,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        ScriptType.LATIN);
            }
        }
        return new NameInfo(
                name,
                null,
                null,
                null,
                null,
                NameType.PRIMARY,
                NameStrength.STRONG,
                ScriptType.LATIN);
    }

    private static boolean isCredential(String token) {
        String t = token.toUpperCase(Locale.ROOT).replace(".", "").replaceAll("/$", "");
        return CREDENTIALS.contains(t);
    }

    private static String licence(String value) {
        String c = clean(value);
        if (c == null
                || c.equalsIgnoreCase("NA")
                || c.equalsIgnoreCase("N/A")
                || c.equalsIgnoreCase("None")
                || c.toUpperCase(Locale.ROOT).startsWith("NPI")) {
            return null;
        }
        return c;
    }

    private static String clean(String s) {
        if (s == null) {
            return null;
        }
        String c = s.replace('\u00a0', ' ').replaceAll("\\s+", " ").strip();
        return c.isEmpty() ? null : c;
    }

    private static Map<String, Integer> header(Row row) {
        Map<String, Integer> header = new HashMap<>();
        for (Cell cell : row) {
            String value = FORMAT.formatCellValue(cell).strip().toLowerCase(Locale.ROOT);
            if (!value.isEmpty()) {
                header.put(value, cell.getColumnIndex());
            }
        }
        return header;
    }

    private static String raw(Row row, Integer index) {
        if (index == null) {
            return null;
        }
        Cell cell = row.getCell(index);
        if (cell == null) {
            return null;
        }
        String value = FORMAT.formatCellValue(cell).strip();
        return value.isEmpty() ? null : value;
    }

    private static LocalDate date(Row row, Integer index) {
        if (index == null) {
            return null;
        }
        Cell cell = row.getCell(index);
        if (cell != null
                && cell.getCellType() == CellType.NUMERIC
                && DateUtil.isCellDateFormatted(cell)) {
            return cell.getLocalDateTimeCellValue().toLocalDate();
        }
        return null;
    }
}
