package dev.sieve.ingest.lucssf;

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
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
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
 * Fetches the administrative sanctions and measures that Luxembourg's financial regulator, the
 * Commission de Surveillance du Secteur Financier (CSSF), publishes against named companies.
 *
 * <p>The CSSF's publications page, filtered on sanctions and administrative measures, is paged
 * ({@code /page/2/}, {@code /page/3/}, ...); the provider reads the first page, then every page up
 * to the last one its page selector links to. Each publication gives its type ("Sanction
 * administrative"), the publication date, a title with the decision date and a subtitle naming the
 * subject ("... à l'encontre de KSG Agro S.A."). Publications against an unnamed subject ("à
 * l'encontre d'un réviseur d'entreprises agréé") are skipped. The publications of one subject
 * become one record, each in the remarks with its publication date, type, title and link; the
 * earliest publication date is the listing date. Ids are {@code lu-cssf-} plus a hash of the name.
 * Records are tagged {@link RiskTopic#REGULATORY}.
 *
 * @see <a href="https://www.cssf.lu/fr/publications-donnees/?content_type=1387%2C623%2C625">CSSF:
 *     sanctions and administrative measures</a>
 */
public final class LuCssfSanctionsProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.cssf.lu/fr/publications-donnees/?content_type=1387%2C623%2C625";
    private static final String SITE = "https://www.cssf.lu";
    private static final String PROGRAM = "LU-CSSF-SANCTIONS";
    private static final int MAX_PAGES = 50;
    private static final Pattern PAGE = Pattern.compile("/publications-donnees/page/(\\d+)/");
    private static final Pattern ITEM =
            Pattern.compile(
                    "<li class=\"library-element\">(.*?)"
                            + "(?=<li class=\"library-element\">|</ul>\\s*</div>|\\z)",
                    Pattern.DOTALL);
    private static final Pattern TYPE =
            Pattern.compile("class=\"library-element__type\">(.*?)</p>", Pattern.DOTALL);
    private static final Pattern PUBLISHED =
            Pattern.compile("(\\d{2})\\.(\\d{2})\\.(\\d{4})</span>");
    private static final Pattern TITLE =
            Pattern.compile(
                    "class=\"library-element__title\"><a href=\"([^\"]+)\">(.*?)</a>",
                    Pattern.DOTALL);
    private static final Pattern SUBTITLE =
            Pattern.compile("class=\"library-element__subtitle\">(.*?)</div>", Pattern.DOTALL);
    private static final Pattern SUBJECT =
            Pattern.compile("à l[’']encontre (?:de |d[’'])(.+)$", Pattern.DOTALL);

    private volatile List<String> otherPages = List.of();

    /** Creates a provider that reads the CSSF's publications page. */
    public LuCssfSanctionsProvider() {
        super(ListSource.LU_CSSF_SANCTIONS, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the first page of the filtered publications list
     * @param httpClient the HTTP client to use
     */
    public LuCssfSanctionsProvider(URI uri, HttpClient httpClient) {
        super(ListSource.LU_CSSF_SANCTIONS, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        String first = get(client, sourceUri());
        int last = 1;
        Matcher m = PAGE.matcher(first);
        while (m.find()) {
            last = Math.max(last, Integer.parseInt(m.group(1)));
        }
        List<String> pages = new ArrayList<>();
        for (int p = 2; p <= Math.min(last, MAX_PAGES); p++) {
            pages.add(get(client, pageUri(sourceUri(), p)));
        }
        log.info("CSSF sanctions pages fetched [pages={}]", pages.size() + 1);
        otherPages = pages;
        return builder.uri(sourceUri()).GET().build();
    }

    /**
     * Returns the address of a later page: the first page's path with {@code page/N/} added before
     * the query.
     *
     * @param first the first page
     * @param page the page number, from 2
     * @return the page's address
     */
    static URI pageUri(URI first, int page) {
        String s = first.toString();
        int query = s.indexOf('?');
        String path = query < 0 ? s : s.substring(0, query);
        String rest = query < 0 ? "" : s.substring(query);
        if (!path.endsWith("/")) {
            path = path + "/";
        }
        return URI.create(path + "page/" + page + "/" + rest);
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
                    "CSSF publications page failed [uri="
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
     * Builds the entities from the publication list pages.
     *
     * @param pages the pages' HTML
     * @return one entity per named subject
     * @throws ListIngestionException if the pages hold no publications
     */
    static List<SanctionedEntity> parse(List<String> pages) throws ListIngestionException {
        int items = 0;
        Map<String, List<Publication>> subjects = new LinkedHashMap<>();
        Map<String, String> names = new LinkedHashMap<>();
        for (String page : pages) {
            Matcher item = ITEM.matcher(page);
            while (item.find()) {
                items++;
                Publication p = Publication.of(item.group(1));
                if (p == null || p.subject() == null) {
                    continue;
                }
                String key = p.subject().toLowerCase(Locale.ROOT);
                names.putIfAbsent(key, p.subject());
                List<Publication> list = subjects.computeIfAbsent(key, k -> new ArrayList<>());
                if (!list.contains(p)) {
                    list.add(p);
                }
            }
        }
        if (items == 0) {
            throw new ListIngestionException(
                    "CSSF publications page holds no publications; the page changed",
                    ListSource.LU_CSSF_SANCTIONS);
        }
        StableIds ids = new StableIds("lu-cssf-");
        List<SanctionedEntity> entities = new ArrayList<>(subjects.size());
        for (Map.Entry<String, List<Publication>> e : subjects.entrySet()) {
            entities.add(toEntity(ids.next(e.getKey()), names.get(e.getKey()), e.getValue()));
        }
        return entities;
    }

    /**
     * Reads the named subject from a publication's subtitle.
     *
     * @param subtitle the subtitle text
     * @return the subject's name, or {@code null} when the publication names none
     */
    static String subject(String subtitle) {
        Matcher m = SUBJECT.matcher(subtitle.replaceAll("\\s+", " ").strip());
        if (!m.find()) {
            return null;
        }
        String name = m.group(1).strip();
        if (name.isEmpty()
                || !Character.isUpperCase(name.codePointAt(0))
                        && !Character.isDigit(name.codePointAt(0))) {
            return null;
        }
        return name;
    }

    private record Publication(
            String type, LocalDate published, String title, String link, String subject) {

        static Publication of(String html) {
            Matcher title = TITLE.matcher(html);
            Matcher subtitle = SUBTITLE.matcher(html);
            if (!title.find() || !subtitle.find()) {
                return null;
            }
            Matcher type = TYPE.matcher(html);
            Matcher published = PUBLISHED.matcher(html);
            String href = title.group(1);
            return new Publication(
                    type.find() ? HtmlTables.text(type.group(1)) : null,
                    published.find()
                            ? date(published.group(3), published.group(2), published.group(1))
                            : null,
                    HtmlTables.text(title.group(2)),
                    href.startsWith("/") ? SITE + href : href,
                    LuCssfSanctionsProvider.subject(HtmlTables.text(subtitle.group(1))));
        }

        String describe() {
            StringBuilder s = new StringBuilder();
            s.append(published == null ? "Undated" : published.toString()).append(": ");
            if (type != null && !title.startsWith(type)) {
                s.append(type).append(", ");
            }
            s.append(title).append('.');
            s.append(' ').append(link);
            return s.toString();
        }
    }

    private static SanctionedEntity toEntity(String id, String name, List<Publication> pubs) {
        List<Publication> sorted = new ArrayList<>(pubs);
        sorted.sort(
                Comparator.comparing(
                        Publication::published, Comparator.nullsLast(Comparator.reverseOrder())));
        List<String> remarks = new ArrayList<>();
        for (Publication p : sorted) {
            remarks.add(p.describe());
        }
        LocalDate earliest =
                pubs.stream()
                        .map(Publication::published)
                        .filter(d -> d != null)
                        .min(Comparator.naturalOrder())
                        .orElse(null);
        return new SanctionedEntity(
                id,
                EntityType.ENTITY,
                ListSource.LU_CSSF_SANCTIONS,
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
                                "CSSF administrative sanctions and measures",
                                ListSource.LU_CSSF_SANCTIONS)),
                earliest == null ? null : earliest.atStartOfDay(ZoneOffset.UTC).toInstant(),
                Instant.now(),
                Set.of(RiskTopic.REGULATORY),
                List.of());
    }

    private static LocalDate date(String year, String month, String day) {
        try {
            return LocalDate.of(
                    Integer.parseInt(year), Integer.parseInt(month), Integer.parseInt(day));
        } catch (DateTimeException e) {
            return null;
        }
    }
}
