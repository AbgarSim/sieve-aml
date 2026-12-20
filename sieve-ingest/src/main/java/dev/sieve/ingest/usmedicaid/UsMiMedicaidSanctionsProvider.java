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
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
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
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;

/**
 * Fetches the Michigan Department of Health and Human Services (MDHHS) Sanctioned Provider List:
 * providers whose sanction (suspension, exclusion, termination, licence action) bars Medicaid from
 * paying for services they render, order or prescribe.
 *
 * <p>The list is one workbook with the entity name, the provider's last, first and middle name,
 * provider category, NPI, city, licence number, up to two sanction dates with their sanctioning
 * bodies, and the reason. A row names a firm, a person, or a person with a firm; each firm and each
 * person becomes a record, and rows repeating a name in the same city are merged. Dates the
 * publisher typed in a form that cannot be read are kept as written in the remarks. Ids are {@code
 * us-mi-med-} plus a hash of the name and city. Records are tagged {@link RiskTopic#DEBARMENT}.
 *
 * @see <a
 *     href="https://www.michigan.gov/mdhhs/doing-business/providers/providers/billingreimbursement/list-of-sanctioned-providers">MDHHS:
 *     List of Sanctioned Providers</a>
 */
public final class UsMiMedicaidSanctionsProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.michigan.gov/mdhhs/-/media/Project/Websites/mdhhs/Assistance-Programs/"
                    + "Medicaid-BPHASA/MI-Sanctioned-Provider-List/MI_Sanctioned_Provider_List-XLSX.xlsx";
    private static final String PROGRAM = "US-MI-MDHHS-SANCTION";

    private static final DataFormatter FORMAT = new DataFormatter(Locale.ROOT);

    private static final DateTimeFormatter US_DATE = DateTimeFormatter.ofPattern("M/d/uuuu");
    private static final DateTimeFormatter US_SHORT_DATE = DateTimeFormatter.ofPattern("M/d/uu");

    /** Creates a provider that reads the MDHHS workbook. */
    public UsMiMedicaidSanctionsProvider() {
        super(ListSource.US_MI_MEDICAID_SANCTIONS, URI.create(DEFAULT_URL), "*/*");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the workbook URL
     * @param httpClient the HTTP client to use
     */
    public UsMiMedicaidSanctionsProvider(URI uri, HttpClient httpClient) {
        super(ListSource.US_MI_MEDICAID_SANCTIONS, uri, "*/*", httpClient, Duration.ofSeconds(120));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        Map<String, Subject> subjects = new LinkedHashMap<>();
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(body))) {
            Sheet sheet = workbook.getSheetAt(0);
            Columns columns = null;
            for (Row row : sheet) {
                if (columns == null) {
                    columns = Columns.of(row);
                    continue;
                }
                readRow(row, columns, subjects);
            }
            if (columns == null) {
                throw new ListIngestionException(
                        "Michigan sanctioned provider workbook has no 'Entity Name' / 'Last Name'"
                                + " header row; the layout changed",
                        ListSource.US_MI_MEDICAID_SANCTIONS);
            }
        } catch (ListIngestionException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new ListIngestionException(
                    "Failed to read Michigan sanctioned provider workbook: " + e.getMessage(),
                    ListSource.US_MI_MEDICAID_SANCTIONS,
                    e);
        }
        StableIds ids = new StableIds("us-mi-med-");
        List<SanctionedEntity> entities = new ArrayList<>(subjects.size());
        for (Map.Entry<String, Subject> e : subjects.entrySet()) {
            entities.add(e.getValue().toEntity(ids.next(e.getKey())));
        }
        return entities;
    }

    private static void readRow(Row row, Columns c, Map<String, Subject> subjects) {
        String firm = text(row, c.entity);
        String last = text(row, c.last);
        String first = text(row, c.first);
        String middle = text(row, c.middle);
        String given = join(first, middle);
        String person = last == null ? null : join(given, last);
        if (firm == null && person == null) {
            return;
        }
        String city = text(row, c.city);
        String category = text(row, c.category);
        String npi = number(row, c.npi);
        String licence = number(row, c.licence);
        List<String> sanctions = new ArrayList<>();
        List<LocalDate> dates = new ArrayList<>();
        sanction(row, c.date1, c.source1, sanctions, dates);
        sanction(row, c.date2, c.source2, sanctions, dates);
        String reason = text(row, c.reason);

        Subject firmSubject = null;
        if (firm != null) {
            firmSubject =
                    subjects.computeIfAbsent(
                            key("firm", firm, city),
                            k -> new Subject(EntityType.ENTITY, firm, null, null, city));
            firmSubject.note(category, npi, licence, sanctions, dates, reason);
        }
        if (person != null) {
            Subject p =
                    subjects.computeIfAbsent(
                            key("person", person, city),
                            k -> new Subject(EntityType.INDIVIDUAL, person, given, last, city));
            if (firmSubject == null) {
                p.note(category, npi, licence, sanctions, dates, reason);
            } else {
                // The row's category, NPI and licence describe the firm it names.
                p.note(null, null, null, sanctions, dates, reason);
                p.related.add(firm);
                firmSubject.related.add(person);
            }
        }
    }

    private static void sanction(
            Row row, int dateColumn, int sourceColumn, List<String> out, List<LocalDate> dates) {
        Cell cell = dateColumn < 0 ? null : row.getCell(dateColumn);
        String source = text(row, sourceColumn);
        List<String> shown = new ArrayList<>();
        if (cell != null && cell.getCellType() == CellType.NUMERIC) {
            LocalDate d = DateUtil.getLocalDateTime(cell.getNumericCellValue()).toLocalDate();
            dates.add(d);
            shown.add(d.toString());
        } else {
            String raw = text(row, dateColumn);
            if (raw != null) {
                for (String part : raw.split("\\s+")) {
                    LocalDate d = date(part);
                    if (d != null) {
                        dates.add(d);
                        shown.add(d.toString());
                    } else {
                        shown.add(part + " (as published)");
                    }
                }
            }
        }
        if (shown.isEmpty() && source == null) {
            return;
        }
        StringBuilder s = new StringBuilder("Sanction");
        if (!shown.isEmpty()) {
            s.append(' ').append(String.join(", ", shown));
        }
        if (source != null) {
            s.append(" by ").append(source);
        }
        out.add(s.toString());
    }

    private static final class Subject {
        private final EntityType type;
        private final String name;
        private final String given;
        private final String family;
        private final String city;
        private final Set<String> categories = new LinkedHashSet<>();
        private final Set<String> npis = new LinkedHashSet<>();
        private final Set<String> licences = new LinkedHashSet<>();
        private final Set<String> sanctions = new LinkedHashSet<>();
        private final Set<String> reasons = new LinkedHashSet<>();
        private final Set<String> related = new LinkedHashSet<>();
        private LocalDate earliest;

        Subject(EntityType type, String name, String given, String family, String city) {
            this.type = type;
            this.name = name;
            this.given = given;
            this.family = family;
            this.city = city;
        }

        void note(
                String category,
                String npi,
                String licence,
                List<String> sanctionLines,
                List<LocalDate> dates,
                String reason) {
            if (category != null) {
                categories.add(category);
            }
            if (npi != null) {
                npis.add(npi);
            }
            if (licence != null) {
                licences.add(licence);
            }
            sanctions.addAll(sanctionLines);
            if (reason != null) {
                reasons.add(reason);
            }
            for (LocalDate d : dates) {
                if (earliest == null || d.isBefore(earliest)) {
                    earliest = d;
                }
            }
        }

        SanctionedEntity toEntity(String id) {
            NameInfo primary =
                    new NameInfo(
                            name,
                            given,
                            family,
                            null,
                            null,
                            NameType.PRIMARY,
                            NameStrength.STRONG,
                            ScriptType.LATIN);
            List<Identifier> identifiers = new ArrayList<>();
            for (String npi : npis) {
                identifiers.add(
                        new Identifier(
                                IdentifierType.OTHER,
                                npi,
                                "US",
                                "National Provider Identifier (NPI)"));
            }
            for (String licence : licences) {
                identifiers.add(
                        new Identifier(IdentifierType.OTHER, licence, "US", "Licence number"));
            }
            List<String> remarks = new ArrayList<>();
            if (!categories.isEmpty()) {
                remarks.add("Provider category: " + String.join(", ", categories));
            }
            remarks.addAll(sanctions);
            if (!reasons.isEmpty()) {
                remarks.add("Reason: " + String.join("; ", reasons));
            }
            if (!related.isEmpty()) {
                remarks.add(
                        (type == EntityType.INDIVIDUAL
                                        ? "Listed with entity: "
                                        : "Listed with person: ")
                                + String.join("; ", related));
            }
            return new SanctionedEntity(
                    id,
                    type,
                    ListSource.US_MI_MEDICAID_SANCTIONS,
                    primary,
                    List.of(),
                    city == null
                            ? List.of()
                            : List.of(new Address(null, city, null, null, "US", city)),
                    identifiers,
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    String.join("\n", remarks),
                    List.of(
                            new SanctionsProgram(
                                    PROGRAM,
                                    "Michigan Medicaid sanctioned provider",
                                    ListSource.US_MI_MEDICAID_SANCTIONS)),
                    earliest == null ? null : earliest.atStartOfDay(ZoneOffset.UTC).toInstant(),
                    Instant.now(),
                    Set.of(RiskTopic.DEBARMENT),
                    List.of());
        }
    }

    /**
     * Column positions found in the header row; the two "Sanction Source" columns are told apart by
     * position.
     */
    private record Columns(
            int entity,
            int last,
            int first,
            int middle,
            int category,
            int npi,
            int city,
            int licence,
            int date1,
            int source1,
            int date2,
            int source2,
            int reason) {

        static Columns of(Row row) {
            Map<String, Integer> header = new LinkedHashMap<>();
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
            if (!header.containsKey("entity name") || !header.containsKey("last name")) {
                return null;
            }
            int date1 = header.getOrDefault("sanction date1", -1);
            int date2 = header.getOrDefault("sanction date2", -1);
            return new Columns(
                    header.get("entity name"),
                    header.get("last name"),
                    header.getOrDefault("first name", -1),
                    header.getOrDefault("middle name", -1),
                    header.getOrDefault("provider category", -1),
                    header.getOrDefault("npi#", -1),
                    header.getOrDefault("city", -1),
                    header.getOrDefault("license#", -1),
                    date1,
                    date1 < 0 ? -1 : date1 + 1,
                    date2,
                    date2 < 0 ? -1 : date2 + 1,
                    header.getOrDefault("reason", -1));
        }
    }

    private static String text(Row row, int column) {
        if (column < 0) {
            return null;
        }
        Cell cell = row.getCell(column);
        if (cell == null) {
            return null;
        }
        String value = FORMAT.formatCellValue(cell).replace('\u00a0', ' ');
        value = value.replaceAll("\\s+", " ").strip();
        return value.chars().anyMatch(Character::isLetterOrDigit) ? value : null;
    }

    /** Reads an NPI or licence number, which the workbook stores either as text or as a number. */
    private static String number(Row row, int column) {
        Cell cell = column < 0 ? null : row.getCell(column);
        if (cell != null && cell.getCellType() == CellType.NUMERIC) {
            return BigDecimal.valueOf(cell.getNumericCellValue()).toPlainString();
        }
        return text(row, column);
    }

    private static LocalDate date(String s) {
        for (DateTimeFormatter f : List.of(US_DATE, US_SHORT_DATE)) {
            try {
                LocalDate d = LocalDate.parse(s, f);
                if (d.getYear() >= 1900 && d.getYear() <= 2100) {
                    return d;
                }
            } catch (DateTimeParseException e) {
                // try the next form
            }
        }
        return null;
    }

    private static String join(String a, String b) {
        if (a == null) {
            return b;
        }
        return b == null ? a : a + " " + b;
    }

    private static String key(String kind, String name, String city) {
        return (kind + "|" + name + "|" + (city == null ? "" : city)).toLowerCase(Locale.ROOT);
    }
}
