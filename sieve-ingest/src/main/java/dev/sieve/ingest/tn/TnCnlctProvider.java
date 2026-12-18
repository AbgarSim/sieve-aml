package dev.sieve.ingest.tn;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
import dev.sieve.core.model.EntityType;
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
import java.net.URLEncoder;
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
import java.util.List;
import java.util.Locale;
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
 * Fetches Tunisia's national list of persons, organisations and entities linked to terrorist
 * crimes, kept by the National Counter-Terrorism Commission (CNLCT) under Organic Law 2015-26.
 *
 * <p>The commission's national-list page links every published version as Excel and PDF files,
 * newest first, under names that change with each update; the provider reads the page and takes the
 * first Excel link. The workbook is in Arabic, one row per person with given names and patronymic,
 * family name, date and place of birth, address, nationality, the grounds for listing, the listing
 * and renewal decisions and additional information (mother's name, organisation). National ID card
 * numbers are published masked and are left out. Each row becomes one entity tagged {@link
 * RiskTopic#SANCTION}; the list carries no stable reference, so ids are {@code tn-cnlct-} plus a
 * hash of name and date of birth.
 *
 * @see <a href="https://www.cnlct.tn/?page_id=2559">CNLCT: national list</a>
 */
public final class TnCnlctProvider extends AbstractListProvider {

    private static final String DEFAULT_PAGE = "https://www.cnlct.tn/?page_id=2559";
    private static final String PROGRAM = "TN-CNLCT";

    private static final Pattern XLSX = Pattern.compile("(?i)href=\"([^\"]+\\.xlsx)\"");
    private static final Pattern YMD =
            Pattern.compile("(\\d{4})\\s*/\\s*(\\d{1,2})\\s*/\\s*(\\d{1,2})");
    private static final Pattern DMY =
            Pattern.compile("(\\d{1,2})\\s*/\\s*(\\d{1,2})\\s*/\\s*(\\d{4})");

    /** The place after the date, written {@code بتونس} ("in Tunis"). */
    private static final Pattern PLACE = Pattern.compile("\\d\\s*(?:ب|في\\s+)(\\S.*)$");

    private static final Pattern BULLET = Pattern.compile("\\s*[•*]+\\s*");

    /** A masked national ID card number, such as {@code ***05226} or {@code 731*****}. */
    private static final Pattern MASKED_ID =
            Pattern.compile("(?:ب\\s*\\.?\\s*ت\\s*\\.?\\s*و|^)[^\\n•*]*\\d*\\*{3,}\\d*[^\\n•]*");

    private static final DataFormatter FORMAT = new DataFormatter(Locale.ROOT);

    private final URI pageUri;

    /** Creates a provider that reads the commission's national-list page. */
    public TnCnlctProvider() {
        super(ListSource.TN_CNLCT, URI.create(DEFAULT_PAGE), "*/*");
        this.pageUri = URI.create(DEFAULT_PAGE);
    }

    /**
     * Creates a provider with a custom page URI and HTTP client (for testing).
     *
     * @param pageUri the page that links the Excel files
     * @param httpClient the HTTP client to use
     */
    public TnCnlctProvider(URI pageUri, HttpClient httpClient) {
        super(ListSource.TN_CNLCT, pageUri, "*/*", httpClient, Duration.ofSeconds(90));
        this.pageUri = pageUri;
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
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
                    "CNLCT national-list page failed [status=" + page.statusCode() + "]");
        }
        String link = latestExcel(new String(page.body(), StandardCharsets.UTF_8));
        if (link == null) {
            throw new IOException("CNLCT national-list page no longer links an Excel file");
        }
        URI file = pageUri.resolve(encodePath(link));
        log.info("CNLCT national list file [uri={}]", file);
        return HttpRequest.newBuilder(file)
                .timeout(Duration.ofSeconds(90))
                .header("User-Agent", "sieve-aml/1.0")
                .header("Accept", "*/*")
                .GET()
                .build();
    }

    /** The first Excel link on the page, which is the newest version of the list. */
    static String latestExcel(String html) {
        Matcher m = XLSX.matcher(html);
        return m.find() ? m.group(1) : null;
    }

    /** Percent-encodes the non-ASCII characters of a link and collapses doubled slashes. */
    static String encodePath(String link) {
        String l = link.replaceAll("(?<!:)/{2,}", "/");
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < l.length(); ) {
            int cp = l.codePointAt(i);
            String ch = new String(Character.toChars(cp));
            if (cp < 128 && cp != ' ') {
                out.append(ch);
            } else {
                out.append(URLEncoder.encode(ch, StandardCharsets.UTF_8).replace("+", "%20"));
            }
            i += Character.charCount(cp);
        }
        return out.toString();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        List<SanctionedEntity> entities = new ArrayList<>();
        StableIds ids = new StableIds("tn-cnlct-");
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(responseBody))) {
            Sheet sheet = workbook.getSheetAt(0);
            boolean header = false;
            for (Row row : sheet) {
                if (!header) {
                    header = FORMAT.formatCellValue(row.getCell(1)).contains("الإسم");
                    continue;
                }
                SanctionedEntity entity = parseRow(row, ids);
                if (entity != null) {
                    entities.add(entity);
                }
            }
            if (!header) {
                throw new ListIngestionException(
                        "CNLCT workbook has no name header row; the layout changed",
                        ListSource.TN_CNLCT);
            }
        } catch (ListIngestionException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new ListIngestionException(
                    "Failed to read CNLCT workbook: " + e.getMessage(), ListSource.TN_CNLCT, e);
        }
        return entities;
    }

    private static SanctionedEntity parseRow(Row row, StableIds ids) {
        String given = text(row, 1);
        String family = text(row, 2);
        if (given == null && family == null) {
            return null;
        }
        StringJoiner full = new StringJoiner(" ");
        if (given != null) {
            full.add(given);
        }
        if (family != null) {
            full.add(family);
        }
        String name = full.toString();
        NameInfo primary =
                new NameInfo(
                        name,
                        given,
                        family,
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        ScriptType.ARABIC);

        List<LocalDate> births = new ArrayList<>();
        List<String> places = new ArrayList<>();
        Cell birthCell = row.getCell(3);
        if (birthCell != null
                && birthCell.getCellType() == CellType.NUMERIC
                && DateUtil.isCellDateFormatted(birthCell)) {
            births.add(birthCell.getLocalDateTimeCellValue().toLocalDate());
        } else {
            String birth = text(row, 3);
            LocalDate date = date(birth);
            if (date != null) {
                births.add(date);
            }
            if (birth != null) {
                Matcher place = PLACE.matcher(birth.strip());
                if (place.find()) {
                    places.add(place.group(1).strip());
                }
            }
        }

        String address = text(row, 4);
        String nationality = text(row, 5);
        StringJoiner remarks = new StringJoiner("\n");
        String grounds = bullets(text(row, 6));
        if (grounds != null) {
            remarks.add("Grounds: " + grounds);
        }
        String decision = text(row, 7);
        if (decision != null) {
            remarks.add("Listing decision: " + decision.replaceAll("\\s+", " "));
        }
        String renewal = text(row, 8);
        if (renewal != null) {
            remarks.add("Renewal: " + renewal.replaceAll("\\s+", " "));
        }
        String extra = text(row, 10);
        if (extra != null) {
            String cleaned = bullets(MASKED_ID.matcher(extra).replaceAll(""));
            if (cleaned != null) {
                remarks.add("Additional information: " + cleaned);
            }
        }
        LocalDate listed = decision == null ? null : lastDate(decision);

        String birthKey = births.isEmpty() ? "" : births.get(0).toString();
        return new SanctionedEntity(
                ids.next(name.replaceAll("\\s+", " "), birthKey),
                EntityType.INDIVIDUAL,
                ListSource.TN_CNLCT,
                primary,
                List.of(),
                address == null
                        ? List.of()
                        : List.of(
                                new Address(
                                        null,
                                        null,
                                        null,
                                        null,
                                        "TN",
                                        address.replaceAll("\\s+", " "))),
                List.of(),
                nationality == null ? List.of() : List.of(nationality),
                List.of(),
                births,
                places,
                remarks.length() == 0 ? null : remarks.toString(),
                List.of(
                        new SanctionsProgram(
                                PROGRAM,
                                "Tunisia national list of persons and entities linked to"
                                        + " terrorist crimes",
                                ListSource.TN_CNLCT)),
                listed == null ? null : listed.atStartOfDay(ZoneOffset.UTC).toInstant(),
                Instant.now(),
                Set.of(RiskTopic.SANCTION),
                List.of());
    }

    /** Joins bullet points into one line separated by {@code ; }. */
    private static String bullets(String cell) {
        if (cell == null) {
            return null;
        }
        StringJoiner out = new StringJoiner("; ");
        for (String part : BULLET.split(cell)) {
            String p = part.replaceAll("\\s+", " ").replaceAll("[،,.]\\s*$", "").strip();
            if (!p.isEmpty()) {
                out.add(p);
            }
        }
        return out.length() == 0 ? null : out.toString();
    }

    /** Reads {@code yyyy/mm/dd} or {@code dd/mm/yyyy}. */
    static LocalDate date(String value) {
        if (value == null) {
            return null;
        }
        try {
            Matcher ymd = YMD.matcher(value);
            if (ymd.find()) {
                return LocalDate.of(
                        Integer.parseInt(ymd.group(1)),
                        Integer.parseInt(ymd.group(2)),
                        Integer.parseInt(ymd.group(3)));
            }
            Matcher dmy = DMY.matcher(value);
            if (dmy.find()) {
                return LocalDate.of(
                        Integer.parseInt(dmy.group(3)),
                        Integer.parseInt(dmy.group(2)),
                        Integer.parseInt(dmy.group(1)));
            }
        } catch (DateTimeException e) {
            return null;
        }
        return null;
    }

    /** The last numeric date in a decision text (the original listing comes last). */
    private static LocalDate lastDate(String text) {
        LocalDate last = null;
        Matcher m = YMD.matcher(text);
        while (m.find()) {
            LocalDate d = date(m.group());
            if (d != null) {
                last = d;
            }
        }
        return last;
    }

    private static String text(Row row, int index) {
        Cell cell = row.getCell(index);
        if (cell == null) {
            return null;
        }
        String value = FORMAT.formatCellValue(cell).replace('\u00a0', ' ').strip();
        return value.isEmpty() || value.equals("-") ? null : value;
    }
}
