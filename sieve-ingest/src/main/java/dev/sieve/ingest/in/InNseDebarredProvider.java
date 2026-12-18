package dev.sieve.ingest.in;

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
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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
 * Fetches the entities debarred from dealing in the securities market that the National Stock
 * Exchange of India publishes: one workbook for SEBI orders and one for orders of other regulators
 * and authorities (police, economic offences wings, courts).
 *
 * <p>Each row gives the order date and particulars, the person's or entity's name, PAN, DIN or CIN,
 * the scrip, the debarment period and the NSE circulars for the debarment and any revocation. The
 * provider keeps only debarments still in force: rows with a revocation circular or a period that
 * reads "revoked" or "completed" are dropped, and a fixed period (years, months, or a bare number
 * of months counted from the order date, or "debarred till" a date) is dropped once it has ended.
 * Rows that share a PAN become one entity with each order in its remarks. The fourth letter of the
 * PAN tells the holder type ({@code P} a person, {@code C} a company and so on); without a PAN,
 * names with company words are typed as organisations. Ids are {@code in-nse-} plus a hash of the
 * PAN, or of the name where no PAN is given. Tagged {@link RiskTopic#DEBARMENT}.
 *
 * @see <a href="https://www.nseindia.com/regulations/member-sebi-debarred-entities">NSE: debarred
 *     entities</a>
 */
public final class InNseDebarredProvider extends AbstractListProvider {

    private static final String SEBI_URL =
            "https://nsearchives.nseindia.com/content/press/prs_ra_sebi.xls";
    private static final String OTHERS_URL =
            "https://nsearchives.nseindia.com/content/press/prs_ra_others.xls";
    private static final String REFERER = "https://www.nseindia.com/";

    private static final Pattern PAN = Pattern.compile("[A-Z]{5}\\d{4}[A-Z]");
    private static final Pattern MONTHS_ONLY = Pattern.compile("\\d+");
    private static final Pattern YEARS = Pattern.compile("(\\d+)\\s*YEARS?");
    private static final Pattern MONTHS = Pattern.compile("(\\d+)\\s*MONTHS?");
    private static final Pattern TILL = Pattern.compile("TILL\\s+(\\S+)");
    private static final Pattern TITLE =
            Pattern.compile("(?i)^(?:mr|mrs|ms|miss|shri|smt|dr|kum)\\.?\\s+");
    private static final Pattern COMPANY =
            Pattern.compile(
                    "(?i)\\b(?:ltd|limited|pvt|private|llp|inc|corporation|corp|company|co|"
                            + "enterprises?|industries|trading|traders|finance|financial|"
                            + "securities|capital|investments?|holdings|associates|services|"
                            + "huf|trust|exports?|imports?|infra\\w*|ventures|consultants?|"
                            + "fund|bank|agencies|motors|jewell\\w*|group)\\b");
    private static final DateTimeFormatter TEXT_DATE =
            new DateTimeFormatterBuilder()
                    .parseCaseInsensitive()
                    .appendPattern("d-MMM-uuuu")
                    .toFormatter(Locale.ENGLISH);
    private static final Pattern DMY = Pattern.compile("(\\d{1,2})[-./](\\d{1,2})[-./](\\d{4})");
    private static final DataFormatter FORMAT = new DataFormatter(Locale.ROOT);

    private final URI othersUri;
    private volatile byte[] others;

    /** One in-force debarment row. */
    record Order(
            String name,
            String pan,
            String dinCin,
            String symbol,
            LocalDate date,
            String particulars,
            String period,
            String circular,
            String program) {}

    /** Creates a provider that reads both NSE workbooks. */
    public InNseDebarredProvider() {
        super(ListSource.IN_NSE_DEBARRED, URI.create(SEBI_URL), "*/*");
        this.othersUri = URI.create(OTHERS_URL);
    }

    /**
     * Creates a provider with custom workbook URIs and HTTP client (for testing).
     *
     * @param sebiUri the workbook of SEBI orders
     * @param othersUri the workbook of other authorities' orders
     * @param httpClient the HTTP client to use
     */
    public InNseDebarredProvider(URI sebiUri, URI othersUri, HttpClient httpClient) {
        super(ListSource.IN_NSE_DEBARRED, sebiUri, "*/*", httpClient, Duration.ofSeconds(120));
        this.othersUri = othersUri;
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        HttpResponse<byte[]> r =
                client.send(
                        HttpRequest.newBuilder(othersUri)
                                .timeout(Duration.ofSeconds(120))
                                .header("User-Agent", "sieve-aml/1.0")
                                .header("Referer", REFERER)
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (r.statusCode() != 200) {
            throw new IOException(
                    "NSE other authorities' debarred workbook failed [status="
                            + r.statusCode()
                            + "]");
        }
        others = r.body();
        return builder.header("Referer", REFERER).GET().build();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(body, others, LocalDate.now(ZoneOffset.UTC));
    }

    /**
     * Builds the entities from both workbooks.
     *
     * @param sebi the workbook of SEBI orders
     * @param otherAuthorities the workbook of other authorities' orders, or {@code null}
     * @param today the day against which fixed periods are checked
     * @return one entity per PAN (or name) with an order in force
     */
    static List<SanctionedEntity> parse(byte[] sebi, byte[] otherAuthorities, LocalDate today) {
        List<Order> orders = new ArrayList<>(read(sebi, "IN-NSE-SEBI", today));
        if (otherAuthorities != null) {
            orders.addAll(read(otherAuthorities, "IN-NSE-OTHER", today));
        }
        Map<String, List<Order>> byHolder = new LinkedHashMap<>();
        for (Order o : orders) {
            String key = o.pan() != null ? o.pan() : "name:" + o.name().toUpperCase(Locale.ROOT);
            byHolder.computeIfAbsent(key, k -> new ArrayList<>()).add(o);
        }
        StableIds ids = new StableIds("in-nse-");
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Map.Entry<String, List<Order>> e : byHolder.entrySet()) {
            entities.add(entity(ids.next(e.getKey()), e.getValue()));
        }
        return entities;
    }

    private static List<Order> read(byte[] book, String program, LocalDate today) {
        List<Order> out = new ArrayList<>();
        try (Workbook wb = WorkbookFactory.create(new ByteArrayInputStream(book))) {
            Sheet sheet = wb.getSheetAt(0);
            boolean header = false;
            for (Row row : sheet) {
                if (!header) {
                    String first = text(row, 2);
                    header = first != null && first.toLowerCase(Locale.ROOT).contains("name");
                    continue;
                }
                Order o = order(row, program, today);
                if (o != null) {
                    out.add(o);
                }
            }
            if (!header) {
                throw new ListIngestionException(
                        "NSE debarred workbook has no name header; the layout changed",
                        ListSource.IN_NSE_DEBARRED);
            }
        } catch (ListIngestionException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new ListIngestionException(
                    "Failed to read NSE debarred workbook: " + e.getMessage(),
                    ListSource.IN_NSE_DEBARRED,
                    e);
        }
        return out;
    }

    private static Order order(Row row, String program, LocalDate today) {
        String name = text(row, 2);
        if (name == null) {
            return null;
        }
        String period = text(row, 6);
        String upper = period == null ? "" : period.toUpperCase(Locale.ROOT).replace('\u00a0', ' ');
        String revocation = text(row, 9);
        if (upper.contains("REVOK")
                || upper.contains("COMPLETED")
                || (revocation != null && !revocation.equals("-"))) {
            return null;
        }
        LocalDate date = date(row.getCell(0));
        LocalDate end = end(upper, date);
        if (end != null && end.isBefore(today)) {
            return null;
        }
        String pan = text(row, 3);
        pan =
                pan != null && PAN.matcher(pan.toUpperCase(Locale.ROOT)).matches()
                        ? pan.toUpperCase(Locale.ROOT)
                        : null;
        String dinCin = dash(text(row, 4));
        String circular = dash(text(row, 7));
        return new Order(
                name.replaceAll("\\s+", " ").strip(),
                pan,
                dinCin,
                dash(text(row, 5)),
                date,
                text(row, 1),
                period,
                circular,
                program);
    }

    /** When a fixed debarment period ends, or {@code null} when it runs till further orders. */
    static LocalDate end(String period, LocalDate from) {
        if (period.contains("FURTHER")) {
            return null;
        }
        try {
            if (MONTHS_ONLY.matcher(period).matches()) {
                return from == null ? null : from.plusMonths(Long.parseLong(period));
            }
            Matcher y = YEARS.matcher(period);
            Matcher m = MONTHS.matcher(period);
            boolean hasY = y.find();
            boolean hasM = m.find();
            if (hasY || hasM) {
                if (from == null) {
                    return null;
                }
                return from.plusYears(hasY ? Long.parseLong(y.group(1)) : 0)
                        .plusMonths(hasM ? Long.parseLong(m.group(1)) : 0);
            }
            Matcher t = TILL.matcher(period);
            if (t.find()) {
                return textDate(t.group(1));
            }
        } catch (NumberFormatException | DateTimeException e) {
            return null;
        }
        return null;
    }

    private static SanctionedEntity entity(String id, List<Order> orders) {
        Order first = orders.get(0);
        String name = TITLE.matcher(first.name()).replaceFirst("").strip();
        boolean titled = !name.equals(first.name());
        List<NameInfo> aliases = new ArrayList<>();
        List<String> seen = new ArrayList<>(List.of(name.toUpperCase(Locale.ROOT)));
        for (Order o : orders) {
            String n = TITLE.matcher(o.name()).replaceFirst("").strip();
            if (!seen.contains(n.toUpperCase(Locale.ROOT))) {
                seen.add(n.toUpperCase(Locale.ROOT));
                aliases.add(nameInfo(n, NameType.AKA));
            }
        }
        EntityType type = type(first.pan(), name, titled);

        List<Identifier> identifiers = new ArrayList<>();
        if (first.pan() != null) {
            identifiers.add(new Identifier(IdentifierType.TAX_ID, first.pan(), "IN", "PAN"));
        }
        List<String> seenIds = new ArrayList<>();
        for (Order o : orders) {
            String d = o.dinCin();
            if (d != null && !seenIds.contains(d)) {
                seenIds.add(d);
                identifiers.add(
                        new Identifier(
                                IdentifierType.REGISTRATION_NUMBER,
                                d,
                                "IN",
                                d.length() == 21 ? "CIN" : "DIN"));
            }
        }

        List<String> remarks = new ArrayList<>();
        List<SanctionsProgram> programs = new ArrayList<>();
        LocalDate listed = null;
        for (Order o : orders) {
            StringBuilder line = new StringBuilder("Order");
            if (o.date() != null) {
                line.append(" of ").append(o.date());
            }
            if (o.particulars() != null) {
                line.append(": ").append(o.particulars().replaceAll("\\s+", " "));
            }
            if (o.period() != null) {
                line.append("; period: ").append(o.period().replaceAll("\\s+", " "));
            }
            if (o.symbol() != null && !o.symbol().equalsIgnoreCase("ALL")) {
                line.append("; scrip: ").append(o.symbol());
            }
            if (o.circular() != null) {
                line.append("; NSE circular ").append(o.circular());
            }
            remarks.add(line.toString());
            if (o.date() != null && (listed == null || o.date().isBefore(listed))) {
                listed = o.date();
            }
            if (programs.stream().noneMatch(p -> p.code().equals(o.program()))) {
                programs.add(
                        new SanctionsProgram(
                                o.program(),
                                o.program().equals("IN-NSE-SEBI")
                                        ? "India: debarred from the securities market by SEBI"
                                                + " order"
                                        : "India: debarred from the securities market by order"
                                                + " of another authority",
                                ListSource.IN_NSE_DEBARRED));
            }
        }

        return new SanctionedEntity(
                id,
                type,
                ListSource.IN_NSE_DEBARRED,
                nameInfo(name, NameType.PRIMARY),
                aliases,
                List.of(),
                identifiers,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                String.join("\n", remarks),
                programs,
                listed == null ? null : listed.atStartOfDay(ZoneOffset.UTC).toInstant(),
                Instant.now(),
                Set.of(RiskTopic.DEBARMENT),
                List.of());
    }

    /** The holder type from the PAN's fourth letter, else from the name. */
    static EntityType type(String pan, String name, boolean titled) {
        if (pan != null) {
            return pan.charAt(3) == 'P' ? EntityType.INDIVIDUAL : EntityType.ENTITY;
        }
        if (titled) {
            return EntityType.INDIVIDUAL;
        }
        return COMPANY.matcher(name).find() ? EntityType.ENTITY : EntityType.INDIVIDUAL;
    }

    private static LocalDate date(Cell cell) {
        if (cell == null) {
            return null;
        }
        if (cell.getCellType() == CellType.NUMERIC && DateUtil.isCellDateFormatted(cell)) {
            return cell.getLocalDateTimeCellValue().toLocalDate();
        }
        return textDate(FORMAT.formatCellValue(cell).strip());
    }

    private static LocalDate textDate(String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        try {
            return LocalDate.parse(value, TEXT_DATE);
        } catch (DateTimeException e) {
            Matcher m = DMY.matcher(value);
            if (m.find()) {
                try {
                    return LocalDate.of(
                            Integer.parseInt(m.group(3)),
                            Integer.parseInt(m.group(2)),
                            Integer.parseInt(m.group(1)));
                } catch (DateTimeException ignored) {
                    return null;
                }
            }
            return null;
        }
    }

    private static String dash(String value) {
        return value == null || value.equals("-") ? null : value;
    }

    private static NameInfo nameInfo(String full, NameType type) {
        return new NameInfo(
                full, null, null, null, null, type, NameStrength.STRONG, ScriptType.LATIN);
    }

    private static String text(Row row, int col) {
        Cell cell = row.getCell(col);
        if (cell == null) {
            return null;
        }
        String s = FORMAT.formatCellValue(cell).strip();
        return s.isEmpty() ? null : s;
    }
}
