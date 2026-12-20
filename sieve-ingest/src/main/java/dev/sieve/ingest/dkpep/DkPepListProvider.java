package dev.sieve.ingest.dkpep;

import dev.sieve.core.ListIngestionException;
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
 * Fetches the list of politically exposed persons kept by the Danish Financial Supervisory
 * Authority (Finanstilsynet) under the Danish anti-money laundering act, with the lists it keeps
 * for the Faroe Islands and Greenland.
 *
 * <p>Finanstilsynet's PEP list page links three workbooks under paths that change with each upload
 * ({@code /Media/<number>/pep_listen.xlsx}, {@code pep_listen-faeroeerne.xlsx}, {@code
 * pep_listen-groenland.xlsx}), so the page is read first. The Danish workbook is required; the
 * Faroese and Greenlandic ones are read when the page links them and they hold the same columns,
 * and skipped with a warning otherwise. The Danish workbook has a sheet of current PEPs, grouped
 * under headings that name the function (ministers, members of the Folketing, members of party
 * governing bodies, Supreme Court judges, ambassadors, state-owned companies, ...), with family
 * name, given names, position, date of birth and the date the person was added; and a sheet of
 * former PEPs with the date each was removed. A person listed several times with the same name and
 * date of birth is one record with every listing in the remarks. Ids are {@code dk-pep-} plus a
 * hash of the list, the name and the date of birth. Tagged {@link RiskTopic#PEP}, so the public
 * site does not publish these records.
 *
 * @see <a href="https://www.finanstilsynet.dk/lovgivning/pep-listen">Finanstilsynet: PEP-listen</a>
 */
public final class DkPepListProvider extends AbstractListProvider {

    private static final String DEFAULT_PAGE =
            "https://www.finanstilsynet.dk/lovgivning/pep-listen";
    private static final String DENMARK = "Denmark";
    private static final DataFormatter FORMAT = new DataFormatter(Locale.ROOT);
    private static final Pattern LINK =
            Pattern.compile(
                    "href=\"([^\"]*pep[_-]listen[^\"]*\\.xlsx)\"", Pattern.CASE_INSENSITIVE);
    private static final Pattern LEGAL_REFERENCE = Pattern.compile("[,\\s]*jf[.,].*$");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d.M.uuuu");
    private static final int HEADER_ROWS = 6;

    private final URI pageUri;
    private volatile Map<String, byte[]> otherLists = Map.of();

    /** Creates a provider that reads Finanstilsynet's PEP list page and the workbooks it links. */
    public DkPepListProvider() {
        super(ListSource.DK_PEP_LIST, URI.create(DEFAULT_PAGE), "*/*");
        this.pageUri = URI.create(DEFAULT_PAGE);
    }

    /**
     * Creates a provider with a custom page URI and HTTP client (for testing).
     *
     * @param pageUri the page that links the workbooks
     * @param httpClient the HTTP client to use
     */
    public DkPepListProvider(URI pageUri, HttpClient httpClient) {
        super(ListSource.DK_PEP_LIST, pageUri, "*/*", httpClient, Duration.ofSeconds(90));
        this.pageUri = pageUri;
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        HttpResponse<byte[]> page = get(client, pageUri);
        if (page.statusCode() != 200) {
            throw new IOException(
                    "Finanstilsynet PEP list page failed [status=" + page.statusCode() + "]");
        }
        Map<String, String> links = links(new String(page.body(), StandardCharsets.UTF_8));
        String main = links.get(DENMARK);
        if (main == null) {
            throw new IOException("Finanstilsynet PEP list page no longer links the PEP list");
        }
        Map<String, byte[]> others = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : links.entrySet()) {
            if (e.getKey().equals(DENMARK)) {
                continue;
            }
            URI uri = pageUri.resolve(e.getValue());
            HttpResponse<byte[]> r = get(client, uri);
            if (r.statusCode() == 200) {
                others.put(e.getKey(), r.body());
            } else {
                log.warn(
                        "PEP list for {} not fetched [uri={}, status={}]",
                        e.getKey(),
                        uri,
                        r.statusCode());
            }
        }
        otherLists = others;
        URI file = pageUri.resolve(main);
        log.info("Finanstilsynet PEP list file [uri={}, otherLists={}]", file, others.keySet());
        return HttpRequest.newBuilder(file)
                .timeout(Duration.ofSeconds(90))
                .header("User-Agent", "sieve-aml/1.0")
                .header("Accept", "*/*")
                .GET()
                .build();
    }

    private static HttpResponse<byte[]> get(HttpClient client, URI uri)
            throws IOException, InterruptedException {
        return client.send(
                HttpRequest.newBuilder(uri)
                        .timeout(Duration.ofSeconds(60))
                        .header("User-Agent", "sieve-aml/1.0")
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofByteArray());
    }

    /**
     * Returns the PEP list workbooks the page links, by the territory each covers ("Denmark",
     * "Faroe Islands", "Greenland"), first link of each kept.
     *
     * @param html the PEP list page
     * @return the links, possibly empty
     */
    static Map<String, String> links(String html) {
        Map<String, String> links = new LinkedHashMap<>();
        Matcher m = LINK.matcher(html);
        while (m.find()) {
            String href = m.group(1);
            String lower = href.toLowerCase(Locale.ROOT);
            String territory =
                    lower.contains("faeroe") || lower.contains("faroe")
                            ? "Faroe Islands"
                            : lower.contains("groenland") || lower.contains("greenland")
                                    ? "Greenland"
                                    : DENMARK;
            links.putIfAbsent(territory, href);
        }
        return links;
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        Map<String, Person> people = new LinkedHashMap<>();
        read(body, DENMARK, people);
        if (people.isEmpty()) {
            throw new ListIngestionException(
                    "Finanstilsynet PEP list has no persons; the file changed",
                    ListSource.DK_PEP_LIST);
        }
        for (Map.Entry<String, byte[]> other : otherLists.entrySet()) {
            Map<String, Person> extra = new LinkedHashMap<>();
            try {
                read(other.getValue(), other.getKey(), extra);
            } catch (ListIngestionException e) {
                log.warn("PEP list for {} not read [reason={}]", other.getKey(), e.getMessage());
                continue;
            }
            if (extra.isEmpty()) {
                log.warn("PEP list for {} has no rows in the expected layout", other.getKey());
            }
            people.putAll(extra);
        }
        StableIds ids = new StableIds("dk-pep-");
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Person p : people.values()) {
            entities.add(toEntity(p, ids));
        }
        return entities;
    }

    private record Person(
            String territory,
            String family,
            String given,
            LocalDate born,
            Set<String> roles,
            List<LocalDate> added) {}

    /**
     * Reads the persons of one workbook into the map.
     *
     * @param body the workbook
     * @param territory the territory the list covers
     * @param people the persons read so far, by territory, name and date of birth
     * @throws ListIngestionException if the bytes are not a workbook
     */
    private static void read(byte[] body, String territory, Map<String, Person> people)
            throws ListIngestionException {
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(body))) {
            for (Sheet sheet : workbook) {
                readSheet(sheet, territory, people);
            }
        } catch (IOException | RuntimeException e) {
            throw new ListIngestionException(
                    "Failed to read the " + territory + " PEP list workbook: " + e.getMessage(),
                    ListSource.DK_PEP_LIST,
                    e);
        }
    }

    private static void readSheet(Sheet sheet, String territory, Map<String, Person> people) {
        Map<String, Integer> columns = null;
        String heading = null;
        for (Row row : sheet) {
            if (columns == null) {
                if (row.getRowNum() > HEADER_ROWS) {
                    return;
                }
                Map<String, Integer> header = header(row);
                if (header.containsKey("efternavn") || header.containsKey("navn")) {
                    columns = header;
                }
                continue;
            }
            Integer familyColumn = column(columns, "efternavn", "navn");
            Integer givenColumn = column(columns, "fornavn");
            if (givenColumn == null) {
                givenColumn = familyColumn + 1;
            }
            String family = text(row, familyColumn);
            String given = text(row, givenColumn);
            String first = text(row, 0);
            if (family == null && first != null && familyColumn > 0) {
                heading = LEGAL_REFERENCE.matcher(first).replaceFirst("").strip();
                continue;
            }
            LocalDate born = date(row, column(columns, "fødselsdato"));
            if (family == null || (given == null && born == null)) {
                continue;
            }
            String position = text(row, column(columns, "stillingsbetegnelse"));
            Integer removedColumn = startingWith(columns, "fjernet");
            LocalDate added = date(row, startingWith(columns, "tilføjet"));
            StringBuilder role = new StringBuilder();
            if (removedColumn != null) {
                role.append("former PEP: ");
            } else if (heading != null) {
                role.append(heading).append(": ");
            }
            role.append(position == null ? "position not given" : position);
            if (removedColumn != null) {
                LocalDate removed = date(row, removedColumn);
                if (removed != null) {
                    role.append(" (removed from the list on ").append(removed).append(")");
                }
            }
            String key =
                    territory
                            + "|"
                            + family.toLowerCase(Locale.ROOT)
                            + "|"
                            + (given == null ? "" : given.toLowerCase(Locale.ROOT))
                            + "|"
                            + born;
            Person p =
                    people.computeIfAbsent(
                            key,
                            k ->
                                    new Person(
                                            territory,
                                            family,
                                            given,
                                            born,
                                            new LinkedHashSet<>(),
                                            new ArrayList<>()));
            p.roles().add(role.toString());
            if (added != null) {
                p.added().add(added);
            }
        }
    }

    private static SanctionedEntity toEntity(Person p, StableIds ids) {
        String full = p.given() == null ? p.family() : p.given() + " " + p.family();
        LocalDate listed = p.added().stream().min(LocalDate::compareTo).orElse(null);
        return new SanctionedEntity(
                ids.next(p.territory(), p.family(), p.given(), String.valueOf(p.born())),
                EntityType.INDIVIDUAL,
                ListSource.DK_PEP_LIST,
                new NameInfo(
                        full,
                        p.given(),
                        p.family(),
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
                p.born() == null ? List.of() : List.of(p.born()),
                List.of(),
                "Politically exposed person on Finanstilsynet's PEP list ("
                        + p.territory()
                        + "): "
                        + String.join("; ", p.roles()),
                List.of(
                        new SanctionsProgram(
                                "DK-PEP-LIST",
                                "Politically exposed person listed by Finanstilsynet",
                                ListSource.DK_PEP_LIST)),
                listed == null ? null : listed.atStartOfDay(ZoneOffset.UTC).toInstant(),
                Instant.now(),
                Set.of(RiskTopic.PEP),
                List.of());
    }

    private static Integer column(Map<String, Integer> columns, String... names) {
        for (String n : names) {
            if (columns.containsKey(n)) {
                return columns.get(n);
            }
        }
        return null;
    }

    private static Integer startingWith(Map<String, Integer> columns, String prefix) {
        for (Map.Entry<String, Integer> e : columns.entrySet()) {
            if (e.getKey().startsWith(prefix)) {
                return e.getValue();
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
        try {
            return LocalDate.parse(value, DATE);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
