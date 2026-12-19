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
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;

/**
 * Fetches the State of Maryland Sanctioned Providers list: people and businesses the Maryland
 * Department of Health has terminated or sanctioned in its Medicaid program, or that Maryland
 * Medicaid lists after another authority's sanction.
 *
 * <p>The Medical Assistance sanctioned-list page links one workbook with the last name or
 * organisation, first name, entity type or profession, the sanction type code as Maryland writes
 * it, NPI, licence number, termination or sanction date, address and "city state ZIP". Rows with a
 * first name are people; the rest are organisations. Ids are {@code us-md-med-} plus a hash of the
 * name, date and NPI. Records are tagged {@link RiskTopic#DEBARMENT}.
 *
 * @see <a href="https://health.maryland.gov/mmcp/provider/Pages/sanctioned_list.aspx">Maryland
 *     Department of Health: sanctioned providers</a>
 */
public final class UsMdSanctionedProvidersProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://health.maryland.gov/mmcp/provider/Documents/sanctioned-list/"
                    + "State_of_MD_Sanctioned_Providers.xlsx";
    private static final String PROGRAM = "US-MD-MEDICAID-SANCTION";
    private static final DataFormatter FORMAT = new DataFormatter(Locale.ROOT);
    private static final DateTimeFormatter US_DATE = DateTimeFormatter.ofPattern("M/d/yyyy");

    /** Creates a provider that reads the department's workbook. */
    public UsMdSanctionedProvidersProvider() {
        super(ListSource.US_MD_SANCTIONED_PROVIDERS, URI.create(DEFAULT_URL), "*/*");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the workbook URL
     * @param httpClient the HTTP client to use
     */
    public UsMdSanctionedProvidersProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.US_MD_SANCTIONED_PROVIDERS,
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
            StableIds ids = new StableIds("us-md-med-");
            for (Row row : sheet) {
                if (columns == null) {
                    Map<String, Integer> header = header(row);
                    if (header.containsKey("last name/organization")) {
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
                        "Maryland sanctioned providers workbook has no LAST NAME/ORGANIZATION"
                                + " header; the file changed",
                        ListSource.US_MD_SANCTIONED_PROVIDERS);
            }
        } catch (ListIngestionException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new ListIngestionException(
                    "Failed to read Maryland sanctioned providers workbook: " + e.getMessage(),
                    ListSource.US_MD_SANCTIONED_PROVIDERS,
                    e);
        }
        return entities;
    }

    private static SanctionedEntity toEntity(Row row, Map<String, Integer> columns, StableIds ids) {
        String last = clean(text(row, columns, "last name/organization"));
        if (last == null) {
            return null;
        }
        String first = clean(text(row, columns, "first name"));
        String type = clean(text(row, columns, "type of entity/profession"));
        String sanction = clean(text(row, columns, "sanction type"));
        String npi = clean(text(row, columns, "npi"));
        String licence = clean(text(row, columns, "license no"));
        LocalDate date = date(row, columns, "termination/sanction date");
        String street = clean(text(row, columns, "address"));
        String place = clean(text(row, columns, "city/state/zip"));

        EntityType kind = first != null ? EntityType.INDIVIDUAL : EntityType.ENTITY;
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
        List<Address> addresses = new ArrayList<>();
        if (street != null || place != null) {
            String joined = street == null ? place : place == null ? street : street + ", " + place;
            addresses.add(new Address(street, null, null, null, "US", joined));
        }
        StringBuilder remarks = new StringBuilder("Sanctioned by Maryland Medicaid");
        if (date != null) {
            remarks.append(" on ").append(date);
        }
        if (sanction != null) {
            remarks.append("; sanction type: ").append(sanction);
        }
        if (type != null) {
            remarks.append("; entity type or profession: ").append(type);
        }
        return new SanctionedEntity(
                ids.next(full, String.valueOf(date), npi),
                kind,
                ListSource.US_MD_SANCTIONED_PROVIDERS,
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
                                "Maryland Medicaid sanctioned provider",
                                ListSource.US_MD_SANCTIONED_PROVIDERS)),
                date == null ? null : date.atStartOfDay(ZoneOffset.UTC).toInstant(),
                Instant.now(),
                Set.of(RiskTopic.DEBARMENT),
                List.of());
    }

    private static String clean(String s) {
        if (s == null) {
            return null;
        }
        String c = s.replaceAll("\\s+", " ").strip();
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
