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
import java.util.HashMap;
import java.util.LinkedHashSet;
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
 * Fetches the list of Excluded or Terminated Montana Medicaid Providers published by the Montana
 * Department of Public Health and Human Services (DPHHS).
 *
 * <p>The department's page links one workbook with the provider's name, healthcare profession, NPI,
 * effective date and, in a column without a header, whether the record is an HHS-OIG exclusion or a
 * state termination. People are written "Last, First Middle", sometimes with a former surname in
 * brackets ("Towe (Lewis), Hilda S."), which becomes an alias. A row that holds only "a.k.a. ..."
 * adds an alias to the row above it. Names without a comma whose profession is a business (DME,
 * pharmacy, laboratory, practice, agency) are organisations. Ids are {@code us-mt-med-} plus a hash
 * of the name, date and NPI. Records are tagged {@link RiskTopic#DEBARMENT}.
 *
 * @see <a href="https://dphhs.mt.gov/MontanaHealthcarePrograms/TerminatedExcludedProviders">Montana
 *     DPHHS: excluded or terminated Montana Medicaid providers</a>
 */
public final class UsMtMedicaidExclusionsProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://dphhs.mt.gov/assets/DownloadExcludedorTerminatedProviderlistinExcel.xlsx";
    private static final String PROGRAM = "US-MT-MEDICAID-EXCLUSION";
    private static final DataFormatter FORMAT = new DataFormatter(Locale.ROOT);
    private static final String NAME_COLUMN = "terminated/excluded provider(s)";
    private static final Pattern AKA = Pattern.compile("(?i)^a\\.?k\\.?a\\.?\\s+(.+)$");
    private static final Pattern FORMER = Pattern.compile("^(.*?)\\s*\\(([^)]+)\\)\\s*$");
    private static final Pattern BUSINESS =
            Pattern.compile(
                    "(?i).*\\b(dme|pharmacy|laboratory|practice|agency|clinic|center|hospital)\\b.*");

    /** Creates a provider that reads the department's workbook. */
    public UsMtMedicaidExclusionsProvider() {
        super(ListSource.US_MT_MEDICAID_EXCLUSIONS, URI.create(DEFAULT_URL), "*/*");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the workbook URL
     * @param httpClient the HTTP client to use
     */
    public UsMtMedicaidExclusionsProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.US_MT_MEDICAID_EXCLUSIONS,
                uri,
                "*/*",
                httpClient,
                Duration.ofSeconds(120));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<Listed> listed = new ArrayList<>();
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
                String name = text(row, columns.get(NAME_COLUMN));
                if (name == null) {
                    continue;
                }
                Matcher aka = AKA.matcher(name);
                if (aka.matches()) {
                    if (!listed.isEmpty()) {
                        listed.get(listed.size() - 1)
                                .aliases()
                                .add(UsPaMedicheckProvider.turnRound(aka.group(1)));
                    }
                    continue;
                }
                Integer dateColumn = columns.get("effective date");
                Integer reasonColumn =
                        columns.getOrDefault("reason", dateColumn == null ? null : dateColumn + 1);
                listed.add(
                        new Listed(
                                name,
                                text(row, columns.get("healthcare profession")),
                                text(row, columns.get("npi")),
                                date(row, dateColumn),
                                text(row, reasonColumn),
                                new LinkedHashSet<>()));
            }
            if (columns == null) {
                throw new ListIngestionException(
                        "Montana Medicaid exclusion workbook has no 'Terminated/Excluded"
                                + " Provider(s)' header; the file changed",
                        ListSource.US_MT_MEDICAID_EXCLUSIONS);
            }
        } catch (ListIngestionException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new ListIngestionException(
                    "Failed to read Montana Medicaid exclusion workbook: " + e.getMessage(),
                    ListSource.US_MT_MEDICAID_EXCLUSIONS,
                    e);
        }
        StableIds ids = new StableIds("us-mt-med-");
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Listed l : listed) {
            entities.add(toEntity(l, ids));
        }
        return entities;
    }

    private record Listed(
            String name,
            String profession,
            String npi,
            LocalDate date,
            String reason,
            Set<String> aliases) {}

    private static SanctionedEntity toEntity(Listed l, StableIds ids) {
        boolean business =
                l.name().indexOf(',') < 0
                        && l.profession() != null
                        && BUSINESS.matcher(l.profession()).matches();
        Set<String> aliases = new LinkedHashSet<>();
        NameInfo name;
        if (business) {
            name =
                    new NameInfo(
                            l.name(),
                            null,
                            null,
                            null,
                            null,
                            NameType.PRIMARY,
                            NameStrength.STRONG,
                            ScriptType.LATIN);
        } else {
            String listedName = l.name();
            String family = null;
            String given = null;
            int comma = listedName.indexOf(',');
            if (comma > 0 && listedName.indexOf(',', comma + 1) < 0) {
                family = listedName.substring(0, comma).strip();
                given = listedName.substring(comma + 1).strip();
                Matcher former = FORMER.matcher(family);
                if (former.matches()) {
                    family = former.group(1).strip();
                    aliases.add(given + " " + former.group(2).strip());
                }
            }
            String full = family != null ? given + " " + family : listedName;
            name =
                    new NameInfo(
                            full,
                            given,
                            family,
                            null,
                            null,
                            NameType.PRIMARY,
                            NameStrength.STRONG,
                            ScriptType.LATIN);
        }
        aliases.addAll(l.aliases());
        aliases.remove(name.fullName());
        List<NameInfo> akas = new ArrayList<>();
        for (String a : aliases) {
            akas.add(
                    new NameInfo(
                            a,
                            null,
                            null,
                            null,
                            null,
                            NameType.AKA,
                            NameStrength.STRONG,
                            ScriptType.LATIN));
        }
        List<Identifier> identifiers = new ArrayList<>();
        if (l.npi() != null) {
            identifiers.add(
                    new Identifier(
                            IdentifierType.OTHER,
                            l.npi(),
                            "US",
                            "National Provider Identifier (NPI)"));
        }
        StringBuilder remarks = new StringBuilder("Excluded or terminated by Montana Medicaid");
        if (l.date() != null) {
            remarks.append(" from ").append(l.date());
        }
        if (l.reason() != null) {
            remarks.append("; basis: ").append(l.reason());
        }
        if (l.profession() != null) {
            remarks.append("; profession: ").append(l.profession());
        }
        return new SanctionedEntity(
                ids.next(l.name(), String.valueOf(l.date()), l.npi()),
                business ? EntityType.ENTITY : EntityType.INDIVIDUAL,
                ListSource.US_MT_MEDICAID_EXCLUSIONS,
                name,
                akas,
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
                                "Montana Medicaid excluded or terminated provider",
                                ListSource.US_MT_MEDICAID_EXCLUSIONS)),
                l.date() == null ? null : l.date().atStartOfDay(ZoneOffset.UTC).toInstant(),
                Instant.now(),
                Set.of(RiskTopic.DEBARMENT),
                List.of());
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

    private static String text(Row row, Integer index) {
        if (index == null) {
            return null;
        }
        Cell cell = row.getCell(index);
        if (cell == null) {
            return null;
        }
        String value =
                FORMAT.formatCellValue(cell)
                        .replace('\u00a0', ' ')
                        .replace('\u2019', '\'')
                        .replaceAll("\\s+", " ")
                        .strip();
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
