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
 * Fetches the South Carolina List of Sanctioned Individuals/Entities: people and businesses the
 * South Carolina Department of Health and Human Services (SCDHHS) lists as excluded from or
 * terminated for cause in the state's Medicaid program.
 *
 * <p>The SCDHHS fraud, waste and abuse page links a workbook whose name carries the date it was
 * updated ("11 30 2026 SC Medicaid Sanctioned Individual.xlsx"), so the page is read first and its
 * sanctioned-list link is downloaded. The sheet has an update line and a title, then the name, NPI
 * ("Not Found" when there is none, several separated by commas for some providers), city, state,
 * ZIP, last known profession or provider type, the action (excluded or terminated for cause) and
 * the action date. Names written "Last, First" without a company word (LLC, Inc...) are people; the
 * rest are businesses. Parts after "aka", "dba" or "f/k/a" become aliases. A provider listed once
 * per provider type is one record. The ZIP code is not read. Ids are {@code us-sc-med-} plus a hash
 * of the name and NPI. Records are tagged {@link RiskTopic#DEBARMENT}.
 *
 * @see <a href="https://www.scdhhs.gov/fraud">SCDHHS: fraud, waste and abuse</a>
 */
public final class UsScMedicaidExclusionsProvider extends AbstractListProvider {

    private static final String DEFAULT_PAGE = "https://www.scdhhs.gov/fraud";
    private static final String PROGRAM = "US-SC-MEDICAID-SANCTION";
    private static final String NAME_COLUMN = "individual//entity";
    private static final DataFormatter FORMAT = new DataFormatter(Locale.ROOT);
    private static final Pattern LIST_LINK =
            Pattern.compile("href=\"([^\"]*Sanctioned[^\"]*\\.xlsx)\"", Pattern.CASE_INSENSITIVE);
    private static final Pattern ALIAS =
            Pattern.compile("\\s+(?:aka|a/k/a|dba|d/b/a|f/k/a)\\s+", Pattern.CASE_INSENSITIVE);
    private static final Pattern COMPANY =
            Pattern.compile(
                    "\\b(LLC|LLP|PLLC|INC|P\\. ?C|PC|PA|CORP|CO|COMPANY|LAB|LABS|LABORATORY"
                            + "|LABORATORIES|CENTER|SERVICES|SERVICE|ASSOCIATES|PHARMACY|CLINIC"
                            + "|COUNSELING)\\b",
                    Pattern.CASE_INSENSITIVE);
    private static final Pattern NPI = Pattern.compile("(?<!\\d)\\d{10}(?!\\d)");
    private static final Pattern PARENTHESES = Pattern.compile("\\s*\\(([^)]*)\\)");
    private static final Set<String> SUFFIXES = Set.of("JR", "SR", "II", "III", "IV");
    private static final Set<String> CREDENTIALS =
            Set.of("MD", "DO", "DDS", "DMD", "DC", "DPM", "PHD", "RN", "LPN", "NP", "PA");
    private static final List<DateTimeFormatter> DATES =
            List.of(DateTimeFormatter.ofPattern("M/d/yyyy"), DateTimeFormatter.ofPattern("M/d/yy"));

    private final URI pageUri;

    /** Creates a provider that reads the SCDHHS fraud page and the workbook it links. */
    public UsScMedicaidExclusionsProvider() {
        super(ListSource.US_SC_MEDICAID_EXCLUSIONS, URI.create(DEFAULT_PAGE), "*/*");
        this.pageUri = URI.create(DEFAULT_PAGE);
    }

    /**
     * Creates a provider with a custom page URI and HTTP client (for testing).
     *
     * @param pageUri the page that links the workbook
     * @param httpClient the HTTP client to use
     */
    public UsScMedicaidExclusionsProvider(URI pageUri, HttpClient httpClient) {
        super(
                ListSource.US_SC_MEDICAID_EXCLUSIONS,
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
            throw new IOException("SCDHHS fraud page failed [status=" + page.statusCode() + "]");
        }
        String link = listLink(new String(page.body(), StandardCharsets.UTF_8));
        if (link == null) {
            throw new IOException("SCDHHS fraud page no longer links a sanctioned-provider list");
        }
        URI file = pageUri.resolve(link.replace(" ", "%20"));
        log.info("SCDHHS sanctioned list file [uri={}]", file);
        return HttpRequest.newBuilder(file)
                .timeout(Duration.ofSeconds(90))
                .header("User-Agent", "sieve-aml/1.0")
                .header("Accept", "*/*")
                .GET()
                .build();
    }

    /** The first sanctioned-list workbook link on the page, or {@code null}. */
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
                    if (header.containsKey(NAME_COLUMN)) {
                        columns = header;
                    }
                    continue;
                }
                String name = text(row, columns.get(NAME_COLUMN));
                if (name == null) {
                    continue;
                }
                String npi = text(row, columns.get("npi"));
                if (npi != null && !npi.matches(".*\\d.*")) {
                    npi = null;
                }
                String type = text(row, columns.get("last known profession/provider type"));
                String key = name.toUpperCase(Locale.ROOT) + "|" + npi;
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
                byKey.put(
                        key,
                        new Listed(
                                name,
                                npi,
                                text(row, columns.get("city")),
                                text(row, columns.get("state")),
                                text(row, columns.get("excluded/terminated")),
                                date(row, columns.get("action date")),
                                types));
            }
            if (columns == null) {
                throw new ListIngestionException(
                        "SCDHHS sanctioned workbook has no 'Individual//Entity' header; the file"
                                + " changed",
                        ListSource.US_SC_MEDICAID_EXCLUSIONS);
            }
        } catch (ListIngestionException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new ListIngestionException(
                    "Failed to read SCDHHS sanctioned workbook: " + e.getMessage(),
                    ListSource.US_SC_MEDICAID_EXCLUSIONS,
                    e);
        }
        StableIds ids = new StableIds("us-sc-med-");
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Listed l : byKey.values()) {
            entities.add(toEntity(l, ids));
        }
        return entities;
    }

    private record Listed(
            String name,
            String npi,
            String city,
            String state,
            String action,
            LocalDate date,
            Set<String> types) {}

    private static SanctionedEntity toEntity(Listed l, StableIds ids) {
        String[] parts = ALIAS.split(l.name());
        NameInfo name = parse(parts[0].strip(), NameType.PRIMARY);
        List<NameInfo> aliases = new ArrayList<>();
        for (int i = 1; i < parts.length; i++) {
            String alias = parts[i].strip();
            if (!alias.isEmpty()) {
                aliases.add(
                        new NameInfo(
                                alias,
                                null,
                                null,
                                null,
                                null,
                                NameType.AKA,
                                NameStrength.STRONG,
                                ScriptType.LATIN));
            }
        }
        Matcher nick = PARENTHESES.matcher(parts[0]);
        while (nick.find() && name.givenName() != null) {
            String given = nick.group(1).strip();
            if (!given.isEmpty()) {
                aliases.add(
                        new NameInfo(
                                given + " " + name.familyName(),
                                given,
                                name.familyName(),
                                null,
                                null,
                                NameType.AKA,
                                NameStrength.WEAK,
                                ScriptType.LATIN));
            }
        }
        List<Identifier> identifiers = new ArrayList<>();
        if (l.npi() != null) {
            Matcher npi = NPI.matcher(l.npi());
            boolean found = false;
            while (npi.find()) {
                found = true;
                identifiers.add(
                        new Identifier(
                                IdentifierType.OTHER,
                                npi.group(),
                                "US",
                                "National Provider Identifier (NPI)"));
            }
            if (!found) {
                identifiers.add(
                        new Identifier(IdentifierType.OTHER, l.npi(), "US", "NPI (as listed)"));
            }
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
                new StringBuilder(l.action() == null ? "Sanctioned" : l.action())
                        .append(" by South Carolina Medicaid (SCDHHS)");
        if (l.date() != null) {
            remarks.append(" from ").append(l.date());
        }
        if (!l.types().isEmpty()) {
            remarks.append("; provider type: ").append(String.join(", ", l.types()));
        }
        return new SanctionedEntity(
                ids.next(l.name(), l.npi()),
                name.givenName() != null ? EntityType.INDIVIDUAL : EntityType.ENTITY,
                ListSource.US_SC_MEDICAID_EXCLUSIONS,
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
                                "South Carolina Medicaid excluded or terminated provider",
                                ListSource.US_SC_MEDICAID_EXCLUSIONS)),
                l.date() == null ? null : l.date().atStartOfDay(ZoneOffset.UTC).toInstant(),
                Instant.now(),
                Set.of(RiskTopic.DEBARMENT),
                List.of());
    }

    /**
     * Reads "Last, First M" (also "Last, Jr., First", "Last, First, III" and "Last, MD, First") as
     * a person, without credentials and with the suffix at the end; anything else as a business.
     */
    static NameInfo parse(String listed, NameType type) {
        String plain = PARENTHESES.matcher(listed).replaceAll("").replaceAll("\\s+", " ").strip();
        String[] parts = plain.split(",");
        if (parts.length >= 2 && !COMPANY.matcher(plain).find()) {
            String family = parts[0].strip();
            List<String> given = new ArrayList<>();
            List<String> suffix = new ArrayList<>();
            for (int i = 1; i < parts.length; i++) {
                for (String token : parts[i].strip().split(" ")) {
                    String norm = token.toUpperCase(Locale.ROOT).replace(".", "");
                    if (token.isEmpty() || CREDENTIALS.contains(norm)) {
                        continue;
                    }
                    if (SUFFIXES.contains(norm)) {
                        suffix.add(token);
                    } else {
                        given.add(token);
                    }
                }
            }
            if (!given.isEmpty() && !family.isEmpty()) {
                String givenName = String.join(" ", given);
                String suffixText = suffix.isEmpty() ? null : String.join(" ", suffix);
                return new NameInfo(
                        givenName + " " + family + (suffixText == null ? "" : " " + suffixText),
                        givenName,
                        family,
                        null,
                        suffixText,
                        type,
                        NameStrength.STRONG,
                        ScriptType.LATIN);
            }
        }
        return new NameInfo(
                listed, null, null, null, null, type, NameStrength.STRONG, ScriptType.LATIN);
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
