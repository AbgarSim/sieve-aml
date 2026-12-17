package dev.sieve.ingest.th;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Gender;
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
import dev.sieve.ingest.HtmlTables;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the Thailand List: the persons designated under section 7 of Thailand's Counter-Terrorism
 * and Proliferation of Weapon of Mass Destruction Financing Act B.E. 2559 (2016), published by the
 * Anti-Money Laundering Office (AMLO).
 *
 * <p>AMLO's public designated-persons page shows the whole list in one table: the name in Thai and
 * in English, the national ID number (published masked, so left out), passport numbers with their
 * expiry dates, and the status. Rows the office has blanked out (no name in either script) are
 * skipped. Each row links a detail page whose number is stable, so ids are {@code th-amlo-} plus
 * that number. All entries carry a Thai title, so they are typed as individuals; {@code นาย} (Mr)
 * marks them male.
 *
 * @see <a href="https://aps.amlo.go.th/aps/public/dplth/">AMLO: Thailand List</a>
 */
public final class ThAmloProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://aps.amlo.go.th/aps/public/dplth/";
    private static final String PROGRAM = "TH-AMLO-S7";

    private static final Pattern DETAIL = Pattern.compile("dplth/detail/(\\d+)");
    private static final Pattern THAI_TITLE = Pattern.compile("^(นางสาว|นาย|นาง)\\s*");
    private static final Pattern ENGLISH_TITLE = Pattern.compile("(?i)^(?:mr|mrs|ms|miss)\\.?\\s+");

    private static final int PARALLEL = 6;
    private static final int MAX_DETAILS = 2000;
    private static final Pattern FIELD =
            Pattern.compile("(?s)<th[^>]*>(.*?)</th>\\s*<td[^>]*>(.*?)</td>");
    private static final Pattern BE_DATE = Pattern.compile("(\\d{1,2})-(\\d{1,2})-(\\d{4})");
    private static final Pattern ORDINAL = Pattern.compile("^\\d+\\s*\\.\\s*");
    private static final Pattern ADDRESS_LABELS = Pattern.compile("เลขที่|ตำบล|อำเภอ|จังหวัด");
    private static final Pattern NATIONAL_ID = Pattern.compile("\\b(\\d{13})\\b");

    private volatile Map<String, String> details = Map.of();

    /** A passport number, optionally followed by {@code (วันหมดอายุ dd/mm/yyyy)} ("expires"). */
    private static final Pattern PASSPORT =
            Pattern.compile(
                    "\\b([A-Za-z]{1,2}\\d{5,9})\\b(?:\\s*\\(\\s*วันหมดอายุ\\s*(\\d{1,2}/\\d{1,2}/\\d{4})\\s*\\))?");

    /** Creates a provider that reads AMLO's designated-persons page. */
    public ThAmloProvider() {
        super(ListSource.TH_AMLO, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the page that holds the list table
     * @param httpClient the HTTP client to use
     */
    public ThAmloProvider(URI uri, HttpClient httpClient) {
        super(ListSource.TH_AMLO, uri, "text/html", httpClient, Duration.ofSeconds(90));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        List<String> ids = new ArrayList<>();
        for (List<List<String>> table : HtmlTables.tables(get(client, sourceUri()))) {
            for (List<String> row : table) {
                if (row.size() < 8 || (clean(row.get(1)) == null && clean(row.get(2)) == null)) {
                    continue;
                }
                Matcher m = DETAIL.matcher(row.get(7));
                if (m.find()) {
                    ids.add(m.group(1));
                }
            }
        }
        if (ids.size() > MAX_DETAILS) {
            throw new IOException("AMLO list links too many detail pages: " + ids.size());
        }
        Map<String, Future<String>> pending = new LinkedHashMap<>();
        Semaphore permits = new Semaphore(PARALLEL);
        Map<String, String> fetched = new LinkedHashMap<>();
        int failed = 0;
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (String id : ids) {
                URI uri = sourceUri().resolve("detail/" + id);
                pending.put(
                        id,
                        pool.submit(
                                () -> {
                                    permits.acquire();
                                    try {
                                        return get(client, uri);
                                    } finally {
                                        permits.release();
                                    }
                                }));
            }
            for (Map.Entry<String, Future<String>> e : pending.entrySet()) {
                try {
                    fetched.put(e.getKey(), e.getValue().get());
                } catch (ExecutionException ex) {
                    failed++;
                }
            }
        }
        log.info("TH AMLO detail pages fetched [pages={}, failed={}]", fetched.size(), failed);
        details = fetched;
        return builder.GET().build();
    }

    private static String get(HttpClient client, URI uri) throws IOException, InterruptedException {
        HttpResponse<byte[]> r =
                client.send(
                        HttpRequest.newBuilder(uri)
                                .timeout(Duration.ofSeconds(60))
                                .header("User-Agent", "sieve-aml/1.0")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (r.statusCode() != 200) {
            throw new IOException(
                    "AMLO page failed [uri=" + uri + ", status=" + r.statusCode() + "]");
        }
        return new String(r.body(), StandardCharsets.UTF_8);
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) {
        return parse(new String(body, StandardCharsets.UTF_8), details);
    }

    /**
     * Builds the entities from the list page and the detail pages fetched for it.
     *
     * @param html the list page
     * @param detailPages detail pages by their number
     * @return one entity per named row
     */
    static List<SanctionedEntity> parse(String html, Map<String, String> detailPages) {
        List<SanctionedEntity> entities = new ArrayList<>();
        boolean header = false;
        for (List<List<String>> table : HtmlTables.tables(html)) {
            for (List<String> row : table) {
                if (row.size() < 8 || !DETAIL.matcher(row.get(7)).find()) {
                    continue;
                }
                header = true;
                SanctionedEntity e = parseRow(row, detailPages);
                if (e != null) {
                    entities.add(e);
                }
            }
        }
        if (!header) {
            throw new ListIngestionException(
                    "AMLO designated-persons page has no list rows; the layout changed",
                    ListSource.TH_AMLO);
        }
        return entities;
    }

    private static SanctionedEntity parseRow(List<String> row, Map<String, String> detailPages) {
        Matcher detail = DETAIL.matcher(row.get(7));
        detail.find();
        Map<String, String> fields = fields(detailPages.getOrDefault(detail.group(1), ""));
        String thai = stripOrdinal(clean(row.get(1)));
        String english = stripOrdinal(clean(row.get(2)));
        if (thai == null && english == null) {
            return null;
        }
        Gender gender = null;
        if (thai != null) {
            Matcher title = THAI_TITLE.matcher(thai);
            if (title.find()) {
                gender = title.group(1).equals("นาย") ? Gender.MALE : Gender.FEMALE;
                thai = thai.substring(title.end()).strip();
            }
        }
        if (english != null) {
            english = ENGLISH_TITLE.matcher(english).replaceFirst("").strip();
        }

        List<NameInfo> names = new ArrayList<>();
        if (english != null && !english.isEmpty()) {
            names.add(name(english, ScriptType.LATIN, names.isEmpty()));
        }
        if (thai != null && !thai.isEmpty()) {
            names.add(name(thai, ScriptType.OTHER, names.isEmpty()));
        }
        if (names.isEmpty()) {
            return null;
        }

        String alias = fields.get("ฉายา");
        if (alias != null) {
            for (String a : alias.split("\\s*[,;]\\s*")) {
                if (!a.isBlank()) {
                    names.add(name(a.strip(), script(a), false));
                }
            }
        }

        List<Identifier> ids = new ArrayList<>();
        String nationalId = fields.get("เลขประจำตัวประชาชน");
        if (nationalId != null) {
            Matcher m = NATIONAL_ID.matcher(nationalId);
            if (m.find()) {
                ids.add(new Identifier(IdentifierType.NATIONAL_ID, m.group(1), "TH", null));
            }
        }
        String registration = fields.get("เลขทะเบียนนิติบุคคล");
        if (registration != null) {
            ids.add(new Identifier(IdentifierType.REGISTRATION_NUMBER, registration, "TH", null));
        }
        List<LocalDate> births = new ArrayList<>();
        LocalDate birth = buddhistDate(fields.get("วัน เดือน ปี เกิด"));
        if (birth != null) {
            births.add(birth);
        }
        List<Address> addresses = new ArrayList<>();
        for (String key : List.of("ที่อยู่1", "ที่อยู่2")) {
            String a = fields.get(key);
            if (a != null && !ADDRESS_LABELS.matcher(a).replaceAll("").isBlank()) {
                addresses.add(new Address(null, null, null, null, "TH", a));
            }
        }
        String nationality = fields.get("สัญชาติ");
        String passports = clean(row.get(4));
        if (passports != null) {
            Matcher p = PASSPORT.matcher(passports);
            while (p.find()) {
                ids.add(
                        new Identifier(
                                IdentifierType.PASSPORT,
                                p.group(1).toUpperCase(Locale.ROOT),
                                null,
                                p.group(2) == null ? null : "Expires " + p.group(2)));
            }
        }
        String group = clean(row.get(5));
        String status = clean(row.get(6));
        StringBuilder remarks = new StringBuilder();
        String order = fields.get("เลขที่คำสั่ง");
        if (order != null) {
            remarks.append("Designation order: ").append(order);
        }
        if (group != null) {
            if (remarks.length() > 0) {
                remarks.append('\n');
            }
            remarks.append("Group: ").append(group);
        }
        if (status != null) {
            if (remarks.length() > 0) {
                remarks.append('\n');
            }
            remarks.append("Status: ").append(status);
        }

        SanctionedEntity entity =
                new SanctionedEntity(
                        "th-amlo-" + detail.group(1),
                        EntityType.INDIVIDUAL,
                        ListSource.TH_AMLO,
                        names.get(0),
                        names.subList(1, names.size()),
                        addresses,
                        ids,
                        nationality == null ? List.of() : List.of(nationality),
                        List.of(),
                        births,
                        List.of(),
                        remarks.length() == 0 ? null : remarks.toString(),
                        List.of(
                                new SanctionsProgram(
                                        PROGRAM,
                                        "Thailand List: persons designated under section 7 of the"
                                                + " Counter-Terrorism and Proliferation Financing"
                                                + " Act B.E. 2559",
                                        ListSource.TH_AMLO)),
                        null,
                        Instant.now(),
                        Set.of(RiskTopic.SANCTION),
                        List.of());
        return gender == null ? entity : entity.withGender(gender);
    }

    /** The label/value rows of a detail page, with blank values left out. */
    static Map<String, String> fields(String html) {
        Map<String, String> out = new LinkedHashMap<>();
        Matcher m = FIELD.matcher(html);
        while (m.find()) {
            String key = clean(m.group(1));
            String value = clean(m.group(2));
            if (key != null && value != null) {
                out.put(key, value);
            }
        }
        return out;
    }

    /** Reads {@code dd-mm-yyyy} in the Buddhist era (543 years ahead of the Gregorian). */
    static LocalDate buddhistDate(String value) {
        if (value == null) {
            return null;
        }
        Matcher m = BE_DATE.matcher(value);
        if (!m.find()) {
            return null;
        }
        try {
            return LocalDate.of(
                    Integer.parseInt(m.group(3)) - 543,
                    Integer.parseInt(m.group(2)),
                    Integer.parseInt(m.group(1)));
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static String stripOrdinal(String name) {
        return name == null ? null : ORDINAL.matcher(name).replaceFirst("");
    }

    private static ScriptType script(String s) {
        return s.chars().anyMatch(c -> c >= 0x0E00 && c <= 0x0E7F)
                ? ScriptType.OTHER
                : ScriptType.LATIN;
    }

    private static NameInfo name(String full, ScriptType script, boolean primary) {
        return new NameInfo(
                full,
                null,
                null,
                null,
                null,
                primary ? NameType.PRIMARY : NameType.AKA,
                NameStrength.STRONG,
                script);
    }

    private static String clean(String cell) {
        String text = HtmlTables.text(cell);
        if (text == null) {
            return null;
        }
        String t = text.replaceAll("\\s+", " ").strip();
        return t.isEmpty() ? null : t;
    }
}
