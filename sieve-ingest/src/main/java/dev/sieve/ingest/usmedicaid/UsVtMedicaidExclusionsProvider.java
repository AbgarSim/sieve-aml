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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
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
 * Fetches the Vermont Monthly List of For Cause Exclusions: providers excluded for cause from
 * participation with Vermont Medicaid.
 *
 * <p>The workbook has a title row, then a header with the Vermont Medicaid provider id, NPI, full
 * name, provider type, city, state, reason, effective date, end date and reinstatement date, then
 * notes below the table. Rows with a reinstatement date are no longer excluded and are skipped.
 * People are written "LAST,FIRST M CREDENTIAL"; the credential is dropped and suffixes such as JR
 * or III move to the end. Names without a comma, or with a company word (INC, LLC, LAB...), are
 * organisations. A provider id listed twice under two provider types is one record. Ids are {@code
 * us-vt-med-} plus a hash of the provider id and name. Records are tagged {@link
 * RiskTopic#DEBARMENT}.
 *
 * @see <a href="https://www.vtmedicaid.com/">Vermont Medicaid provider portal (Gainwell
 *     Technologies for the Department of Vermont Health Access)</a>
 */
public final class UsVtMedicaidExclusionsProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.vtmedicaid.com/assets/provEnroll/excludedProvidersList/"
                    + "ExcludedProvidersList.xlsx";
    private static final String PROGRAM = "US-VT-MEDICAID-EXCLUSION";
    private static final DataFormatter FORMAT = new DataFormatter(Locale.ROOT);
    private static final String NAME_COLUMN = "provider full name";
    private static final Pattern COMPANY =
            Pattern.compile(
                    "\\b(INC|INCORPORATED|LLC|CORP|LAB|LABS|LABORATORY|LABORATORIES|AMBULANCE"
                            + "|PHARMA|PHARMACY|NURSING|SUPPLIES|ASSOCIATES|SERVICE|SERVICES"
                            + "|DIAGNOSTICS|WERKS|TECHNOLOGIES|HOME|CENTER)\\b\\.?");
    private static final Set<String> CREDENTIALS =
            Set.of(
                    "MD", "DO", "DMD", "DDS", "PHD", "PSYD", "MA", "NP", "LICSW", "LCMHC", "BSLM",
                    "MDDPH", "MR", "RN", "LPN", "PA", "APRN", "LPC", "LMFT");
    private static final Set<String> SUFFIXES = Set.of("JR", "SR", "II", "III", "IV");

    /** Creates a provider that reads the published workbook. */
    public UsVtMedicaidExclusionsProvider() {
        super(ListSource.US_VT_MEDICAID_EXCLUSIONS, URI.create(DEFAULT_URL), "*/*");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the workbook URL
     * @param httpClient the HTTP client to use
     */
    public UsVtMedicaidExclusionsProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.US_VT_MEDICAID_EXCLUSIONS,
                uri,
                "*/*",
                httpClient,
                Duration.ofSeconds(120));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        Map<String, Listed> byId = new LinkedHashMap<>();
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(body))) {
            Sheet sheet = workbook.getSheetAt(0);
            Map<String, Integer> columns = null;
            for (Row row : sheet) {
                if (columns == null) {
                    Map<String, Integer> header = header(row);
                    if (header.containsKey(NAME_COLUMN)) {
                        columns = header;
                    }
                    continue;
                }
                String name = text(row, columns, NAME_COLUMN);
                LocalDate effective =
                        date(row, columns, "provider exclusion status effective date");
                if (name == null || effective == null) {
                    continue;
                }
                if (date(row, columns, "reinstatement date with vermont medicaid if applicable")
                        != null) {
                    continue;
                }
                String providerId = text(row, columns, "vt medicaid provider id");
                String key = providerId != null ? providerId : name + "|" + effective;
                String type = text(row, columns, "provider type");
                Listed existing = byId.get(key);
                if (existing != null) {
                    if (type != null) {
                        existing.types().add(type);
                    }
                    continue;
                }
                Set<String> types = new LinkedHashSet<>();
                if (type != null) {
                    types.add(type);
                }
                byId.put(
                        key,
                        new Listed(
                                providerId,
                                text(row, columns, "provider npi"),
                                name,
                                types,
                                text(row, columns, "provider city"),
                                text(row, columns, "state"),
                                text(row, columns, "reason or \"cause\" for exclusion"),
                                effective));
            }
            if (columns == null) {
                throw new ListIngestionException(
                        "Vermont excluded providers workbook has no 'Provider Full Name' header;"
                                + " the file changed",
                        ListSource.US_VT_MEDICAID_EXCLUSIONS);
            }
        } catch (ListIngestionException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new ListIngestionException(
                    "Failed to read Vermont excluded providers workbook: " + e.getMessage(),
                    ListSource.US_VT_MEDICAID_EXCLUSIONS,
                    e);
        }
        StableIds ids = new StableIds("us-vt-med-");
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Listed l : byId.values()) {
            entities.add(toEntity(l, ids));
        }
        return entities;
    }

    private record Listed(
            String providerId,
            String npi,
            String name,
            Set<String> types,
            String city,
            String state,
            String reason,
            LocalDate effective) {}

    private static SanctionedEntity toEntity(Listed l, StableIds ids) {
        int comma = l.name().indexOf(',');
        boolean company = comma < 0 || COMPANY.matcher(l.name()).find();
        NameInfo name = company ? organisation(l.name()) : person(l.name());

        List<Identifier> identifiers = new ArrayList<>();
        if (l.providerId() != null) {
            identifiers.add(
                    new Identifier(
                            IdentifierType.OTHER,
                            l.providerId(),
                            "US",
                            "Vermont Medicaid provider id"));
        }
        if (l.npi() != null) {
            identifiers.add(
                    new Identifier(
                            IdentifierType.OTHER,
                            l.npi(),
                            "US",
                            "National Provider Identifier (NPI)"));
        }
        List<Address> addresses = new ArrayList<>();
        if (l.city() != null || l.state() != null) {
            String full =
                    l.city() == null
                            ? l.state()
                            : l.state() == null ? l.city() : l.city() + ", " + l.state();
            addresses.add(new Address(null, l.city(), l.state(), null, "US", full));
        }
        StringBuilder remarks =
                new StringBuilder("Excluded for cause by Vermont Medicaid from ")
                        .append(l.effective());
        if (l.reason() != null) {
            remarks.append("; reason: ").append(l.reason());
        }
        if (!l.types().isEmpty()) {
            remarks.append("; provider type: ").append(String.join(", ", l.types()));
        }
        return new SanctionedEntity(
                ids.next(l.providerId(), l.name()),
                company ? EntityType.ENTITY : EntityType.INDIVIDUAL,
                ListSource.US_VT_MEDICAID_EXCLUSIONS,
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
                                "Vermont Medicaid for-cause exclusion",
                                ListSource.US_VT_MEDICAID_EXCLUSIONS)),
                l.effective().atStartOfDay(ZoneOffset.UTC).toInstant(),
                Instant.now(),
                Set.of(RiskTopic.DEBARMENT),
                List.of());
    }

    /** Reads "LAST,FIRST M CREDENTIAL" as given and family names, without the credential. */
    static NameInfo person(String listed) {
        int comma = listed.indexOf(',');
        String family = listed.substring(0, comma).strip();
        List<String> given =
                new ArrayList<>(Arrays.asList(listed.substring(comma + 1).strip().split(" ")));
        given.removeIf(String::isBlank);
        // "PSY D" is written as two tokens.
        if (given.size() > 1
                && given.get(given.size() - 1).equals("D")
                && given.get(given.size() - 2).equals("PSY")) {
            given.remove(given.size() - 1);
            given.set(given.size() - 1, "PSYD");
        }
        while (given.size() > 1
                && CREDENTIALS.contains(given.get(given.size() - 1).replace(".", ""))) {
            given.remove(given.size() - 1);
        }
        List<String> suffix = new ArrayList<>();
        while (given.size() > 1 && SUFFIXES.contains(given.get(given.size() - 1))) {
            suffix.add(0, given.remove(given.size() - 1));
        }
        String[] familyParts = family.split(" ");
        if (familyParts.length > 1 && SUFFIXES.contains(familyParts[familyParts.length - 1])) {
            suffix.add(0, familyParts[familyParts.length - 1]);
            family = family.substring(0, family.lastIndexOf(' ')).strip();
        }
        String givenName = String.join(" ", given);
        String full =
                (givenName
                                + " "
                                + family
                                + (suffix.isEmpty() ? "" : " " + String.join(" ", suffix)))
                        .strip();
        return new NameInfo(
                full,
                givenName.isEmpty() ? null : givenName,
                family,
                null,
                suffix.isEmpty() ? null : String.join(" ", suffix),
                NameType.PRIMARY,
                NameStrength.STRONG,
                ScriptType.LATIN);
    }

    private static NameInfo organisation(String listed) {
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

    private static Map<String, Integer> header(Row row) {
        Map<String, Integer> header = new HashMap<>();
        for (Cell cell : row) {
            String value = FORMAT.formatCellValue(cell).strip().toLowerCase(Locale.ROOT);
            if (!value.isEmpty()) {
                // The list has two "State" columns: the postal code first, then a number.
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
        return value.isEmpty() ? null : value;
    }

    private static LocalDate date(Row row, Map<String, Integer> columns, String column) {
        Integer index = columns.get(column);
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
