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
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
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
 * Fetches the Missouri Medicaid Audit and Compliance (MMAC) sanction list: providers terminated
 * from the Missouri Medicaid program, with the reason.
 *
 * <p>MMAC's provider-sanctions page links a workbook whose name carries the month it runs to
 * ("MMAC-Sanction-List-2026-10-31.xlsx"), so the page is read first and its first sanction-list
 * link is downloaded. The sheet has a title row, then provider name, NPI, termination date, letter
 * date, provider type or specialty, licence number and termination reason. Names written "LAST,
 * FIRST M" are people; the rest are businesses. A provider listed once per specialty is one record.
 * Ids are {@code us-mo-med-} plus a hash of the name and NPI. Records are tagged {@link
 * RiskTopic#DEBARMENT}.
 *
 * @see <a href="https://mmac.mo.gov/providers/provider-sanctions/">MMAC: provider sanctions</a>
 */
public final class UsMoMedicaidSanctionsProvider extends AbstractListProvider {

    private static final String DEFAULT_PAGE = "https://mmac.mo.gov/providers/provider-sanctions/";
    private static final String PROGRAM = "US-MO-MEDICAID-SANCTION";
    private static final DataFormatter FORMAT = new DataFormatter(Locale.ROOT);
    private static final Pattern LIST_LINK =
            Pattern.compile(
                    "href=\"([^\"]*Sanction-List[^\"]*\\.xlsx)\"", Pattern.CASE_INSENSITIVE);
    private static final Pattern COMPANY =
            Pattern.compile(
                    "\\b(LLC|INC|PC|CORP|CO|LAB|LABS|CENTER|SERVICES|CARE|HOSPICE|COUNSELING|CLINIC)\\b");
    private static final Set<String> SUFFIXES = Set.of("JR", "SR", "II", "III", "IV");
    private static final Set<String> CREDENTIALS = Set.of("MD", "DO", "DDS", "DPM", "PHD");
    private static final List<DateTimeFormatter> DATES =
            List.of(
                    DateTimeFormatter.ofPattern("MM/dd/yy"),
                    DateTimeFormatter.ofPattern("M/d/yyyy"));

    private final URI pageUri;

    /** Creates a provider that reads MMAC's provider-sanctions page and the workbook it links. */
    public UsMoMedicaidSanctionsProvider() {
        super(ListSource.US_MO_MEDICAID_SANCTIONS, URI.create(DEFAULT_PAGE), "*/*");
        this.pageUri = URI.create(DEFAULT_PAGE);
    }

    /**
     * Creates a provider with a custom page URI and HTTP client (for testing).
     *
     * @param pageUri the page that links the workbook
     * @param httpClient the HTTP client to use
     */
    public UsMoMedicaidSanctionsProvider(URI pageUri, HttpClient httpClient) {
        super(
                ListSource.US_MO_MEDICAID_SANCTIONS,
                pageUri,
                "*/*",
                httpClient,
                Duration.ofSeconds(120));
        this.pageUri = pageUri;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        HttpResponse<byte[]> page =
                client.send(
                        HttpRequest.newBuilder(pageUri)
                                .timeout(Duration.ofSeconds(60))
                                .header("User-Agent", "sieve-aml/1.0")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (page.statusCode() != 200) {
            throw new IOException(
                    "MMAC provider-sanctions page failed [status=" + page.statusCode() + "]");
        }
        String link = listLink(new String(page.body(), StandardCharsets.UTF_8));
        if (link == null) {
            throw new IOException("MMAC provider-sanctions page no longer links a sanction list");
        }
        URI file = pageUri.resolve(link.replace(" ", "%20"));
        log.info("MMAC sanction list file [uri={}]", file);
        return HttpRequest.newBuilder(file)
                .timeout(Duration.ofSeconds(90))
                .header("User-Agent", "sieve-aml/1.0")
                .header("Accept", "*/*")
                .GET()
                .build();
    }

    /** The first sanction-list workbook link on the page, or {@code null}. */
    static String listLink(String html) {
        Matcher m = LIST_LINK.matcher(html);
        return m.find() ? m.group(1) : null;
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        Map<String, Listed> byKey = new LinkedHashMap<>();
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(body))) {
            Sheet sheet = workbook.getSheetAt(0);
            Map<String, Integer> columns = null;
            for (Row row : sheet) {
                if (columns == null) {
                    Map<String, Integer> header = header(row);
                    if (header.containsKey("provider name")) {
                        columns = header;
                    }
                    continue;
                }
                String name = text(row, columns.get("provider name"));
                if (name == null) {
                    continue;
                }
                String npi = text(row, columns.get("npi"));
                String type = text(row, columns.get("prov type/specialty"));
                String key = name + "|" + npi;
                Listed existing = byKey.get(key);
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
                String licence = text(row, columns.get("license #"));
                byKey.put(
                        key,
                        new Listed(
                                name,
                                npi,
                                licence == null || licence.equalsIgnoreCase("N/A") ? null : licence,
                                date(row, columns.get("term date")),
                                text(row, columns.get("termination reason")),
                                types));
            }
            if (columns == null) {
                throw new ListIngestionException(
                        "MMAC sanction workbook has no PROVIDER NAME header; the file changed",
                        ListSource.US_MO_MEDICAID_SANCTIONS);
            }
        } catch (ListIngestionException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new ListIngestionException(
                    "Failed to read MMAC sanction workbook: " + e.getMessage(),
                    ListSource.US_MO_MEDICAID_SANCTIONS,
                    e);
        }
        StableIds ids = new StableIds("us-mo-med-");
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Listed l : byKey.values()) {
            entities.add(toEntity(l, ids));
        }
        return entities;
    }

    private record Listed(
            String name,
            String npi,
            String licence,
            LocalDate date,
            String reason,
            Set<String> types) {}

    private static SanctionedEntity toEntity(Listed l, StableIds ids) {
        NameInfo name = parse(l.name());
        List<Identifier> identifiers = new ArrayList<>();
        if (l.npi() != null) {
            identifiers.add(
                    new Identifier(
                            IdentifierType.OTHER,
                            l.npi(),
                            "US",
                            "National Provider Identifier (NPI)"));
        }
        if (l.licence() != null) {
            identifiers.add(
                    new Identifier(IdentifierType.OTHER, l.licence(), "US", "Licence number"));
        }
        StringBuilder remarks = new StringBuilder("Terminated by Missouri Medicaid (MMAC)");
        if (l.date() != null) {
            remarks.append(" from ").append(l.date());
        }
        if (l.reason() != null) {
            remarks.append("; reason: ").append(l.reason());
        }
        if (!l.types().isEmpty()) {
            remarks.append("; provider type: ").append(String.join(", ", l.types()));
        }
        return new SanctionedEntity(
                ids.next(l.name(), l.npi()),
                name.givenName() != null ? EntityType.INDIVIDUAL : EntityType.ENTITY,
                ListSource.US_MO_MEDICAID_SANCTIONS,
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
                                "Missouri Medicaid sanctioned provider",
                                ListSource.US_MO_MEDICAID_SANCTIONS)),
                l.date() == null ? null : l.date().atStartOfDay(ZoneOffset.UTC).toInstant(),
                Instant.now(),
                Set.of(RiskTopic.DEBARMENT),
                List.of());
    }

    /** Reads "LAST, FIRST M" (also "LAST, III, FIRST" and "LAST, FIRST, DO") as a person. */
    static NameInfo parse(String listed) {
        String[] parts = listed.split(",");
        if (parts.length >= 2 && !COMPANY.matcher(listed).find()) {
            String family = parts[0].strip();
            String given;
            String suffix = null;
            if (parts.length == 3 && SUFFIXES.contains(norm(parts[1]))) {
                suffix = parts[1].strip();
                given = parts[2].strip();
            } else if (parts.length == 3 && CREDENTIALS.contains(norm(parts[2]))) {
                given = parts[1].strip();
            } else if (parts.length == 2) {
                given = parts[1].strip();
                String[] tokens = given.split(" ");
                if (tokens.length > 1 && SUFFIXES.contains(norm(tokens[tokens.length - 1]))) {
                    suffix = tokens[tokens.length - 1];
                    given = given.substring(0, given.lastIndexOf(' ')).strip();
                }
            } else {
                given = null;
            }
            if (given != null && !given.isEmpty()) {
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

    private static String norm(String token) {
        return token.strip().toUpperCase(Locale.ROOT).replace(".", "");
    }

    private static Map<String, Integer> header(Row row) {
        Map<String, Integer> header = new HashMap<>();
        for (Cell cell : row) {
            String value = FORMAT.formatCellValue(cell).strip().toLowerCase(Locale.ROOT);
            if (!value.isEmpty()) {
                header.putIfAbsent(value, cell.getColumnIndex());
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
                FORMAT.formatCellValue(cell).replace('\u00a0', ' ').replaceAll("\\s+", " ").strip();
        return value.isEmpty() ? null : value;
    }

    private static LocalDate date(Row row, Integer index) {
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
        String value = text(row, index);
        if (value == null) {
            return null;
        }
        for (DateTimeFormatter f : DATES) {
            try {
                return LocalDate.parse(value, f);
            } catch (DateTimeParseException e) {
                // try the next layout
            }
        }
        return null;
    }
}
