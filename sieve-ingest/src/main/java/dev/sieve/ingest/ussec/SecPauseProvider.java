package dev.sieve.ingest.ussec;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityLink;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.LinkKind;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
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
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the U.S. Securities and Exchange Commission's Public Alert: Unregistered Soliciting
 * Entities (PAUSE) list: entities that falsely claim to be registered, licensed or located in the
 * United States when soliciting investors, fictitious regulators and international organisations,
 * and impersonators of genuine registered firms.
 *
 * <p>The list is a table of 100 rows a page, read page by page ({@code ?page=1}, {@code ?page=2}
 * and on) until a page has no rows. Each row gives the name, linked to the entity's alert page, and
 * its category, kept as a remark. Names joined by "a/k/a", "a.k.a.", "f/k/a", "d/b/a" or " / "
 * become aliases. The alert pages (address, website, notes) are not read. An impersonator carries
 * the name of a genuine firm, so its remark says a match may be that firm. Ids are {@code
 * us-sec-pause-} followed by a hash of the alert page path.
 *
 * @see <a
 *     href="https://www.sec.gov/enforcement-litigation/public-alerts-unregistered-soliciting-entities">PAUSE</a>
 */
public final class SecPauseProvider extends AbstractListProvider {

    /** The first page of the PAUSE table. */
    public static final String DEFAULT_URL =
            "https://www.sec.gov/enforcement-litigation/public-alerts-unregistered-soliciting-entities";

    /** The User-Agent the SEC asks automated clients to send: a name and a way to reach us. */
    static final String USER_AGENT = "sieve-aml/1.0 (+https://sieveaml.org)";

    private static final String SITE = "https://www.sec.gov";
    private static final int MAX_PAGES = 200;
    private static final Duration PAUSE = Duration.ofMillis(250);

    private static final Pattern ROW =
            Pattern.compile(
                    "<tr\\b[^>]*class=\"[^\"]*pause-list-page-row[^\"]*\"[^>]*>(.*?)</tr>",
                    Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern LINK =
            Pattern.compile(
                    "<a\\b[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>",
                    Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern CATEGORY =
            Pattern.compile(
                    "sub-type-secart\"[^>]*>(.*?)</td>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern AKA =
            Pattern.compile(
                    "(?i)\\s*[,;]?\\s+(?:a/k/a|a\\.k\\.a\\.|aka|f/k/a|f\\.k\\.a\\.|d/b/a)\\s+|\\s+/\\s+");
    private static final SanctionsProgram PROGRAM =
            new SanctionsProgram(
                    "PAUSE",
                    "SEC Public Alert: Unregistered Soliciting Entities",
                    ListSource.US_SEC_PAUSE);

    /** Rows of every page after the first, gathered while the request is built. */
    private volatile List<String> laterPages = List.of();

    /** Creates a provider that reads the SEC's PAUSE table. */
    public SecPauseProvider() {
        super(ListSource.US_SEC_PAUSE, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom table URI and HTTP client (for testing).
     *
     * @param sourceUri the URI of the first page of the table, without query parameters
     * @param httpClient the HTTP client to use for requests
     */
    public SecPauseProvider(URI sourceUri, HttpClient httpClient) {
        super(ListSource.US_SEC_PAUSE, sourceUri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        List<String> pages = new ArrayList<>();
        for (int page = 1; page <= MAX_PAGES; page++) {
            Thread.sleep(PAUSE.toMillis());
            URI uri = URI.create(sourceUri() + "?page=" + page);
            HttpRequest request =
                    HttpRequest.newBuilder()
                            .uri(uri)
                            .timeout(Duration.ofSeconds(60))
                            .header("Accept", "text/html")
                            .header("User-Agent", USER_AGENT)
                            .GET()
                            .build();
            HttpResponse<byte[]> response =
                    client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                throw new IOException(
                        "PAUSE page " + page + " failed [status=" + response.statusCode() + "]");
            }
            String html = new String(response.body(), StandardCharsets.UTF_8);
            if (!ROW.matcher(html).find()) {
                break;
            }
            pages.add(html);
        }
        laterPages = List.copyOf(pages);
        log.info("PAUSE pages gathered [pages={}]", pages.size() + 1);
        return builder.setHeader("User-Agent", USER_AGENT).GET().build();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        List<String> pages = new ArrayList<>();
        pages.add(new String(responseBody, StandardCharsets.UTF_8));
        pages.addAll(laterPages);
        List<SanctionedEntity> entities = parse(pages);
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "The PAUSE table has no rows", ListSource.US_SEC_PAUSE);
        }
        return entities;
    }

    /**
     * Reads the rows of the PAUSE table pages, once per alert page.
     *
     * @param pages the table pages in order
     * @return one entity per alert
     */
    static List<SanctionedEntity> parse(List<String> pages) {
        StableIds ids = new StableIds("us-sec-pause-");
        Set<String> seen = new LinkedHashSet<>();
        Instant now = Instant.now();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (String page : pages) {
            Matcher row = ROW.matcher(page);
            while (row.find()) {
                Matcher link = LINK.matcher(row.group(1));
                if (!link.find()) {
                    continue;
                }
                String url = absolute(link.group(1));
                String written = HtmlTables.text(link.group(2));
                if (written.isEmpty() || !seen.add(url)) {
                    continue;
                }
                Matcher cat = CATEGORY.matcher(row.group(1));
                String category = cat.find() ? HtmlTables.text(cat.group(1)) : "";
                entities.add(entity(ids.next(path(url)), written, category, url, now));
            }
        }
        return entities;
    }

    private static SanctionedEntity entity(
            String id, String written, String category, String url, Instant now) {
        List<String> names = new ArrayList<>();
        for (String part : AKA.split(written)) {
            String p = part.replaceAll("^[\\s,;]+|[\\s,;]+$", "").strip();
            if (!p.isEmpty() && !names.contains(p)) {
                names.add(p);
            }
        }
        if (names.isEmpty()) {
            names.add(written);
        }
        List<NameInfo> aliases = new ArrayList<>();
        for (String alias : names.subList(1, names.size())) {
            aliases.add(new NameInfo(alias, null, null, null, null, NameType.AKA, null, null));
        }
        List<String> remarks = new ArrayList<>();
        if (!category.isEmpty()) {
            remarks.add("PAUSE category: " + category);
        }
        if (category.equalsIgnoreCase("Impersonators of Genuine Firms")) {
            remarks.add(
                    "The SEC lists this name because someone impersonates a genuine firm of the"
                            + " same or a similar name; a match may be the genuine firm.");
        }
        return new SanctionedEntity(
                        id,
                        EntityType.ORGANIZATION,
                        ListSource.US_SEC_PAUSE,
                        new NameInfo(
                                names.get(0),
                                null,
                                null,
                                null,
                                null,
                                NameType.PRIMARY,
                                NameStrength.STRONG,
                                null),
                        aliases,
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        remarks.isEmpty() ? null : String.join("\n", remarks),
                        List.of(PROGRAM),
                        null,
                        now,
                        Set.of(RiskTopic.REGULATORY),
                        List.of())
                .withLinks(
                        List.of(
                                new EntityLink(
                                        url, "SEC public alert", LinkKind.SOURCE_PAGE, null)));
    }

    private static String absolute(String href) {
        String h = href.strip().replace("&amp;", "&");
        if (h.startsWith("/")) {
            return SITE + h;
        }
        return h;
    }

    private static String path(String url) {
        return url.startsWith(SITE) ? url.substring(SITE.length()) : url;
    }
}
