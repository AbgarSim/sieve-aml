package dev.sieve.ingest.uscftc;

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
import dev.sieve.ingest.HtmlTables;
import dev.sieve.ingest.StableIds;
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
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the parties named in the enforcement actions of the U.S. Commodity Futures Trading
 * Commission (CFTC).
 *
 * <p>The CFTC's enforcement actions page is paged ({@code ?page=1}, {@code ?page=2}, ...); the
 * provider reads the first page, then every page up to the last one its pager links to. Each row
 * gives the date, the press release and links to the case documents, titled "Type: Name" or "Type,
 * CFTC v. Name" ("Administrative Order: Michael Talento", "Complaint, CFTC v. Backward Hat Capital
 * Fund LP, et al."). The party is the text after "CFTC v." or the first colon, without "et al." and
 * a trailing ellipsis; a title cut short with an ellipsis is joined to the full name in the same
 * row when there is one. "A and B" is split into two parties when both sides have two words or more
 * and the first has no company word. Documents without a party (whistleblower award orders) are
 * skipped. A party whose name holds a company word (LLC, Inc., Fund, Capital, ...) is an {@link
 * EntityType#ENTITY}, any other an {@link EntityType#INDIVIDUAL}; the page does not say which. Some
 * documents name only a surname ("Alexandre"). The documents of one party become one record, each
 * in the remarks with its date, type, press release title and link. Ids are {@code us-cftc-} plus a
 * hash of the name. Records are tagged {@link RiskTopic#REGULATORY}.
 *
 * @see <a href="https://www.cftc.gov/LawRegulation/EnforcementActions/index.htm">CFTC: enforcement
 *     actions</a>
 */
public final class UsCftcEnforcementProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.cftc.gov/LawRegulation/EnforcementActions/index.htm";
    private static final String SITE = "https://www.cftc.gov";
    private static final String PROGRAM = "US-CFTC-ENFORCEMENT";
    private static final int MAX_PAGES = 400;
    private static final Pattern PAGE = Pattern.compile("href=\"\\?page=(\\d+)\"");
    private static final Pattern TBODY = Pattern.compile("<tbody>(.*?)</tbody>", Pattern.DOTALL);
    private static final Pattern ROW = Pattern.compile("<tr>(.*?)</tr>", Pattern.DOTALL);
    private static final Pattern DATE = Pattern.compile("datetime=\"(\\d{4}-\\d{2}-\\d{2})");
    private static final Pattern RELEASE =
            Pattern.compile(
                    "views-field-title\"><a href=\"([^\"]+)\"[^>]*>(.*?)</a>", Pattern.DOTALL);
    private static final Pattern DOCUMENT =
            Pattern.compile("<li><a href=\"([^\"]+)\"[^>]*>(.*?)</a></li>", Pattern.DOTALL);
    private static final Pattern VERSUS = Pattern.compile("\\bCFTC v\\.?\\s+");
    private static final Pattern ET_AL =
            Pattern.compile(",?\\s+et\\.? al\\.?\\s*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern ELLIPSIS = Pattern.compile("\\s*(?:…|\\.\\.\\.)\\s*$");
    private static final Pattern COMPANY =
            Pattern.compile(
                    "\\b(?:LLC|L\\.L\\.C|LLP|LP|L\\.P|Inc|Ltd|Limited|Corp|Corporation|Company|Co"
                            + "|S\\.A|SA|GmbH|AG|PLC|plc|N\\.A|Bank|Group|Fund|Funds|Capital"
                            + "|Holdings?|Trust|Markets?|Exchange|Partners|Associates|Management"
                            + "|Trading|Investments?|Securities|Financial|Futures|FX|Global"
                            + "|International|Estate|Ventures|Advisors|Advisers|Services"
                            + "|Technologies|Pool|Foundation|DAO)\\b");

    private volatile List<String> otherPages = List.of();

    /** Creates a provider that reads the CFTC's enforcement actions page. */
    public UsCftcEnforcementProvider() {
        super(ListSource.US_CFTC_ENFORCEMENT, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the first page of the enforcement actions
     * @param httpClient the HTTP client to use
     */
    public UsCftcEnforcementProvider(URI uri, HttpClient httpClient) {
        super(ListSource.US_CFTC_ENFORCEMENT, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        String first = get(client, sourceUri());
        int last = 0;
        Matcher m = PAGE.matcher(first);
        while (m.find()) {
            last = Math.max(last, Integer.parseInt(m.group(1)));
        }
        List<String> pages = new ArrayList<>();
        for (int p = 1; p <= Math.min(last, MAX_PAGES); p++) {
            pages.add(get(client, pageUri(sourceUri(), p)));
        }
        log.info("CFTC enforcement pages fetched [pages={}]", pages.size() + 1);
        otherPages = pages;
        return builder.uri(sourceUri()).GET().build();
    }

    /**
     * Returns the address of a later page.
     *
     * @param first the first page
     * @param page the page number, from 1 (the first page is 0)
     * @return the page's address
     */
    static URI pageUri(URI first, int page) {
        String s = first.toString();
        return URI.create(s + (s.contains("?") ? "&" : "?") + "page=" + page);
    }

    private static String get(HttpClient client, URI uri) throws IOException, InterruptedException {
        HttpResponse<byte[]> r =
                client.send(
                        HttpRequest.newBuilder(uri)
                                .timeout(Duration.ofSeconds(60))
                                .header("Accept", "text/html")
                                .header("User-Agent", "sieve-aml/1.0")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (r.statusCode() != 200) {
            throw new IOException(
                    "CFTC enforcement page failed [uri="
                            + uri
                            + ", status="
                            + r.statusCode()
                            + "]");
        }
        return new String(r.body(), StandardCharsets.UTF_8);
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<String> pages = new ArrayList<>();
        pages.add(new String(body, StandardCharsets.UTF_8));
        pages.addAll(otherPages);
        return parse(pages);
    }

    /**
     * Builds the entities from the enforcement action pages.
     *
     * @param pages the pages' HTML
     * @return one entity per named party
     * @throws ListIngestionException if the pages hold no actions
     */
    static List<SanctionedEntity> parse(List<String> pages) throws ListIngestionException {
        int rows = 0;
        Map<String, Party> parties = new LinkedHashMap<>();
        for (String page : pages) {
            Matcher tbody = TBODY.matcher(page);
            if (!tbody.find()) {
                continue;
            }
            Matcher row = ROW.matcher(tbody.group(1));
            while (row.find()) {
                rows++;
                readRow(row.group(1), parties);
            }
        }
        if (rows == 0) {
            throw new ListIngestionException(
                    "CFTC enforcement actions page holds no actions; the page changed",
                    ListSource.US_CFTC_ENFORCEMENT);
        }
        StableIds ids = new StableIds("us-cftc-");
        List<SanctionedEntity> entities = new ArrayList<>(parties.size());
        for (Map.Entry<String, Party> e : parties.entrySet()) {
            entities.add(e.getValue().toEntity(ids.next(e.getKey())));
        }
        return entities;
    }

    private static void readRow(String html, Map<String, Party> parties) {
        Matcher date = DATE.matcher(html);
        LocalDate day = date.find() ? date(date.group(1)) : null;
        Matcher release = RELEASE.matcher(html);
        String releaseTitle = release.find() ? HtmlTables.text(release.group(2)) : null;
        List<String> rowKeys = new ArrayList<>();
        List<String[]> truncated = new ArrayList<>();
        Matcher doc = DOCUMENT.matcher(html);
        while (doc.find()) {
            String title = HtmlTables.text(doc.group(2));
            String link = absolute(doc.group(1));
            String[] split = split(title);
            if (split == null) {
                continue;
            }
            Document d = new Document(day, split[0], releaseTitle, link);
            if (ELLIPSIS.matcher(split[1]).find()) {
                truncated.add(new String[] {split[1], split[0], link});
                continue;
            }
            for (String name : parties(split[1])) {
                String key = name.toLowerCase(Locale.ROOT);
                parties.computeIfAbsent(key, k -> new Party(name)).add(d);
                rowKeys.add(key);
            }
        }
        for (String[] t : truncated) {
            String name = clean(ELLIPSIS.matcher(t[0]).replaceFirst(""));
            if (name.isEmpty()) {
                continue;
            }
            String key = name.toLowerCase(Locale.ROOT);
            String target = rowKeys.stream().filter(k -> k.startsWith(key)).findFirst().orElse(key);
            parties.computeIfAbsent(target, k -> new Party(name))
                    .add(new Document(day, t[1], releaseTitle, t[2]));
        }
    }

    /**
     * Splits a document title into its type and party text.
     *
     * @param title the link text
     * @return the type and the party text, or {@code null} when the title names no party
     */
    static String[] split(String title) {
        String t = title.replaceAll("\\s+", " ").strip();
        Matcher versus = VERSUS.matcher(t);
        if (versus.find()) {
            String type = t.substring(0, versus.start()).replaceAll("[,:\\s]+$", "").strip();
            return new String[] {type, t.substring(versus.end()).strip()};
        }
        int colon = t.indexOf(": ");
        if (colon <= 0) {
            return null;
        }
        return new String[] {t.substring(0, colon).strip(), t.substring(colon + 2).strip()};
    }

    /**
     * Reads the parties from the party text of a document title.
     *
     * @param text the text after "CFTC v." or the colon
     * @return the parties' names, empty when none is left
     */
    static List<String> parties(String text) {
        String s = clean(text);
        if (s.isEmpty()) {
            return List.of();
        }
        int and = s.indexOf(" and ");
        if (and > 0 && s.indexOf(" and ", and + 5) < 0) {
            String left = s.substring(0, and).strip();
            String right = s.substring(and + 5).strip();
            if (left.contains(" ") && right.contains(" ") && !COMPANY.matcher(left).find()) {
                return List.of(left, right);
            }
        }
        return List.of(s);
    }

    private static String clean(String text) {
        String s = ET_AL.matcher(text.strip()).replaceFirst("");
        s = s.replaceFirst("(?i)^(?:in re:?|in the matter of)\\s+", "");
        return s.replaceAll("[,;\\s]+$", "").strip();
    }

    private record Document(LocalDate date, String type, String release, String link) {

        String describe() {
            StringBuilder s = new StringBuilder();
            s.append(date == null ? "Undated" : date.toString()).append(": ").append(type);
            if (release != null) {
                s.append(" (").append(release).append(')');
            }
            return s.append(". ").append(link).toString();
        }
    }

    private static final class Party {

        private final String name;
        private final List<Document> documents = new ArrayList<>();

        Party(String name) {
            this.name = name;
        }

        void add(Document d) {
            if (!documents.contains(d)) {
                documents.add(d);
            }
        }

        SanctionedEntity toEntity(String id) {
            List<Document> sorted = new ArrayList<>(documents);
            sorted.sort(
                    Comparator.comparing(
                            Document::date, Comparator.nullsLast(Comparator.reverseOrder())));
            List<String> remarks = new ArrayList<>();
            for (Document d : sorted) {
                remarks.add(d.describe());
            }
            LocalDate earliest =
                    documents.stream()
                            .map(Document::date)
                            .filter(d -> d != null)
                            .min(Comparator.naturalOrder())
                            .orElse(null);
            boolean company = COMPANY.matcher(name).find();
            return new SanctionedEntity(
                    id,
                    company ? EntityType.ENTITY : EntityType.INDIVIDUAL,
                    ListSource.US_CFTC_ENFORCEMENT,
                    new NameInfo(
                            name,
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
                    String.join("\n", remarks),
                    List.of(
                            new SanctionsProgram(
                                    PROGRAM,
                                    "CFTC enforcement actions",
                                    ListSource.US_CFTC_ENFORCEMENT)),
                    earliest == null ? null : earliest.atStartOfDay(ZoneOffset.UTC).toInstant(),
                    Instant.now(),
                    Set.of(RiskTopic.REGULATORY),
                    List.of());
        }
    }

    private static String absolute(String href) {
        return href.startsWith("/") ? SITE + href : href;
    }

    private static LocalDate date(String value) {
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
