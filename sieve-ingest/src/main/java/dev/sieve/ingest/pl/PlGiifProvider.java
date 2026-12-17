package dev.sieve.ingest.pl;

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
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.StableIds;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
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
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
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
 * Fetches Poland's national list of people and entities under special restrictive measures, kept by
 * the General Inspector of Financial Information (GIIF) at the Ministry of Finance under art.
 * 118(1)(2) of the Act of 1 March 2018 on countering money laundering and terrorist financing.
 *
 * <p>The ministry's page links the list as an XLSX attachment whose address changes with each
 * update, so the provider reads the page first and follows the link labelled as the xlsx version.
 * The page's other lists, under art. 118(1)(1), are the UN ISIL/Al-Qaida and Taliban lists, which
 * Sieve already loads from the UN, and are not read here. Rows with a removal date are left out.
 * Ids are {@code pl-giif-} followed by a hash of the name, because row numbers are positions.
 *
 * @see <a href="https://www.gov.pl/web/finanse">Ministry of Finance</a>
 */
public final class PlGiifProvider extends AbstractListProvider {

    /** The ministry page that links the current list. */
    public static final String DEFAULT_URL =
            "https://www.gov.pl/web/finanse/lista-osob-i-podmiotow-wobec-ktorych-stosuje-sie-"
                    + "szczegolne-srodki-ograniczajace-na-podstawie-art-118-ustawy-z-dnia-1-marca-"
                    + "2018-r-o-przeciwdzialaniu-praniu-pieniedzy-i-finansowaniu-terroryzmu";

    private static final String PROGRAM_CODE = "PL GIIF art. 118(1)(2)";
    private static final String PROGRAM_NAME =
            "Polish national list of special restrictive measures (AML/CFT Act, art. 118(1)(2))";

    private static final Pattern LINK =
            Pattern.compile(
                    "<a[^>]*href=\"(/attachment/[^\"]+)\"[^>]*aria-label=\"([^\"]*)\"",
                    Pattern.CASE_INSENSITIVE);
    private static final Pattern DATE = Pattern.compile("(\\d{1,2})\\.(\\d{1,2})\\.(\\d{4})");
    private static final Pattern YEAR = Pattern.compile("\\b(\\d{4})\\b");
    private static final Pattern ITEM = Pattern.compile("(?m)^\\s*[a-z]\\)\\s*");
    private static final DataFormatter FORMAT = new DataFormatter(Locale.ROOT);

    /** Creates a provider that reads the ministry page. */
    public PlGiifProvider() {
        super(ListSource.PL_GIIF, URI.create(DEFAULT_URL), "*/*");
    }

    /**
     * Creates a provider with a custom page URI and HTTP client (for testing).
     *
     * @param pageUri the page that links the workbook
     * @param httpClient the HTTP client to use for requests
     */
    public PlGiifProvider(URI pageUri, HttpClient httpClient) {
        super(ListSource.PL_GIIF, pageUri, "*/*", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        HttpResponse<String> page =
                client.send(
                        HttpRequest.newBuilder(sourceUri())
                                .timeout(Duration.ofSeconds(60))
                                .header("Accept", "text/html")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (page.statusCode() != 200) {
            throw new IOException("PL GIIF page answered " + page.statusCode());
        }
        URI workbook =
                xlsxLink(page.body(), sourceUri())
                        .orElseThrow(() -> new IOException("PL GIIF page has no xlsx list link"));
        log.info("PL GIIF workbook found [uri={}]", workbook);
        return builder.uri(workbook).GET().build();
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    /**
     * Finds the attachment the page labels as the xlsx version of the art. 118(1)(2) list.
     *
     * @param html the ministry page
     * @param base the page address, to resolve the relative link
     * @return the workbook address, or empty when the page has no such link
     */
    static Optional<URI> xlsxLink(String html, URI base) {
        Matcher m = LINK.matcher(html);
        while (m.find()) {
            String label = m.group(2).replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
            if (label.contains("xlsx") && label.contains("pkt 2")) {
                return Optional.of(base.resolve(m.group(1)));
            }
        }
        return Optional.empty();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        List<SanctionedEntity> entities = new ArrayList<>();
        StableIds ids = new StableIds("pl-giif-");
        Instant now = Instant.now();
        boolean sawHeader = false;
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(responseBody))) {
            Sheet sheet = workbook.getSheetAt(0);
            Map<String, Integer> columns = null;
            for (Row row : sheet) {
                if (columns == null) {
                    Map<String, Integer> header = header(row);
                    if (header.containsKey("imiona i nazwiska")) {
                        columns = header;
                        sawHeader = true;
                    }
                    continue;
                }
                SanctionedEntity entity = toEntity(new Cells(row, columns), ids, now);
                if (entity != null) {
                    entities.add(entity);
                }
            }
        } catch (Exception e) {
            throw new ListIngestionException(
                    "Failed to read the Polish GIIF workbook: " + e.getMessage(),
                    ListSource.PL_GIIF,
                    e);
        }
        if (!sawHeader) {
            throw new ListIngestionException(
                    "The Polish GIIF workbook has no 'Imiona i nazwiska' column",
                    ListSource.PL_GIIF);
        }
        return entities;
    }

    private static SanctionedEntity toEntity(Cells c, StableIds ids, Instant now) {
        String raw = c.get("imiona i nazwiska");
        if (raw == null || c.get("data wykreślenia z listy") != null) {
            return null;
        }
        String name = raw.replaceAll("\\s*\\([^)]*\\)\\s*$", "").strip();
        String family = null;
        Matcher paren = Pattern.compile("\\(([^)]+)\\)\\s*$").matcher(raw);
        if (paren.find()) {
            family = paren.group(1).strip();
        }
        NameInfo primary =
                new NameInfo(
                        name,
                        null,
                        family,
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        null);

        Set<String> aliasNames = new LinkedHashSet<>();
        aliasNames.addAll(items(c.get("pisownia oryginalna")));
        aliasNames.addAll(items(c.get("pseudonim")));
        aliasNames.removeIf(a -> a.equalsIgnoreCase(name));
        List<NameInfo> aliases = new ArrayList<>();
        for (String alias : aliasNames) {
            aliases.add(new NameInfo(alias, null, null, null, null, NameType.AKA, null, null));
        }

        List<LocalDate> dobs = new ArrayList<>();
        for (String d : items(c.get("data urodzenia"))) {
            LocalDate dob = date(d);
            if (dob != null) {
                dobs.add(dob);
            }
        }
        List<String> places = items(c.get("miejsce urodzenia"));
        List<String> nationalities = items(c.get("obywatelstwo"));

        List<Identifier> identifiers = new ArrayList<>();
        for (String doc : items(c.get("rodzaj i nr dokumentu stwierdzającego tożsamość"))) {
            IdentifierType type =
                    doc.toLowerCase(Locale.ROOT).contains("paszport")
                            ? IdentifierType.PASSPORT
                            : IdentifierType.NATIONAL_ID;
            identifiers.add(new Identifier(type, doc, null, null));
        }

        StringJoiner remarks = new StringJoiner("\n");
        for (String info : items(c.get("inne informacje"))) {
            remarks.add(info);
        }
        String reason = c.get("uzasadnienie wpisu na listę");
        if (reason != null) {
            remarks.add(
                    "Listing basis: "
                            + reason.replaceFirst("(?i)^link do decyzji\\s*", "GIIF decision "));
        }
        LocalDate listed = date(c.get("data umieszczenia na liście"));

        return new SanctionedEntity(
                ids.next(name),
                EntityType.INDIVIDUAL,
                ListSource.PL_GIIF,
                primary,
                aliases,
                List.of(),
                identifiers,
                nationalities,
                List.of(),
                dobs,
                places,
                remarks.length() == 0 ? null : remarks.toString(),
                List.of(new SanctionsProgram(PROGRAM_CODE, PROGRAM_NAME, ListSource.PL_GIIF)),
                listed == null ? null : listed.atStartOfDay(ZoneOffset.UTC).toInstant(),
                now,
                Set.of(RiskTopic.SANCTION),
                List.of());
    }

    /**
     * Splits a cell into its items, which the list writes as {@code a) ...}, {@code b) ...} on
     * separate lines, or as one plain value.
     *
     * @param value the cell text, may be {@code null}
     * @return the items in order, without blanks or repeats
     */
    static List<String> items(String value) {
        if (value == null) {
            return List.of();
        }
        Set<String> parts = new LinkedHashSet<>();
        for (String part : ITEM.split(value)) {
            for (String line : part.split("\\n")) {
                String p = line.strip().replaceAll("[;,\\s]+$", "");
                if (!p.isEmpty() && !p.equals("-")) {
                    parts.add(p);
                }
            }
        }
        return List.copyOf(parts);
    }

    /**
     * Reads a date written as {@code dd.mm.yyyy r.} or as a year alone ({@code 1991 r.}), which is
     * taken as 1 January.
     *
     * @param value the cell text, may be {@code null}
     * @return the date, or {@code null} when none can be read
     */
    static LocalDate date(String value) {
        if (value == null) {
            return null;
        }
        try {
            Matcher full = DATE.matcher(value);
            if (full.find()) {
                return LocalDate.of(
                        Integer.parseInt(full.group(3)),
                        Integer.parseInt(full.group(2)),
                        Integer.parseInt(full.group(1)));
            }
            Matcher year = YEAR.matcher(value);
            if (year.find()) {
                return LocalDate.of(Integer.parseInt(year.group(1)), 1, 1);
            }
        } catch (DateTimeException e) {
            return null;
        }
        return null;
    }

    private static Map<String, Integer> header(Row row) {
        Map<String, Integer> columns = new HashMap<>();
        for (Cell cell : row) {
            String label = text(cell);
            if (label != null) {
                columns.putIfAbsent(
                        label.replaceAll("\\s+", " ").strip().toLowerCase(Locale.ROOT),
                        cell.getColumnIndex());
            }
        }
        return columns;
    }

    private static String text(Cell cell) {
        if (cell == null) {
            return null;
        }
        String value;
        if (cell.getCellType() == CellType.NUMERIC && DateUtil.isCellDateFormatted(cell)) {
            LocalDate d = cell.getLocalDateTimeCellValue().toLocalDate();
            value =
                    String.format(
                            Locale.ROOT,
                            "%02d.%02d.%d",
                            d.getDayOfMonth(),
                            d.getMonthValue(),
                            d.getYear());
        } else {
            value = FORMAT.formatCellValue(cell);
        }
        value = value.replace('\t', ' ').strip();
        return value.isEmpty() ? null : value;
    }

    /** One sheet row read by header label. */
    private record Cells(Row row, Map<String, Integer> columns) {
        String get(String label) {
            Integer index = columns.get(label);
            return index == null ? null : text(row.getCell(index));
        }
    }
}
