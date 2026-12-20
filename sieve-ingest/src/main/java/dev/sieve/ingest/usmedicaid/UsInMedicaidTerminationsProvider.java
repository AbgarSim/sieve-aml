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
 * Fetches the Indiana Medicaid provider terminations list: people and businesses whose enrolment in
 * Indiana Medicaid and CHIP the Family and Social Services Administration's Office of Medicaid
 * Policy and Planning (OMPP) has terminated for cause.
 *
 * <p>OMPP publishes one workbook at a fixed address. Its first row is a title with the month of the
 * list, its second the header: provider name, NPI (several on separate lines, or "N/A"), service
 * location ("City, ST", one per line) and termination effective date. OMPP notes that the list
 * holds historical and current for-cause terminations and is not an ongoing exclusion list. Names
 * are written in natural order; a name ending in a credential ("Jay Joshi, MD", "Eddie Kemper
 * M.D.") is a person with the credential dropped, a name with a company word (LLC, Inc, Lab,
 * Pharmacy...) is a business, and other names of two to four words not all in capitals are people.
 * Ids are {@code us-in-med-} plus a hash of the name, date and NPI. Records are tagged {@link
 * RiskTopic#DEBARMENT}.
 *
 * @see <a
 *     href="https://www.in.gov/fssa/ompp/provider-information/termination-of-provider-participation-in-medicaid-and-chip/">Indiana
 *     FSSA: termination of provider participation in Medicaid and CHIP</a>
 */
public final class UsInMedicaidTerminationsProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.in.gov/fssa/ompp/files/OMPP_Terminations.xlsx";
    private static final String PROGRAM = "US-IN-MEDICAID-TERMINATION";
    private static final String NAME_COLUMN = "provider name";
    private static final DataFormatter FORMAT = new DataFormatter(Locale.ROOT);
    private static final DateTimeFormatter US_DATE = DateTimeFormatter.ofPattern("M/d/yyyy");
    private static final Pattern CREDENTIAL =
            Pattern.compile(
                    ",?\\s+(M\\.?D\\.?|D\\.?O\\.?|D\\.?D\\.?S\\.?|APRN|APN|DC|N\\.?P\\.?|PhD|PA"
                            + "|Podiatrist)\\s*$");
    private static final Pattern COMPANY =
            Pattern.compile(
                    "\\b(LLC|INC|PSC|LAB|LABS|LABORATORY|LABORATORIES|PHARMACY|HOSPICE|HEALTH"
                            + "|CARE|CENTER|CLINIC|SERVICES|SUPPLY|MEDICAL|MANAGEMENT|HOMES"
                            + "|RECOVERY|BRACING|TRANSPORATIONS|TRANSPORTATION|TOXICOLOGY"
                            + "|ASSOCIATES|STORE|SOLUTIONS|DENTAL|TECHNOLOGIES|COUNSELING)\\b",
                    Pattern.CASE_INSENSITIVE);
    private static final Pattern LOCATION =
            Pattern.compile("([A-Za-z.'][A-Za-z.' -]*?),?\\s+([A-Z]{2})(?![A-Za-z])");
    private static final Set<String> SUFFIXES = Set.of("JR", "SR", "II", "III", "IV");

    /** Creates a provider that reads OMPP's workbook. */
    public UsInMedicaidTerminationsProvider() {
        super(ListSource.US_IN_MEDICAID_TERMINATIONS, URI.create(DEFAULT_URL), "*/*");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the workbook URL
     * @param httpClient the HTTP client to use
     */
    public UsInMedicaidTerminationsProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.US_IN_MEDICAID_TERMINATIONS,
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
            StableIds ids = new StableIds("us-in-med-");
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
                        "Indiana OMPP terminations workbook has no 'Provider Name' header; the"
                                + " file changed",
                        ListSource.US_IN_MEDICAID_TERMINATIONS);
            }
        } catch (ListIngestionException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new ListIngestionException(
                    "Failed to read Indiana OMPP terminations workbook: " + e.getMessage(),
                    ListSource.US_IN_MEDICAID_TERMINATIONS,
                    e);
        }
        return entities;
    }

    private static SanctionedEntity toEntity(Row row, Map<String, Integer> columns, StableIds ids) {
        String listed = oneLine(text(row, columns, NAME_COLUMN));
        if (listed == null) {
            return null;
        }
        LocalDate date = date(row, columns, "termination effective date");
        List<String> npis = new ArrayList<>();
        String npiCell = text(row, columns, "national provider identification (npi)");
        if (npiCell != null) {
            for (String npi : npiCell.split("\\s+")) {
                if (npi.matches("\\d{10}")) {
                    npis.add(npi);
                }
            }
        }
        NameInfo name = parse(listed);

        List<Identifier> identifiers = new ArrayList<>();
        for (String npi : npis) {
            identifiers.add(
                    new Identifier(
                            IdentifierType.OTHER, npi, "US", "National Provider Identifier (NPI)"));
        }
        List<Address> addresses = new ArrayList<>();
        String locations = text(row, columns, "service location address");
        if (locations != null) {
            Matcher m = LOCATION.matcher(locations);
            while (m.find()) {
                String city = m.group(1).replaceAll("\\s+", " ").strip();
                addresses.add(
                        new Address(null, city, m.group(2), null, "US", city + ", " + m.group(2)));
            }
            if (addresses.isEmpty()) {
                addresses.add(
                        new Address(
                                null,
                                null,
                                null,
                                null,
                                "US",
                                locations.replaceAll("\\s+", " ").strip()));
            }
        }
        StringBuilder remarks =
                new StringBuilder("Terminated for cause by Indiana Medicaid (OMPP)");
        if (date != null) {
            remarks.append(" from ").append(date);
        }
        return new SanctionedEntity(
                ids.next(listed, String.valueOf(date), String.join(" ", npis)),
                name.givenName() != null ? EntityType.INDIVIDUAL : EntityType.ENTITY,
                ListSource.US_IN_MEDICAID_TERMINATIONS,
                name,
                List.of(),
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
                                "Indiana Medicaid provider terminated for cause",
                                ListSource.US_IN_MEDICAID_TERMINATIONS)),
                date == null ? null : date.atStartOfDay(ZoneOffset.UTC).toInstant(),
                Instant.now(),
                Set.of(RiskTopic.DEBARMENT),
                List.of());
    }

    /**
     * Reads a name in natural order: with a trailing credential it is a person (credential
     * dropped), with a company word a business, otherwise a person when it has two to four words
     * not all in capitals.
     */
    static NameInfo parse(String listed) {
        Matcher credential = CREDENTIAL.matcher(listed);
        boolean person;
        String plain;
        if (credential.find()) {
            person = true;
            plain = listed.substring(0, credential.start()).strip();
        } else {
            plain = listed;
            String[] words = listed.split(" ");
            person =
                    !COMPANY.matcher(listed).find()
                            && words.length >= 2
                            && words.length <= 4
                            && !listed.equals(listed.toUpperCase(Locale.ROOT));
        }
        if (person) {
            List<String> tokens = new ArrayList<>(List.of(plain.replace(",", " ").split("\\s+")));
            String suffix = null;
            if (tokens.size() > 2
                    && SUFFIXES.contains(
                            tokens.get(tokens.size() - 1)
                                    .toUpperCase(Locale.ROOT)
                                    .replace(".", ""))) {
                suffix = tokens.remove(tokens.size() - 1);
            }
            if (tokens.size() >= 2) {
                String family = tokens.remove(tokens.size() - 1);
                String given = String.join(" ", tokens);
                return new NameInfo(
                        given + " " + family + (suffix == null ? "" : " " + suffix),
                        given,
                        family,
                        null,
                        suffix,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        ScriptType.LATIN);
            }
        }
        return new NameInfo(
                listed,
                null,
                null,
                null,
                null,
                NameType.PRIMARY,
                NameStrength.STRONG,
                ScriptType.LATIN);
    }

    private static String oneLine(String s) {
        if (s == null) {
            return null;
        }
        String c = s.replaceAll("\\s+", " ").strip();
        return c.isEmpty() ? null : c;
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
        String value = FORMAT.formatCellValue(cell).replace('\u00a0', ' ').strip();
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
        String value = oneLine(text(row, columns, column));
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
