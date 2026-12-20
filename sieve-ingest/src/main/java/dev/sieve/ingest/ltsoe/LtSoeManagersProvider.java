package dev.sieve.ingest.ltsoe;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Gender;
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
import java.util.ArrayList;
import java.util.HashMap;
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
 * Fetches the chief executives and board members of Lithuania's state-owned enterprises from the
 * Governance Coordination Centre (Valdymo koordinavimo centras), as politically exposed persons.
 *
 * <p>The Centre's open data page links a workbook ("VVĮ vadovų ir KO narių sąrašas") whose path
 * carries its upload month, so the page is read first and the workbook it links is downloaded. The
 * workbook has one sheet per body: chief executives ({@code Vadovybė}), boards ({@code Priežiūros
 * valdyba}), supervisory councils ({@code Stebėtojų taryba}) and executive boards ({@code
 * Vykdančioji valdyba}). Each row gives the company, its company code and its shareholder (a
 * ministry), the person's name, sex ({@code V} or {@code M}), position code on the board as
 * published ({@code NP}, {@code VT}, ...) and the current term. The members' competences and
 * experience are not read. A person who sits on several bodies of the same company is one record
 * with every seat in the remarks; ids are {@code lt-soe-} plus a hash of the company code and the
 * name. Tagged {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://governance.lt/apie-imones/atviri-duomenys/">Valdymo koordinavimo centras:
 *     atviri duomenys</a>
 */
public final class LtSoeManagersProvider extends AbstractListProvider {

    private static final String DEFAULT_PAGE = "https://governance.lt/apie-imones/atviri-duomenys/";
    private static final DataFormatter FORMAT = new DataFormatter(Locale.ROOT);
    private static final Pattern LINK =
            Pattern.compile("<a\\b[^>]*href=\"([^\"]+\\.xlsx)\"[^>]*>(.*?)</a>", Pattern.DOTALL);
    private static final Map<String, String> BODIES =
            Map.of(
                    "vadovybė", "Chief executive (vadovas)",
                    "priežiūros valdyba", "Board member (valdyba)",
                    "stebėtojų taryba", "Supervisory council member (stebėtojų taryba)",
                    "vykdančioji valdyba", "Executive board member (vykdančioji valdyba)");

    private final URI pageUri;

    /** Creates a provider that reads the open data page and the workbook it links. */
    public LtSoeManagersProvider() {
        super(ListSource.LT_SOE_MANAGERS, URI.create(DEFAULT_PAGE), "*/*");
        this.pageUri = URI.create(DEFAULT_PAGE);
    }

    /**
     * Creates a provider with a custom page URI and HTTP client (for testing).
     *
     * @param pageUri the page that links the workbook
     * @param httpClient the HTTP client to use
     */
    public LtSoeManagersProvider(URI pageUri, HttpClient httpClient) {
        super(ListSource.LT_SOE_MANAGERS, pageUri, "*/*", httpClient, Duration.ofSeconds(90));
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
                    "Lithuania SOE open data page failed [status=" + page.statusCode() + "]");
        }
        String link = workbookLink(new String(page.body(), StandardCharsets.UTF_8));
        if (link == null) {
            throw new IOException("Lithuania SOE open data page no longer links the managers list");
        }
        URI file = pageUri.resolve(link.replace(" ", "%20"));
        log.info("Lithuania SOE managers file [uri={}]", file);
        return HttpRequest.newBuilder(file)
                .timeout(Duration.ofSeconds(90))
                .header("User-Agent", "sieve-aml/1.0")
                .header("Accept", "*/*")
                .GET()
                .build();
    }

    /**
     * Returns the link of the managers and board members workbook: the first workbook link whose
     * text or file name speaks of managers ("vadovų", "vadovu").
     *
     * @param html the open data page
     * @return the link, or {@code null} when the page has none
     */
    static String workbookLink(String html) {
        Matcher m = LINK.matcher(html);
        while (m.find()) {
            String text = m.group(2).toLowerCase(Locale.ROOT);
            String href = m.group(1).toLowerCase(Locale.ROOT);
            if (text.contains("vadovų") || href.contains("vadovu")) {
                return m.group(1);
            }
        }
        return null;
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        Map<String, Person> people = new LinkedHashMap<>();
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(body))) {
            for (Sheet sheet : workbook) {
                String seat = BODIES.get(sheet.getSheetName().strip().toLowerCase(Locale.ROOT));
                if (seat != null) {
                    read(sheet, seat, people);
                }
            }
        } catch (IOException | RuntimeException e) {
            throw new ListIngestionException(
                    "Failed to read Lithuania SOE managers workbook: " + e.getMessage(),
                    ListSource.LT_SOE_MANAGERS,
                    e);
        }
        if (people.isEmpty()) {
            throw new ListIngestionException(
                    "Lithuania SOE managers workbook has no managers; the file changed",
                    ListSource.LT_SOE_MANAGERS);
        }
        StableIds ids = new StableIds("lt-soe-");
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Person p : people.values()) {
            entities.add(toEntity(p, ids));
        }
        return entities;
    }

    private record Person(
            String name,
            String company,
            String code,
            String owner,
            String sex,
            List<String> seats) {}

    private static void read(Sheet sheet, String body, Map<String, Person> people) {
        Map<String, Integer> found = null;
        for (Row row : sheet) {
            if (found == null) {
                Map<String, Integer> header = header(row);
                if (header.containsKey("įmonės pavadinimas")) {
                    found = header;
                }
                continue;
            }
            Map<String, Integer> columns = found;
            String company = text(row, columns.get("įmonės pavadinimas"));
            String name = text(row, column(columns, "vadovas", "vardas, pavardė"));
            if (company == null || name == null) {
                continue;
            }
            String code = text(row, columns.get("įmonės kodas"));
            StringBuilder seat = new StringBuilder(body);
            String position = text(row, startingWith(columns, "pozicija"));
            if (position != null) {
                seat.append(", position code ").append(position);
            }
            LocalDate start =
                    date(
                            row,
                            startingWith(
                                    columns,
                                    "vadovo kadencijos pradžia",
                                    "einamosios kadencijos pradžia"));
            LocalDate end =
                    date(
                            row,
                            startingWith(
                                    columns,
                                    "vadovo kadencijos pabaiga",
                                    "einamosios kadencijos pabaiga"));
            if (start != null && end != null) {
                seat.append(", term ").append(start).append(" to ").append(end);
            } else if (start != null) {
                seat.append(", term from ").append(start);
            }
            String key = (code == null ? company : code) + "|" + name.toLowerCase(Locale.ROOT);
            people.computeIfAbsent(
                            key,
                            k ->
                                    new Person(
                                            name,
                                            company,
                                            code,
                                            text(
                                                    row,
                                                    columns.get(
                                                            "įmonės akcijų valdytojas/savininkas")),
                                            text(row, columns.get("lytis")),
                                            new ArrayList<>()))
                    .seats()
                    .add(seat.toString());
        }
    }

    private static SanctionedEntity toEntity(Person p, StableIds ids) {
        StringBuilder remarks = new StringBuilder("State-owned enterprise ").append(p.company());
        if (p.code() != null) {
            remarks.append(" (company code ").append(p.code()).append(")");
        }
        if (p.owner() != null) {
            remarks.append(", shareholder ").append(p.owner());
        }
        remarks.append(": ").append(String.join("; ", p.seats()));
        SanctionedEntity entity =
                new SanctionedEntity(
                        ids.next(p.code() == null ? p.company() : p.code(), p.name()),
                        EntityType.INDIVIDUAL,
                        ListSource.LT_SOE_MANAGERS,
                        new NameInfo(
                                p.name(),
                                null,
                                null,
                                null,
                                null,
                                NameType.PRIMARY,
                                NameStrength.STRONG,
                                ScriptType.LATIN),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        remarks.toString(),
                        List.of(
                                new SanctionsProgram(
                                        "LT-SOE-MANAGEMENT",
                                        "Chief executive or board member of a Lithuanian"
                                                + " state-owned enterprise",
                                        ListSource.LT_SOE_MANAGERS)),
                        null,
                        Instant.now(),
                        Set.of(RiskTopic.PEP),
                        List.of());
        if ("V".equalsIgnoreCase(p.sex())) {
            entity = entity.withGender(Gender.MALE);
        } else if ("M".equalsIgnoreCase(p.sex())) {
            entity = entity.withGender(Gender.FEMALE);
        }
        return entity;
    }

    private static Integer column(Map<String, Integer> columns, String... names) {
        for (String n : names) {
            if (columns.containsKey(n)) {
                return columns.get(n);
            }
        }
        return null;
    }

    private static Integer startingWith(Map<String, Integer> columns, String... prefixes) {
        for (String p : prefixes) {
            for (Map.Entry<String, Integer> e : columns.entrySet()) {
                if (e.getKey().startsWith(p)) {
                    return e.getValue();
                }
            }
        }
        return null;
    }

    private static Map<String, Integer> header(Row row) {
        Map<String, Integer> header = new HashMap<>();
        for (Cell cell : row) {
            String value =
                    FORMAT.formatCellValue(cell)
                            .replace('\u00a0', ' ')
                            .replaceAll("\\s+", " ")
                            .strip()
                            .toLowerCase(Locale.ROOT);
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
        if (cell != null
                && cell.getCellType() == CellType.NUMERIC
                && DateUtil.isCellDateFormatted(cell)) {
            return cell.getLocalDateTimeCellValue().toLocalDate();
        }
        return null;
    }
}
