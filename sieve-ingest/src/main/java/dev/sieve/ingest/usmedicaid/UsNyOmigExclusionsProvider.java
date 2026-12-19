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
 * Fetches the New York State Office of the Medicaid Inspector General (OMIG) exclusion list: people
 * and businesses excluded from the New York Medicaid program.
 *
 * <p>OMIG's exclusions page exports the whole list as one workbook with the provider's name,
 * licence number, NPI, provider type and the exclusion's effective date. The list does not say
 * whether a provider is a person or a business: a name with a company word or a number in it (INC,
 * LLC, PHARMACY, "149 EAST"), or a business provider type, makes an organisation, the rest are
 * people, listed "LAST FIRST MIDDLE"; for them the turned-round name is kept as an alias. Names
 * joined with AKA or DBA are split into aliases. Ids are {@code us-ny-omig-} plus a hash of the
 * name, effective date, licence number and NPI. Records are tagged {@link RiskTopic#DEBARMENT}.
 *
 * @see <a href="https://omig.ny.gov/medicaid-fraud/medicaid-exclusions">NY OMIG: Medicaid
 *     exclusions</a>
 */
public final class UsNyOmigExclusionsProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://apps.omig.ny.gov/exclusions/exporttoexcel.aspx";
    private static final String PROGRAM = "US-NY-OMIG-EXCLUSION";
    private static final DataFormatter FORMAT = new DataFormatter(Locale.ROOT);
    private static final DateTimeFormatter US_DATE = DateTimeFormatter.ofPattern("M/d/yyyy");
    private static final Pattern ALIAS_SPLIT =
            Pattern.compile("\\s+(?:A/K/A|AKA/DBA|AKA|D/B/A|DBA|F/K/A|FKA)\\s+");
    private static final Pattern ORG_NAME =
            Pattern.compile(
                    "(?i).*(\\d|\\b(INC|INCORPORATED|LLC|L\\.L\\.C|CORP|CORPORATION|CO|COMPANY|LTD"
                            + "|LP|LLP|PC|P\\.C|PLLC|PHARMACY|PHARMACIES|DRUGS?|CHEMISTS?|CENTER"
                            + "|CENTRE|SERVICES?|SUPPLY|SUPPLIES|CLINIC|HOSPITAL|LAB|LABS"
                            + "|LABORATORY|LABORATORIES|ASSOCIATES|GROUP|AGENCY|TRANSPORTATION"
                            + "|TRANSPORT|AMBULETTE|AMBULANCE|INSTITUTE|FOUNDATION|MANAGEMENT"
                            + "|ENTERPRISES?|HOLDINGS|SYSTEMS|SOLUTIONS|NETWORK|PRACTICE|OPTICAL"
                            + "|MEDICAL|DENTAL|HEALTHCARE|HOME CARE|NURSING)\\b).*");
    private static final Pattern ORG_TYPE =
            Pattern.compile(
                    "(?i).*\\b(business|company|pharmacy|facility|agency|clinic|laboratory"
                            + "|hospital|center|corporation|group|practice|program)\\b.*");
    private static final Pattern PERSON_TYPE =
            Pattern.compile(
                    "(?i).*\\b(owner|employee|manager|biller|custodian|aide|assistant|worker"
                            + "|caregiver|officer|director|driver|counselor)\\b.*");
    private static final Set<String> CREDENTIALS =
            Set.of(
                    "MD", "DO", "DDS", "DMD", "DPM", "DC", "PHD", "PSYD", "RN", "LPN", "NP", "PA",
                    "RPH", "PT", "OT", "LCSW", "LMSW", "CNA", "OD");
    private static final Set<String> SUFFIXES = Set.of("JR", "SR", "II", "III", "IV");

    /** Creates a provider that reads OMIG's workbook export. */
    public UsNyOmigExclusionsProvider() {
        super(ListSource.US_NY_OMIG_EXCLUSIONS, URI.create(DEFAULT_URL), "*/*");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the export URL
     * @param httpClient the HTTP client to use
     */
    public UsNyOmigExclusionsProvider(URI uri, HttpClient httpClient) {
        super(ListSource.US_NY_OMIG_EXCLUSIONS, uri, "*/*", httpClient, Duration.ofSeconds(120));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<SanctionedEntity> entities = new ArrayList<>();
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(body))) {
            Sheet sheet = workbook.getSheetAt(0);
            Map<String, Integer> columns = null;
            StableIds ids = new StableIds("us-ny-omig-");
            for (Row row : sheet) {
                if (columns == null) {
                    Map<String, Integer> header = header(row);
                    if (header.containsKey("provider_name")) {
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
                        "OMIG exclusions workbook has no provider_name header; the export changed",
                        ListSource.US_NY_OMIG_EXCLUSIONS);
            }
        } catch (ListIngestionException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new ListIngestionException(
                    "Failed to read OMIG exclusions workbook: " + e.getMessage(),
                    ListSource.US_NY_OMIG_EXCLUSIONS,
                    e);
        }
        return entities;
    }

    private static SanctionedEntity toEntity(Row row, Map<String, Integer> columns, StableIds ids) {
        String listed = text(row, columns, "provider_name");
        if (listed == null) {
            return null;
        }
        listed = listed.replaceAll("\\s+", " ").strip();
        String licence = text(row, columns, "license_num");
        String npi = text(row, columns, "npi_num");
        String type = text(row, columns, "provider_type");
        LocalDate effective = date(row, columns, "exclusion_effective_date");

        String[] parts = ALIAS_SPLIT.split(listed);
        String main = parts[0].strip();
        boolean personType = type != null && PERSON_TYPE.matcher(type).matches();
        boolean orgType = type != null && !personType && ORG_TYPE.matcher(type).matches();
        EntityType kind =
                orgType || (!personType && ORG_NAME.matcher(main).matches())
                        ? EntityType.ENTITY
                        : EntityType.INDIVIDUAL;
        NameInfo name;
        List<NameInfo> aliases = new ArrayList<>();
        if (kind == EntityType.INDIVIDUAL) {
            name = personName(main);
            if (name.givenName() != null) {
                String turned = name.givenName() + " " + name.familyName();
                if (name.title() != null) {
                    turned += " " + name.title();
                }
                aliases.add(alias(turned));
            }
        } else {
            name = org(main);
        }
        for (int i = 1; i < parts.length; i++) {
            String a = parts[i].strip();
            if (!a.isEmpty()) {
                aliases.add(alias(a));
            }
        }

        List<Identifier> identifiers = new ArrayList<>();
        if (npi != null) {
            identifiers.add(
                    new Identifier(
                            IdentifierType.OTHER, npi, "US", "National Provider Identifier (NPI)"));
        }
        if (licence != null) {
            identifiers.add(
                    new Identifier(IdentifierType.OTHER, licence, "US", "New York licence number"));
        }
        StringBuilder remarks = new StringBuilder("Excluded from New York Medicaid");
        if (effective != null) {
            remarks.append(" from ").append(effective);
        }
        if (type != null) {
            remarks.append("; provider type: ").append(type);
        }
        return new SanctionedEntity(
                ids.next(listed, String.valueOf(effective), licence, npi),
                kind,
                ListSource.US_NY_OMIG_EXCLUSIONS,
                name,
                aliases,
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
                                "New York Medicaid exclusion (OMIG)",
                                ListSource.US_NY_OMIG_EXCLUSIONS)),
                effective == null ? null : effective.atStartOfDay(ZoneOffset.UTC).toInstant(),
                Instant.now(),
                Set.of(RiskTopic.DEBARMENT),
                List.of());
    }

    /**
     * Reads "LAST FIRST MIDDLE [JR] [MD]": the first word is the family name, a trailing credential
     * is dropped and a generational suffix is kept (in the title slot) for the alias.
     */
    static NameInfo personName(String listed) {
        List<String> tokens = new ArrayList<>(List.of(listed.split(" ")));
        while (tokens.size() > 1
                && CREDENTIALS.contains(tokens.get(tokens.size() - 1).replace(".", ""))) {
            tokens.remove(tokens.size() - 1);
        }
        String suffix = null;
        if (tokens.size() > 2
                && SUFFIXES.contains(tokens.get(tokens.size() - 1).replace(".", ""))) {
            suffix = tokens.remove(tokens.size() - 1);
        }
        String family = tokens.get(0);
        String given =
                tokens.size() > 1 ? String.join(" ", tokens.subList(1, tokens.size())) : null;
        StringBuilder full = new StringBuilder(family);
        if (given != null) {
            full.append(' ').append(given);
        }
        if (suffix != null) {
            full.append(' ').append(suffix);
        }
        return new NameInfo(
                full.toString(),
                given,
                family,
                null,
                suffix,
                NameType.PRIMARY,
                NameStrength.STRONG,
                ScriptType.LATIN);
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
