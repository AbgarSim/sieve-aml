package dev.sieve.ingest.ke;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Gender;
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
import java.util.LinkedHashSet;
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
 * Fetches Kenya's domestic sanctions list, kept by the Financial Reporting Centre (FRC) under the
 * Prevention of Terrorism Act and its regulations on targeted financial sanctions.
 *
 * <p>The FRC publishes the list as one Excel workbook, one row per designated person or entity,
 * with a reference such as {@code KEi.001}, other names as a numbered list, national ID and
 * passport numbers, date and place of birth, nationalities, the date of designation and a narrative
 * summary. Each row becomes one entity tagged {@link RiskTopic#SANCTION}, with id {@code ke-frc-}
 * plus the reference. Cells reading {@code n/a} count as empty.
 *
 * @see <a href="https://www.frc.go.ke/">Financial Reporting Centre (Kenya)</a>
 */
public final class KeFrcProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.frc.go.ke/sites/default/files/documents/Domestic-List_Kenya.xlsx";

    private static final String PROGRAM = "KE-DOMESTIC";

    /** The number in front of each other name, such as {@code 1.} or {@code 2)}. */
    private static final Pattern NUMBERING = Pattern.compile("^\\s*\\d+\\s*[.)]\\s*");

    private static final DataFormatter FORMAT = new DataFormatter(Locale.ROOT);

    private static final List<DateTimeFormatter> DATES =
            List.of(
                    DateTimeFormatter.ofPattern("d/M/uuuu"),
                    DateTimeFormatter.ofPattern("d.M.uuuu"),
                    DateTimeFormatter.ofPattern("d-M-uuuu"),
                    DateTimeFormatter.ISO_LOCAL_DATE);

    /** Creates a provider that reads the FRC workbook. */
    public KeFrcProvider() {
        super(ListSource.KE_FRC, URI.create(DEFAULT_URL), "*/*");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the workbook to read
     * @param httpClient the HTTP client to use for requests
     */
    public KeFrcProvider(URI uri, HttpClient httpClient) {
        super(ListSource.KE_FRC, uri, "*/*", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        List<SanctionedEntity> entities = new ArrayList<>();
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(responseBody))) {
            Sheet sheet = workbook.getSheetAt(0);
            Map<String, Integer> columns = null;
            for (Row row : sheet) {
                if (columns == null) {
                    Map<String, Integer> header = header(row);
                    if (header.containsKey("reference") && header.containsKey("full name")) {
                        columns = header;
                    }
                    continue;
                }
                SanctionedEntity entity = parseRow(row, columns);
                if (entity != null) {
                    entities.add(entity);
                }
            }
            if (columns == null) {
                throw new ListIngestionException(
                        "Kenya FRC workbook has no 'Reference' / 'Full Name' header row;"
                                + " the layout changed",
                        ListSource.KE_FRC);
            }
        } catch (ListIngestionException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new ListIngestionException(
                    "Failed to read Kenya FRC workbook: " + e.getMessage(), ListSource.KE_FRC, e);
        }
        return entities;
    }

    private static SanctionedEntity parseRow(Row row, Map<String, Integer> columns) {
        String reference = text(row, columns, "reference");
        String name = text(row, columns, "full name");
        if (reference == null || name == null) {
            return null;
        }
        name = name.replaceAll("\\s+", " ");
        String category = text(row, columns, "category");
        EntityType type =
                category == null || category.toLowerCase(Locale.ROOT).startsWith("indiv")
                        ? EntityType.INDIVIDUAL
                        : EntityType.ENTITY;
        NameInfo primary =
                new NameInfo(
                        name,
                        null,
                        null,
                        null,
                        text(row, columns, "title"),
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        null);

        List<NameInfo> aliases = new ArrayList<>();
        String aliasCell = text(row, columns, "aliases");
        if (aliasCell != null) {
            Set<String> seen = new LinkedHashSet<>();
            for (String line : aliasCell.split("[\\n;]")) {
                String alias = NUMBERING.matcher(line).replaceFirst("").strip();
                alias = alias.replaceAll("\\s+", " ");
                if (!alias.isEmpty()
                        && !isEmpty(alias)
                        && !alias.equalsIgnoreCase(name)
                        && seen.add(alias)) {
                    aliases.add(
                            new NameInfo(
                                    alias,
                                    null,
                                    null,
                                    null,
                                    null,
                                    NameType.AKA,
                                    alias.contains(" ") ? NameStrength.STRONG : NameStrength.WEAK,
                                    null));
                }
            }
        }

        List<String> nationalities = new ArrayList<>();
        for (String column : List.of("nationality 1", "nationality 2")) {
            String nationality = text(row, columns, column);
            if (nationality != null) {
                nationalities.add(nationality.replaceAll("\\s+", " "));
            }
        }
        String issuing = nationalities.isEmpty() ? null : nationalities.get(0);

        List<Identifier> identifiers = new ArrayList<>();
        String nationalId = text(row, columns, "id number");
        if (nationalId != null) {
            identifiers.add(new Identifier(IdentifierType.NATIONAL_ID, nationalId, issuing, null));
        }
        String passport = text(row, columns, "passport number");
        if (passport != null) {
            identifiers.add(new Identifier(IdentifierType.PASSPORT, passport, issuing, null));
        }

        List<LocalDate> births = new ArrayList<>();
        for (String column : List.of("date of birth", "alternative date of birth")) {
            LocalDate date = date(row, columns, column);
            if (date != null && !births.contains(date)) {
                births.add(date);
            }
        }
        String placeOfBirth = text(row, columns, "place of birth");

        List<Address> addresses = new ArrayList<>();
        for (String column : List.of("physical address", "postal address")) {
            String address = text(row, columns, column);
            if (address != null) {
                address = address.replaceAll("\\s+", " ");
                addresses.add(new Address(null, null, null, null, null, address));
            }
        }

        StringBuilder remarks = new StringBuilder();
        String occupation = text(row, columns, "occupation");
        if (occupation != null) {
            remarks.append("Occupation: ").append(occupation).append('\n');
        }
        String narrative = text(row, columns, "narrative summary");
        if (narrative != null) {
            remarks.append(narrative.replaceAll("\\s+", " "));
        }

        LocalDate designated = date(row, columns, "date of designation");
        LocalDate updated = date(row, columns, "last update on");
        SanctionedEntity entity =
                new SanctionedEntity(
                        "ke-frc-" + reference.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9.]", ""),
                        type,
                        ListSource.KE_FRC,
                        primary,
                        aliases,
                        addresses,
                        identifiers,
                        nationalities,
                        List.of(),
                        births,
                        placeOfBirth == null ? List.of() : List.of(placeOfBirth),
                        remarks.isEmpty() ? null : remarks.toString().strip(),
                        List.of(
                                new SanctionsProgram(
                                        PROGRAM,
                                        "Kenya domestic list (Prevention of Terrorism Act)",
                                        ListSource.KE_FRC)),
                        designated == null
                                ? null
                                : designated.atStartOfDay(ZoneOffset.UTC).toInstant(),
                        updated == null
                                ? Instant.now()
                                : updated.atStartOfDay(ZoneOffset.UTC).toInstant(),
                        Set.of(RiskTopic.SANCTION),
                        List.of());
        if (type == EntityType.INDIVIDUAL) {
            Gender gender = Gender.parse(text(row, columns, "gender")).orElse(null);
            if (gender != null) {
                entity = entity.withGender(gender);
            }
        }
        return entity;
    }

    private static Map<String, Integer> header(Row row) {
        Map<String, Integer> header = new HashMap<>();
        for (Cell cell : row) {
            String value = FORMAT.formatCellValue(cell).strip().toLowerCase(Locale.ROOT);
            if (!value.isEmpty()) {
                header.put(value.replaceAll("\\s+", " "), cell.getColumnIndex());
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
        return isEmpty(value) ? null : value;
    }

    private static boolean isEmpty(String value) {
        String v = value.strip().toLowerCase(Locale.ROOT);
        return v.isEmpty() || v.equals("n/a") || v.equals("na") || v.equals("-");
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
        for (DateTimeFormatter format : DATES) {
            try {
                return LocalDate.parse(value, format);
            } catch (DateTimeParseException e) {
                // try the next layout
            }
        }
        return null;
    }
}
