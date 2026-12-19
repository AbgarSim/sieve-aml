package dev.sieve.ingest.eg;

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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
 * Fetches Egypt's domestic lists of terrorist entities and terrorists, published by the Egyptian
 * Money Laundering and Terrorist Financing Combating Unit (EMLCU) under Law 8 of 2015 on the lists
 * of terrorist entities and terrorists.
 *
 * <p>The unit's page links one Excel workbook under a name that changes with each update; the
 * provider reads the page and takes the Excel link. The workbook has three sheets: terrorists (one
 * row per listing decision, with the Arabic name, three English spellings, another name, the
 * national ID number published masked, passport, nationality, case, decision and publication),
 * terrorist entities (Arabic name, country, English and original-language names, case, Official
 * Gazette issue and updates) and legal persons (companies and associations, with registration and
 * seat).
 *
 * <p>A person listed by several decisions appears on several rows; rows with the same Arabic name
 * and the same national ID column become one entity with every decision in the remarks. The
 * national ID numbers are masked, so they are not kept as identifiers; for foreigners that column
 * holds the date of birth instead, which is read. Ids are {@code eg-mlcu-} plus a hash of the name
 * and that column (people) or the name (entities). Every entity is tagged {@link
 * RiskTopic#SANCTION}.
 *
 * @see <a href="https://mlcu.org.eg/ar/3125/">EMLCU: domestic lists of terrorist entities and
 *     terrorists</a>
 */
public final class EgTerroristsProvider extends AbstractListProvider {

    private static final String DEFAULT_PAGE = "https://mlcu.org.eg/ar/3125/";
    private static final String PROGRAM = "EG-LAW-8-2015";
    private static final String PROGRAM_NAME =
            "Egypt lists of terrorist entities and terrorists (Law 8 of 2015)";

    private static final Pattern XLSX = Pattern.compile("(?i)href=\"([^\"]+\\.xlsx)\"");
    private static final Pattern DMY =
            Pattern.compile("(\\d{1,2})\\s*/\\s*(\\d{1,2})\\s*/\\s*(\\d{4})");
    private static final Pattern ARABIC_DATE =
            Pattern.compile("(\\d{1,2})\\s+(\\p{IsArabic}+)\\s+(\\d{4})");

    /** The prefix of a nom de guerre in the other-name column ({@code حركي:}). */
    private static final Pattern NOM_DE_GUERRE = Pattern.compile("^\\s*حركي\\s*[:：]\\s*");

    private static final Map<String, Integer> MONTHS =
            Map.ofEntries(
                    Map.entry("يناير", 1),
                    Map.entry("فبراير", 2),
                    Map.entry("مارس", 3),
                    Map.entry("ابريل", 4),
                    Map.entry("أبريل", 4),
                    Map.entry("مايو", 5),
                    Map.entry("يونيو", 6),
                    Map.entry("يوليو", 7),
                    Map.entry("اغسطس", 8),
                    Map.entry("أغسطس", 8),
                    Map.entry("سبتمبر", 9),
                    Map.entry("سبتمير", 9),
                    Map.entry("اكتوبر", 10),
                    Map.entry("أكتوبر", 10),
                    Map.entry("نوفمبر", 11),
                    Map.entry("ديسمبر", 12));

    private static final DataFormatter FORMAT = new DataFormatter(Locale.ROOT);

    private final URI pageUri;

    /** Creates a provider that reads the EMLCU domestic-lists page. */
    public EgTerroristsProvider() {
        super(ListSource.EG_TERRORISTS, URI.create(DEFAULT_PAGE), "*/*");
        this.pageUri = URI.create(DEFAULT_PAGE);
    }

    /**
     * Creates a provider with a custom page URI and HTTP client (for testing).
     *
     * @param pageUri the page that links the Excel file
     * @param httpClient the HTTP client to use
     */
    public EgTerroristsProvider(URI pageUri, HttpClient httpClient) {
        super(ListSource.EG_TERRORISTS, pageUri, "*/*", httpClient, Duration.ofSeconds(90));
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
                    "EMLCU domestic-lists page failed [status=" + page.statusCode() + "]");
        }
        String link = excelLink(new String(page.body(), StandardCharsets.UTF_8));
        if (link == null) {
            throw new IOException("EMLCU domestic-lists page no longer links an Excel file");
        }
        URI file = pageUri.resolve(encodePath(link));
        log.info("EMLCU domestic list file [uri={}]", file);
        return HttpRequest.newBuilder(file)
                .timeout(Duration.ofSeconds(90))
                .header("User-Agent", "sieve-aml/1.0")
                .header("Accept", "*/*")
                .GET()
                .build();
    }

    /** The first Excel link on the page. */
    static String excelLink(String html) {
        Matcher m = XLSX.matcher(html);
        return m.find() ? m.group(1) : null;
    }

    /** Percent-encodes spaces and non-ASCII characters of a link, keeping existing escapes. */
    static String encodePath(String link) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < link.length(); ) {
            int cp = link.codePointAt(i);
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
        StableIds ids = new StableIds("eg-mlcu-");
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(responseBody))) {
            if (workbook.getNumberOfSheets() < 3) {
                throw new ListIngestionException(
                        "EMLCU workbook has "
                                + workbook.getNumberOfSheets()
                                + " sheets, expected 3; the layout changed",
                        ListSource.EG_TERRORISTS);
            }
            readPeople(workbook.getSheetAt(0), ids, entities);
            readEntities(workbook.getSheetAt(1), ids, entities);
            readLegalPersons(workbook.getSheetAt(2), ids, entities);
        } catch (ListIngestionException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new ListIngestionException(
                    "Failed to read EMLCU workbook: " + e.getMessage(),
                    ListSource.EG_TERRORISTS,
                    e);
        }
        return entities;
    }

    /** The rows of one person, in file order. */
    private static final class Person {
        final List<Row> rows = new ArrayList<>();
    }

    private static void readPeople(Sheet sheet, StableIds ids, List<SanctionedEntity> out)
            throws ListIngestionException {
        Row header = sheet.getRow(sheet.getFirstRowNum());
        if (header == null || !"الاسم".equals(text(header, 0))) {
            throw new ListIngestionException(
                    "EMLCU terrorists sheet has no 'الاسم' header; the layout changed",
                    ListSource.EG_TERRORISTS);
        }
        Map<String, Person> people = new LinkedHashMap<>();
        for (Row row : sheet) {
            if (row.getRowNum() <= header.getRowNum()) {
                continue;
            }
            String name = text(row, 0);
            if (name == null) {
                continue;
            }
            String key = (name + "|" + nullToEmpty(text(row, 5))).replaceAll("\\s+", " ");
            people.computeIfAbsent(key, k -> new Person()).rows.add(row);
        }
        for (Person person : people.values()) {
            out.add(person(person.rows, ids));
        }
    }

    private static SanctionedEntity person(List<Row> rows, StableIds ids) {
        Row first = rows.get(0);
        String arabic = text(first, 0);
        String english = text(first, 1);
        NameInfo primary =
                english != null
                        ? name(english, NameType.PRIMARY, ScriptType.LATIN)
                        : name(arabic, NameType.PRIMARY, ScriptType.ARABIC);

        Set<String> seen = new LinkedHashSet<>();
        seen.add(primary.fullName().toLowerCase(Locale.ROOT));
        List<NameInfo> aliases = new ArrayList<>();
        List<String> nationalities = new ArrayList<>();
        List<Identifier> identifiers = new ArrayList<>();
        List<LocalDate> births = new ArrayList<>();
        StringJoiner remarks = new StringJoiner("\n");
        LocalDate listed = null;
        for (Row row : rows) {
            addAlias(aliases, seen, text(row, 0), ScriptType.ARABIC);
            for (int col = 1; col <= 3; col++) {
                addAlias(aliases, seen, text(row, col), ScriptType.LATIN);
            }
            String other = text(row, 4);
            if (other != null) {
                String alias = NOM_DE_GUERRE.matcher(other).replaceFirst("");
                addAlias(aliases, seen, alias, script(alias));
            }
            LocalDate birth = arabicDate(text(row, 5));
            if (birth != null && !births.contains(birth)) {
                births.add(birth);
            }
            String passport = text(row, 6);
            if (passport != null
                    && identifiers.stream().noneMatch(i -> i.value().equals(passport))) {
                identifiers.add(new Identifier(IdentifierType.PASSPORT, passport, null, null));
            }
            String nationality = text(row, 7);
            if (nationality != null) {
                for (String n : nationality.split("/")) {
                    if (!n.isBlank() && !nationalities.contains(n.strip())) {
                        nationalities.add(n.strip());
                    }
                }
            }
            LocalDate published = firstDate(row.getCell(10));
            if (published != null && (listed == null || published.isBefore(listed))) {
                listed = published;
            }
            StringJoiner decision = new StringJoiner("; ");
            String number = text(row, 9);
            if (number != null) {
                decision.add("Listing decision " + number.replace('-', '/'));
            }
            String publishedText = dateText(row.getCell(10));
            if (publishedText != null) {
                decision.add("published " + publishedText);
            }
            String issue = text(row, 11);
            if (issue != null) {
                decision.add("Official Gazette issue " + issue);
            }
            String caseNumber = text(row, 8);
            if (caseNumber != null) {
                decision.add("case " + caseNumber);
            }
            if (decision.length() > 0) {
                remarks.add(decision.toString());
            }
        }

        return new SanctionedEntity(
                ids.next(arabic, nullToEmpty(text(first, 5))),
                EntityType.INDIVIDUAL,
                ListSource.EG_TERRORISTS,
                primary,
                aliases,
                List.of(),
                identifiers,
                nationalities,
                List.of(),
                births,
                List.of(),
                remarks.length() == 0 ? null : remarks.toString(),
                List.of(new SanctionsProgram(PROGRAM, PROGRAM_NAME, ListSource.EG_TERRORISTS)),
                listed == null ? null : listed.atStartOfDay(ZoneOffset.UTC).toInstant(),
                Instant.now(),
                Set.of(RiskTopic.SANCTION),
                List.of());
    }

    private static void readEntities(Sheet sheet, StableIds ids, List<SanctionedEntity> out)
            throws ListIngestionException {
        Row header = headerRow(sheet, "اسم الكيان");
        for (Row row : sheet) {
            if (row.getRowNum() <= header.getRowNum()) {
                continue;
            }
            String arabic = text(row, 1);
            if (arabic == null) {
                continue;
            }
            String english = text(row, 3);
            NameInfo primary =
                    english != null
                            ? name(english, NameType.PRIMARY, ScriptType.LATIN)
                            : name(arabic, NameType.PRIMARY, ScriptType.ARABIC);
            Set<String> seen = new LinkedHashSet<>();
            seen.add(primary.fullName().toLowerCase(Locale.ROOT));
            List<NameInfo> aliases = new ArrayList<>();
            addAlias(aliases, seen, arabic, ScriptType.ARABIC);
            String original = text(row, 4);
            if (original != null) {
                for (String part : original.split("\\s+/\\s+")) {
                    addAlias(aliases, seen, part, script(part));
                }
            }
            String country = text(row, 2);
            StringJoiner remarks = new StringJoiner("\n");
            if (country != null) {
                remarks.add("Country: " + country);
            }
            addRemark(remarks, "Case", text(row, 5));
            addRemark(remarks, "Official Gazette", text(row, 6));
            addRemark(remarks, "Updates", text(row, 7));
            out.add(
                    entity(
                            ids.next(arabic),
                            primary,
                            aliases,
                            List.of(),
                            List.of(),
                            remarks,
                            gazetteDate(text(row, 6))));
        }
    }

    private static void readLegalPersons(Sheet sheet, StableIds ids, List<SanctionedEntity> out)
            throws ListIngestionException {
        Row header = headerRow(sheet, "اسم الشخص الاعتباري");
        for (Row row : sheet) {
            if (row.getRowNum() <= header.getRowNum()) {
                continue;
            }
            String cell = text(row, 1);
            if (cell == null) {
                continue;
            }
            // The first line is the name; the lines after it name the owners.
            String[] lines = cell.split("\\s*\\n\\s*", 2);
            String arabic = lines[0].strip();
            StringJoiner remarks = new StringJoiner("\n");
            if (lines.length > 1) {
                remarks.add(lines[1].replaceAll("\\s+", " "));
            }
            String registration = text(row, 2);
            List<Identifier> identifiers =
                    registration == null
                            ? List.of()
                            : List.of(
                                    new Identifier(
                                            IdentifierType.REGISTRATION_NUMBER,
                                            registration,
                                            "EG",
                                            null));
            String seat = text(row, 3);
            List<Address> addresses =
                    seat == null
                            ? List.of()
                            : List.of(new Address(null, null, null, null, "EG", seat));
            addRemark(remarks, "Case", text(row, 4));
            addRemark(remarks, "Official Gazette", text(row, 5));
            addRemark(remarks, "Updates", text(row, 6));
            out.add(
                    entity(
                            ids.next(arabic),
                            name(arabic, NameType.PRIMARY, ScriptType.ARABIC),
                            List.of(),
                            addresses,
                            identifiers,
                            remarks,
                            gazetteDate(text(row, 5))));
        }
    }

    private static SanctionedEntity entity(
            String id,
            NameInfo primary,
            List<NameInfo> aliases,
            List<Address> addresses,
            List<Identifier> identifiers,
            StringJoiner remarks,
            LocalDate listed) {
        return new SanctionedEntity(
                id,
                EntityType.ENTITY,
                ListSource.EG_TERRORISTS,
                primary,
                aliases,
                addresses,
                identifiers,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                remarks.length() == 0 ? null : remarks.toString(),
                List.of(new SanctionsProgram(PROGRAM, PROGRAM_NAME, ListSource.EG_TERRORISTS)),
                listed == null ? null : listed.atStartOfDay(ZoneOffset.UTC).toInstant(),
                Instant.now(),
                Set.of(RiskTopic.SANCTION),
                List.of());
    }

    private static Row headerRow(Sheet sheet, String nameHeader) throws ListIngestionException {
        for (Row row : sheet) {
            if (row.getRowNum() > 5) {
                break;
            }
            String value = text(row, 1);
            if (value != null && value.startsWith(nameHeader)) {
                return row;
            }
        }
        throw new ListIngestionException(
                "EMLCU sheet '"
                        + sheet.getSheetName()
                        + "' has no '"
                        + nameHeader
                        + "' header; the layout changed",
                ListSource.EG_TERRORISTS);
    }

    private static void addRemark(StringJoiner remarks, String label, String value) {
        if (value != null) {
            remarks.add(label + ": " + value.replaceAll("\\s+", " "));
        }
    }

    private static void addAlias(
            List<NameInfo> aliases, Set<String> seen, String value, ScriptType script) {
        if (value == null) {
            return;
        }
        String v = value.replaceAll("\\s+", " ").strip();
        if (!v.isEmpty() && seen.add(v.toLowerCase(Locale.ROOT))) {
            aliases.add(name(v, NameType.AKA, script));
        }
    }

    private static NameInfo name(String full, NameType type, ScriptType script) {
        String v = full.replaceAll("\\s+", " ").strip();
        return new NameInfo(
                v,
                null,
                null,
                null,
                null,
                type,
                v.contains(" ") ? NameStrength.STRONG : NameStrength.WEAK,
                script);
    }

    private static ScriptType script(String value) {
        for (int i = 0; i < value.length(); ) {
            int cp = value.codePointAt(i);
            Character.UnicodeScript s = Character.UnicodeScript.of(cp);
            if (s == Character.UnicodeScript.ARABIC) {
                return ScriptType.ARABIC;
            }
            if (s == Character.UnicodeScript.CYRILLIC) {
                return ScriptType.CYRILLIC;
            }
            i += Character.charCount(cp);
        }
        return ScriptType.LATIN;
    }

    /** Reads a date such as {@code 31 ديسمبر 1979}; anything else gives null. */
    static LocalDate arabicDate(String value) {
        if (value == null) {
            return null;
        }
        Matcher m = ARABIC_DATE.matcher(arabicDigits(value));
        if (!m.find()) {
            return null;
        }
        Integer month = MONTHS.get(m.group(2));
        if (month == null) {
            return null;
        }
        try {
            return LocalDate.of(Integer.parseInt(m.group(3)), month, Integer.parseInt(m.group(1)));
        } catch (DateTimeException e) {
            return null;
        }
    }

    /**
     * The publication date in an Official Gazette cell, such as {@code ... بتاريخ 18 مايو 2017}.
     */
    private static LocalDate gazetteDate(String value) {
        return arabicDate(value);
    }

    /** The first date in a publication cell: an Excel date, or the first {@code d/m/yyyy}. */
    private static LocalDate firstDate(Cell cell) {
        if (cell == null) {
            return null;
        }
        if (cell.getCellType() == CellType.NUMERIC) {
            return DateUtil.getLocalDateTime(cell.getNumericCellValue()).toLocalDate();
        }
        Matcher m = DMY.matcher(FORMAT.formatCellValue(cell));
        if (!m.find()) {
            return null;
        }
        try {
            return LocalDate.of(
                    Integer.parseInt(m.group(3)),
                    Integer.parseInt(m.group(2)),
                    Integer.parseInt(m.group(1)));
        } catch (DateTimeException e) {
            return null;
        }
    }

    /** The publication cell as text: an Excel date as ISO, otherwise the cell on one line. */
    private static String dateText(Cell cell) {
        if (cell == null) {
            return null;
        }
        if (cell.getCellType() == CellType.NUMERIC) {
            return firstDate(cell).toString();
        }
        String value = FORMAT.formatCellValue(cell).replaceAll("\\s+", " ").strip();
        return value.isEmpty() ? null : value;
    }

    private static String arabicDigits(String value) {
        StringBuilder out = new StringBuilder(value.length());
        for (char c : value.toCharArray()) {
            out.append(c >= '٠' && c <= '٩' ? (char) ('0' + (c - '٠')) : c);
        }
        return out.toString();
    }

    private static String text(Row row, int index) {
        Cell cell = row.getCell(index);
        if (cell == null) {
            return null;
        }
        String value =
                FORMAT.formatCellValue(cell).replace('\u00a0', ' ').replace("\u200f", "").strip();
        return value.isEmpty() || value.equals("-") ? null : value;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
