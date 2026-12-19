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
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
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
 * Fetches the Kentucky Medicaid Provider Termination and Exclusion List: people and practices the
 * Kentucky Department for Medicaid Services has terminated from or excluded in its Medicaid
 * program.
 *
 * <p>The department publishes one workbook whose first row is a title block and whose second row is
 * the header: first name, last name or practice name, NPI, licence, effective date, reason and
 * timeframe. The list writes "N/A" for missing values. Rows with a first name are people, whose
 * surname may carry a trailing credential ("Adkins, MD") that is dropped; the rest are practices.
 * Ids are {@code us-ky-med-} plus a hash of the name, date and NPI. Records are tagged {@link
 * RiskTopic#DEBARMENT}.
 *
 * @see <a href="https://chfs.ky.gov/agencies/dms/dpi/pe/Pages/terminated.aspx">Kentucky Department
 *     for Medicaid Services: terminated and excluded providers</a>
 */
public final class UsKyMedicaidTerminationsProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.chfs.ky.gov/agencies/dms/dpi/pe/Documents/"
                    + "KYMedicaidTerminationList.xlsx";
    private static final String PROGRAM = "US-KY-MEDICAID-TERMINATION";
    private static final DataFormatter FORMAT = new DataFormatter(Locale.ROOT);
    private static final DateTimeFormatter US_DATE = DateTimeFormatter.ofPattern("M/d/yyyy");
    private static final Pattern CREDENTIAL =
            Pattern.compile(",?\\s+(MD|DMD|DDS|DO|DC|OD|ARNP|APRN|CRNA|RN|LPN|PT|PHD)\\.?$");

    /** Creates a provider that reads the department's workbook. */
    public UsKyMedicaidTerminationsProvider() {
        super(ListSource.US_KY_MEDICAID_TERMINATIONS, URI.create(DEFAULT_URL), "*/*");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the workbook URL
     * @param httpClient the HTTP client to use
     */
    public UsKyMedicaidTerminationsProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.US_KY_MEDICAID_TERMINATIONS,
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
            StableIds ids = new StableIds("us-ky-med-");
            for (Row row : sheet) {
                if (columns == null) {
                    Map<String, Integer> header = header(row);
                    if (header.containsKey("last name or practice name")) {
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
                        "Kentucky Medicaid termination workbook has no 'Last Name or Practice"
                                + " Name' header; the file changed",
                        ListSource.US_KY_MEDICAID_TERMINATIONS);
            }
        } catch (ListIngestionException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new ListIngestionException(
                    "Failed to read Kentucky Medicaid termination workbook: " + e.getMessage(),
                    ListSource.US_KY_MEDICAID_TERMINATIONS,
                    e);
        }
        return entities;
    }

    private static SanctionedEntity toEntity(Row row, Map<String, Integer> columns, StableIds ids) {
        String last = clean(text(row, columns, "last name or practice name"));
        if (last == null) {
            return null;
        }
        String first = clean(text(row, columns, "first name"));
        String npi = clean(text(row, columns, "npi"));
        String licence = clean(text(row, columns, "license"));
        LocalDate date = date(row, columns, "effective date");
        String reason = clean(text(row, columns, "reason for term/exclusion"));
        String timeframe = clean(text(row, columns, "timeframe of term/exclusion"));

        EntityType kind = first != null ? EntityType.INDIVIDUAL : EntityType.ENTITY;
        if (first != null) {
            last = withoutCredential(last);
        }
        String full = first != null ? first + " " + last : last;
        NameInfo name =
                new NameInfo(
                        full,
                        first,
                        first != null ? last : null,
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        ScriptType.LATIN);

        List<Identifier> identifiers = new ArrayList<>();
        if (npi != null) {
            identifiers.add(
                    new Identifier(
                            IdentifierType.OTHER, npi, "US", "National Provider Identifier (NPI)"));
        }
        if (licence != null) {
            identifiers.add(new Identifier(IdentifierType.OTHER, licence, "US", "Licence number"));
        }
        StringBuilder remarks = new StringBuilder("Terminated or excluded by Kentucky Medicaid");
        if (date != null) {
            remarks.append(" from ").append(date);
        }
        if (reason != null) {
            remarks.append("; reason: ").append(reason);
        }
        if (timeframe != null) {
            remarks.append("; timeframe: ").append(timeframe);
        }
        return new SanctionedEntity(
                ids.next(full, String.valueOf(date), npi),
                kind,
                ListSource.US_KY_MEDICAID_TERMINATIONS,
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
                                "Kentucky Medicaid terminated or excluded provider",
                                ListSource.US_KY_MEDICAID_TERMINATIONS)),
                date == null ? null : date.atStartOfDay(ZoneOffset.UTC).toInstant(),
                Instant.now(),
                Set.of(RiskTopic.DEBARMENT),
                List.of());
    }

    /** Drops a trailing professional credential the list writes after a surname ("Adkins, MD"). */
    static String withoutCredential(String surname) {
        String stripped = CREDENTIAL.matcher(surname).replaceFirst("").strip();
        return stripped.isEmpty() ? surname : stripped;
    }

    private static String clean(String s) {
        if (s == null) {
            return null;
        }
        String c = s.replaceAll("\\s+", " ").strip();
        return c.isEmpty() || c.equalsIgnoreCase("N/A") ? null : c;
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

    private static Cell cell(Row row, Map<String, Integer> columns, String column) {
        Integer index = columns.get(column);
        return index == null ? null : row.getCell(index);
    }

    private static String text(Row row, Map<String, Integer> columns, String column) {
        Cell cell = cell(row, columns, column);
        if (cell == null) {
            return null;
        }
        String value = FORMAT.formatCellValue(cell).replace('\u00a0', ' ').strip();
        return value.isEmpty() ? null : value;
    }

    private static LocalDate date(Row row, Map<String, Integer> columns, String column) {
        Cell cell = cell(row, columns, column);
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
