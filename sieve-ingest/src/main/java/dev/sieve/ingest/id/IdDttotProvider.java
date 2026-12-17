package dev.sieve.ingest.id;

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
import dev.sieve.ingest.AbstractListProvider;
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
 * Fetches Indonesia's DTTOT list (Daftar Terduga Teroris dan Organisasi Teroris: suspected
 * terrorists and terrorist organisations), published by PPATK, the Indonesian Financial Transaction
 * Reports and Analysis Centre, under Law 9/2013 on terrorism financing.
 *
 * <p>PPATK links the current list as an Excel file from its DTTOT page; the file name changes with
 * each update, so the provider reads the page first and follows the link labelled EXCEL. The list
 * holds Indonesia's domestic designations and its republication of UN Security Council listings,
 * one row each with a Densus 88 code such as {@code IDD-032} or {@code ILQ-308}. Names carry their
 * other names after {@code alias}; the description cell (in Indonesian) goes into remarks, with
 * Indonesian NIK and NPWP numbers taken out as identifiers. Each row becomes one entity tagged
 * {@link RiskTopic#SANCTION}, with id {@code id-dttot-} plus the code.
 *
 * @see <a
 *     href="https://www.ppatk.go.id/dalam_negeri/read/1400/daftar-terduga-teroris-dan-organisasi-teroris-dttot.html">PPATK:
 *     DTTOT</a>
 */
public final class IdDttotProvider extends AbstractListProvider {

    private static final String DEFAULT_PAGE =
            "https://www.ppatk.go.id/dalam_negeri/read/1400/daftar-terduga-teroris-dan-organisasi-teroris-dttot.html";

    private static final String PROGRAM = "ID-DTTOT";

    private static final Pattern EXCEL_LINK =
            Pattern.compile("(?is)href=\"([^\"]+\\.xlsx)\"[^>]*>(?:\\s|<[^>]+>)*EXCEL");
    private static final Pattern ANY_XLSX = Pattern.compile("(?i)href=\"([^\"]+\\.xlsx)\"");
    private static final Pattern ALIAS = Pattern.compile("(?i)\\s*\\balias(?=\\s|[A-Z])\\s*");
    private static final Pattern NIK = Pattern.compile("(?i)\\bNIK\\s*:?\\s*(\\d{16})\\b");
    private static final Pattern NPWP =
            Pattern.compile(
                    "(?i)\\bNPWP\\s*:?\\s*(\\d{2}\\.\\d{3}\\.\\d{3}\\.\\d-\\d{3}\\.\\d{3})");
    private static final Pattern DMY =
            Pattern.compile("\\b(\\d{1,2})[/.-](\\d{1,2})[/.-](\\d{4})\\b");
    private static final Pattern ISO = Pattern.compile("\\b(\\d{4})-(\\d{2})-(\\d{2})\\b");
    private static final Pattern YEAR = Pattern.compile("\\b(1[89]\\d{2}|20\\d{2})\\b");

    private static final DataFormatter FORMAT = new DataFormatter(Locale.ROOT);

    private final URI pageUri;

    /** Creates a provider that reads PPATK's DTTOT page. */
    public IdDttotProvider() {
        super(ListSource.ID_DTTOT, URI.create(DEFAULT_PAGE), "*/*");
        this.pageUri = URI.create(DEFAULT_PAGE);
    }

    /**
     * Creates a provider with a custom page URI and HTTP client (for testing).
     *
     * @param pageUri the page that links the Excel file
     * @param httpClient the HTTP client to use
     */
    public IdDttotProvider(URI pageUri, HttpClient httpClient) {
        super(ListSource.ID_DTTOT, pageUri, "*/*", httpClient, Duration.ofSeconds(90));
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
            throw new IOException("PPATK DTTOT page failed [status=" + page.statusCode() + "]");
        }
        String link = excelLink(new String(page.body(), StandardCharsets.UTF_8));
        if (link == null) {
            throw new IOException("PPATK DTTOT page no longer links an Excel file");
        }
        URI file = pageUri.resolve(link.replace(" ", "%20"));
        log.info("PPATK DTTOT file [uri={}]", file);
        return HttpRequest.newBuilder(file)
                .timeout(Duration.ofSeconds(90))
                .header("User-Agent", "sieve-aml/1.0")
                .header("Accept", "*/*")
                .GET()
                .build();
    }

    /** The Excel link labelled EXCEL on the DTTOT page, or the first xlsx link. */
    static String excelLink(String html) {
        Matcher m = EXCEL_LINK.matcher(html);
        if (m.find()) {
            return m.group(1);
        }
        m = ANY_XLSX.matcher(html);
        return m.find() ? m.group(1) : null;
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        List<SanctionedEntity> entities = new ArrayList<>();
        Set<String> ids = new LinkedHashSet<>();
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(responseBody))) {
            Sheet sheet = workbook.getSheetAt(0);
            Map<String, Integer> columns = null;
            for (Row row : sheet) {
                if (columns == null) {
                    Map<String, Integer> header = header(row);
                    if (header.containsKey("nama") && header.containsKey("kode densus")) {
                        columns = header;
                    }
                    continue;
                }
                SanctionedEntity entity = parseRow(row, columns);
                if (entity != null && ids.add(entity.id())) {
                    entities.add(entity);
                }
            }
            if (columns == null) {
                throw new ListIngestionException(
                        "DTTOT workbook has no 'Nama' / 'Kode Densus' header row; the layout"
                                + " changed",
                        ListSource.ID_DTTOT);
            }
        } catch (ListIngestionException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new ListIngestionException(
                    "Failed to read DTTOT workbook: " + e.getMessage(), ListSource.ID_DTTOT, e);
        }
        return entities;
    }

    private static SanctionedEntity parseRow(Row row, Map<String, Integer> columns) {
        String nameCell = text(row, columns, "nama");
        String code = text(row, columns, "kode densus");
        if (nameCell == null || code == null) {
            return null;
        }
        List<String> names = new ArrayList<>();
        for (String part : ALIAS.split(nameCell.replaceAll("\\s+", " "))) {
            String n = part.strip();
            if (!n.isEmpty() && !names.contains(n)) {
                names.add(n);
            }
        }
        if (names.isEmpty()) {
            return null;
        }
        String kind = text(row, columns, "terduga");
        EntityType type =
                kind != null && kind.toLowerCase(Locale.ROOT).startsWith("korporasi")
                        ? EntityType.ENTITY
                        : EntityType.INDIVIDUAL;
        NameInfo primary =
                new NameInfo(
                        names.get(0),
                        null,
                        null,
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        null);
        List<NameInfo> aliases = new ArrayList<>();
        for (String alias : names.subList(1, names.size())) {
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

        String description = text(row, columns, "deskripsi");
        List<Identifier> identifiers = new ArrayList<>();
        if (description != null) {
            Matcher nik = NIK.matcher(description);
            while (nik.find()) {
                identifiers.add(
                        new Identifier(IdentifierType.NATIONAL_ID, nik.group(1), "ID", "NIK"));
            }
            Matcher npwp = NPWP.matcher(description);
            while (npwp.find()) {
                identifiers.add(new Identifier(IdentifierType.TAX_ID, npwp.group(1), "ID", "NPWP"));
            }
        }

        List<LocalDate> births =
                type == EntityType.INDIVIDUAL ? dates(row, columns, "tanggal lahir") : List.of();
        List<String> placesOfBirth =
                type == EntityType.INDIVIDUAL
                        ? items(text(row, columns, "tempat lahir"))
                        : List.of();
        List<String> nationalities = items(text(row, columns, "wn/asal negara"));
        List<Address> addresses = new ArrayList<>();
        for (String address : items(text(row, columns, "alamat"))) {
            addresses.add(new Address(null, null, null, null, null, address));
        }

        String remarks = "Densus code: " + code;
        if (description != null) {
            remarks += "\n" + description.replace('\t', ' ').replaceAll(" {2,}", " ").strip();
        }

        return new SanctionedEntity(
                "id-dttot-" + code.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9-]", ""),
                type,
                ListSource.ID_DTTOT,
                primary,
                aliases,
                addresses,
                identifiers,
                type == EntityType.INDIVIDUAL ? nationalities : List.of(),
                List.of(),
                births,
                placesOfBirth,
                remarks,
                List.of(
                        new SanctionsProgram(
                                PROGRAM,
                                "Indonesia DTTOT (suspected terrorists and terrorist"
                                        + " organisations)",
                                ListSource.ID_DTTOT)),
                null,
                Instant.now(),
                Set.of(RiskTopic.SANCTION),
                List.of());
    }

    /** Splits a cell written as {@code - a\n- b} or {@code a; b} into its items. */
    static List<String> items(String cell) {
        List<String> items = new ArrayList<>();
        if (cell == null) {
            return items;
        }
        for (String line : cell.split("\\n|;")) {
            String item = line.replaceFirst("^\\s*-\\s*", "").replace('\t', ' ').strip();
            item = item.replaceAll("\\s+", " ");
            if (!item.isEmpty()
                    && !item.equals("-")
                    && !item.equalsIgnoreCase("n/a")
                    && !items.contains(item)) {
                items.add(item);
            }
        }
        return items;
    }

    private static List<LocalDate> dates(Row row, Map<String, Integer> columns, String column) {
        List<LocalDate> dates = new ArrayList<>();
        Integer index = columns.get(column);
        Cell cell = index == null ? null : row.getCell(index);
        if (cell == null) {
            return dates;
        }
        if (cell.getCellType() == CellType.NUMERIC && DateUtil.isCellDateFormatted(cell)) {
            dates.add(cell.getLocalDateTimeCellValue().toLocalDate());
            return dates;
        }
        String value = text(row, columns, column);
        if (value == null) {
            return dates;
        }
        for (String part : value.split("\\n|;|\\batau\\b|\\bor\\b")) {
            LocalDate date = date(part);
            if (date != null && !dates.contains(date)) {
                dates.add(date);
            }
        }
        return dates;
    }

    /** Reads {@code dd/mm/yyyy}, {@code yyyy-mm-dd}, or a year when day and month are 00. */
    static LocalDate date(String value) {
        if (value == null) {
            return null;
        }
        try {
            Matcher iso = ISO.matcher(value);
            if (iso.find()) {
                return LocalDate.of(
                        Integer.parseInt(iso.group(1)),
                        Integer.parseInt(iso.group(2)),
                        Integer.parseInt(iso.group(3)));
            }
            Matcher dmy = DMY.matcher(value);
            if (dmy.find()) {
                int day = Integer.parseInt(dmy.group(1));
                int month = Integer.parseInt(dmy.group(2));
                int year = Integer.parseInt(dmy.group(3));
                if (year == 0) {
                    return null;
                }
                if (day == 0 || month == 0) {
                    return LocalDate.of(year, month == 0 ? 1 : month, 1);
                }
                return LocalDate.of(year, month, day);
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
        Map<String, Integer> header = new HashMap<>();
        for (Cell cell : row) {
            String value = FORMAT.formatCellValue(cell).strip().toLowerCase(Locale.ROOT);
            if (!value.isEmpty()) {
                header.put(value.replaceAll("\\s+", " "), cell.getColumnIndex());
            }
        }
        return header;
    }

    private static String text(Row row, Map<String, Integer> columns, String column) {
        Integer index = columns.get(column);
        Cell cell = index == null ? null : row.getCell(index);
        if (cell == null) {
            return null;
        }
        String value = FORMAT.formatCellValue(cell).replace('\u00a0', ' ').strip();
        return value.isEmpty() || value.equals("-") || value.equalsIgnoreCase("n/a") ? null : value;
    }
}
