package dev.sieve.ingest.usmedicaid;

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
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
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
 * Fetches the North Dakota Provider Exclusion List: people and businesses North Dakota Health and
 * Human Services has excluded from its Medicaid program, including Qualified Service Providers.
 *
 * <p>The department publishes one workbook at a fixed address. Its first row is a title with the
 * date of the list, its second the header: provider name, street address, city, state, ZIP, NPI,
 * licence number, provider type, exclusion date and reason. The list writes "N/A" for missing
 * values. Names written "Last, First" without a company word are people; former or other surnames
 * in brackets ("Anderson (aka Fruge), Rebecca") become aliases, and a suffix after the given name
 * ("Greeley, Loren Jr") moves to the end. The street address and ZIP code are not read; city and
 * state are. Ids are {@code us-nd-med-} plus a hash of the name, date and NPI. Records are tagged
 * {@link RiskTopic#DEBARMENT}.
 *
 * @see <a
 *     href="https://www.hhs.nd.gov/healthcare/medicaid/provider/compliance/fraud-and-abuse">North
 *     Dakota Health and Human Services: medical services fraud and abuse</a>
 */
public final class UsNdMedicaidExclusionsProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.hhs.nd.gov/sites/default/files/documents/provider-exclusion-list.xlsx";
    private static final String PROGRAM = "US-ND-MEDICAID-EXCLUSION";
    private static final String NAME_COLUMN = "provider name";
    private static final DataFormatter FORMAT = new DataFormatter(Locale.ROOT);
    private static final DateTimeFormatter US_DATE = DateTimeFormatter.ofPattern("M/d/yyyy");
    private static final Pattern COMPANY =
            Pattern.compile("\\b(LLC|PLLC|INC|CORP|AGENCY|SYSTEMS)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern PARENTHESES = Pattern.compile("\\s*\\(([^)]*)\\)");
    private static final Set<String> SUFFIXES = Set.of("JR", "SR", "II", "III", "IV");
    private static final Pattern AKA = Pattern.compile("^aka\\s+", Pattern.CASE_INSENSITIVE);

    /** Creates a provider that reads the department's workbook. */
    public UsNdMedicaidExclusionsProvider() {
        super(ListSource.US_ND_MEDICAID_EXCLUSIONS, URI.create(DEFAULT_URL), "*/*");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the workbook URL
     * @param httpClient the HTTP client to use
     */
    public UsNdMedicaidExclusionsProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.US_ND_MEDICAID_EXCLUSIONS,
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
            StableIds ids = new StableIds("us-nd-med-");
            for (Row row : sheet) {
                if (columns == null) {
                    Map<String, Integer> header = header(row);
                    if (header.containsKey(NAME_COLUMN)) {
                        columns = header;
                    }
                    continue;
                }
                SanctionedEntity e = toEntity(row, columns, ids);
                if (e != null) {
                    entities.add(e);
                }
            }
            if (columns == null) {
                throw new ListIngestionException(
                        "North Dakota exclusion workbook has no 'Provider Name' header; the file"
                                + " changed",
                        ListSource.US_ND_MEDICAID_EXCLUSIONS);
            }
        } catch (ListIngestionException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new ListIngestionException(
                    "Failed to read North Dakota exclusion workbook: " + e.getMessage(),
                    ListSource.US_ND_MEDICAID_EXCLUSIONS,
                    e);
        }
        return entities;
    }

    private static SanctionedEntity toEntity(Row row, Map<String, Integer> columns, StableIds ids) {
        String listed = text(row, columns, NAME_COLUMN);
        if (listed == null) {
            return null;
        }
        String npi = text(row, columns, "npi");
        String licence = text(row, columns, "license number");
        String type = text(row, columns, "provider type");
        String city = text(row, columns, "city");
        String state = text(row, columns, "state");
        LocalDate date = date(row, columns, "exclusion date");
        String reason = text(row, columns, "reason for exclusion");

        List<NameInfo> aliases = new ArrayList<>();
        NameInfo name = parse(listed, aliases);

        List<Identifier> identifiers = new ArrayList<>();
        if (npi != null) {
            identifiers.add(
                    new Identifier(
                            IdentifierType.OTHER, npi, "US", "National Provider Identifier (NPI)"));
        }
        if (licence != null) {
            for (String number : licence.split(";")) {
                if (!number.isBlank()) {
                    identifiers.add(
                            new Identifier(
                                    IdentifierType.OTHER, number.strip(), "US", "Licence number"));
                }
            }
        }
        List<Address> addresses = new ArrayList<>();
        if (city != null || state != null) {
            String full = city == null ? state : state == null ? city : city + ", " + state;
            addresses.add(new Address(null, city, state, null, "US", full));
        }
        StringBuilder remarks = new StringBuilder("Excluded by North Dakota Medicaid");
        if (date != null) {
            remarks.append(" from ").append(date);
        }
        if (reason != null) {
            remarks.append("; reason: ").append(reason);
        }
        if (type != null) {
            remarks.append("; provider type: ").append(type);
        }
        return new SanctionedEntity(
                ids.next(listed, String.valueOf(date), npi),
                name.givenName() != null ? EntityType.INDIVIDUAL : EntityType.ENTITY,
                ListSource.US_ND_MEDICAID_EXCLUSIONS,
                name,
                aliases,
                addresses,
                identifiers,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                remarks.toString(),
                List.of(
                        new SanctionsProgram(
                                PROGRAM,
                                "North Dakota Medicaid excluded provider",
                                ListSource.US_ND_MEDICAID_EXCLUSIONS)),
                date == null ? null : date.atStartOfDay(ZoneOffset.UTC).toInstant(),
                Instant.now(),
                Set.of(RiskTopic.DEBARMENT),
                List.of());
    }

    /**
     * Reads "Last, First" as a person and a name with a company word, or without a comma, as a
     * business. Bracketed surnames ("Anderson (aka Fruge)", "Payer (Decoteau, Martinez)", "Grace
     * (aka Kuznia)") are added to {@code aliases} with the given name; a bracketed given name
     * ("Melissa (Missy)") is added as a nickname.
     */
    static NameInfo parse(String listed, List<NameInfo> aliases) {
        String plain = PARENTHESES.matcher(listed).replaceAll("").replaceAll("\\s+", " ").strip();
        int comma = plain.indexOf(',');
        if (comma < 0 || COMPANY.matcher(plain).find()) {
            return name(listed, null, null, NameType.PRIMARY);
        }
        String family = plain.substring(0, comma).strip();
        String given = plain.substring(comma + 1).strip();
        if (family.isEmpty() || given.isEmpty()) {
            return name(plain, null, null, NameType.PRIMARY);
        }
        int listedComma = commaOutsideBrackets(listed);
        Matcher m = PARENTHESES.matcher(listed);
        while (m.find()) {
            String inside = m.group(1).strip();
            boolean aka = AKA.matcher(inside).find();
            if (aka || m.start() < listedComma) {
                for (String other : AKA.matcher(inside).replaceFirst("").split(",")) {
                    if (!other.isBlank()) {
                        aliases.add(
                                name(
                                        given + " " + other.strip(),
                                        given,
                                        other.strip(),
                                        NameType.AKA));
                    }
                }
            } else if (!inside.isEmpty()) {
                aliases.add(name(inside + " " + family, inside, family, NameType.AKA));
            }
        }
        String[] tokens = given.split(" ");
        String suffix = tokens[tokens.length - 1].toUpperCase(Locale.ROOT).replace(".", "");
        if (tokens.length > 1 && SUFFIXES.contains(suffix)) {
            String bare = given.substring(0, given.lastIndexOf(' ')).strip();
            return new NameInfo(
                    bare + " " + family + " " + tokens[tokens.length - 1],
                    bare,
                    family,
                    null,
                    tokens[tokens.length - 1],
                    NameType.PRIMARY,
                    NameStrength.STRONG,
                    ScriptType.LATIN);
        }
        return name(given + " " + family, given, family, NameType.PRIMARY);
    }

    private static int commaOutsideBrackets(String s) {
        int depth = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth = Math.max(0, depth - 1);
            } else if (c == ',' && depth == 0) {
                return i;
            }
        }
        return s.length();
    }

    private static NameInfo name(String full, String given, String family, NameType type) {
        return new NameInfo(
                full.replaceAll("\\s+", " ").strip(),
                given,
                family,
                null,
                null,
                type,
                NameStrength.STRONG,
                ScriptType.LATIN);
    }

    private static Map<String, Integer> header(Row row) {
        Map<String, Integer> header = new HashMap<>();
        for (Cell cell : row) {
            String value =
                    FORMAT.formatCellValue(cell)
                            .replaceAll("\\s+", " ")
                            .strip()
                            .toLowerCase(Locale.ROOT);
            if (!value.isEmpty()) {
                header.putIfAbsent(value, cell.getColumnIndex());
            }
        }
        return header;
    }

    private static String text(Row row, Map<String, Integer> columns, String column) {
        Integer index = columns.get(column);
        if (index == null) {
            return null;
        }
        Cell cell = row.getCell(index);
        if (cell == null) {
            return null;
        }
        String value =
                FORMAT.formatCellValue(cell).replace('\u00a0', ' ').replaceAll("\\s+", " ").strip();
        return value.isEmpty() || value.equalsIgnoreCase("N/A") ? null : value;
    }

    private static LocalDate date(Row row, Map<String, Integer> columns, String column) {
        Integer index = columns.get(column);
        if (index == null) {
            return null;
        }
        Cell cell = row.getCell(index);
        if (cell == null) {
            return null;
        }
        if (cell.getCellType() == CellType.NUMERIC && DateUtil.isCellDateFormatted(cell)) {
            return cell.getLocalDateTimeCellValue().toLocalDate();
        }
        String value = text(row, columns, column);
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
