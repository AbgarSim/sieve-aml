package dev.sieve.ingest.usice;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityImage;
import dev.sieve.core.model.EntityLink;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.LinkKind;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.HtmlTables;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches U.S. Immigration and Customs Enforcement's (ICE) most wanted fugitives.
 *
 * <p>The ICE most wanted page lists active fugitives as cards, twelve a page, with pages addressed
 * as {@code ?page=0}, {@code ?page=1} and so on; the pager on the first page gives the last page.
 * The provider reads the first page, finds the last page number in its pager and reads the rest
 * while the request is built.
 *
 * <p>Each card becomes one individual tagged {@link RiskTopic#WANTED}. Card headings are written
 * "Family, Given" and cut short with an ellipsis when long; the photo's alternative text, which
 * holds the full name, is used then. The name is turned round to "Given Family" with the family and
 * given name kept apart. The charges ("Wanted for: ...") and any reward go into the remarks, the
 * photo is kept and the fugitive's page is linked. Ids are {@code us-ice-} plus the last part of
 * that page's address, in lower case.
 *
 * @see <a href="https://www.ice.gov/most-wanted">ICE Most Wanted</a>
 */
public final class UsIceMostWantedProvider extends AbstractListProvider {

    /** The most wanted page. */
    public static final String DEFAULT_URL = "https://www.ice.gov/most-wanted";

    private static final int MAX_PAGES = 20;

    private static final Pattern CARD =
            Pattern.compile("(?is)<li\\s+class=\"usa-card\\b(.*?)</li>");
    private static final Pattern LINK =
            Pattern.compile("(?is)<a href=\"([^\"]*/most-wanted/([^\"/?#]+))\"");
    private static final Pattern HEADING =
            Pattern.compile("(?is)<h2 class=\"usa-card__heading\">(.*?)</h2>");
    private static final Pattern IMG = Pattern.compile("(?is)<img\\b([^>]*)>");
    private static final Pattern SRC = Pattern.compile("(?is)\\bsrc=\"([^\"]*)\"");
    private static final Pattern ALT = Pattern.compile("(?is)\\balt=\"([^\"]*)\"");
    private static final Pattern TAG = Pattern.compile("(?is)<span class=\"usa-tag\">(.*?)</span>");
    private static final Pattern REWARD = Pattern.compile("(?is)class=\"ribbon Reward\"");
    private static final Pattern PAGE = Pattern.compile("href=\"\\?page=(\\d+)\"");

    private volatile List<byte[]> laterPages = List.of();

    /** Creates a provider that reads the ICE most wanted pages. */
    public UsIceMostWantedProvider() {
        super(ListSource.US_ICE_MOST_WANTED, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom page URI and HTTP client (for testing).
     *
     * @param pageUri the most wanted page, without a query
     * @param httpClient the HTTP client to use for requests
     */
    public UsIceMostWantedProvider(URI pageUri, HttpClient httpClient) {
        super(
                ListSource.US_ICE_MOST_WANTED,
                pageUri,
                "text/html",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        // The provider's own request reads the first page; it is read here too for its pager.
        String first = new String(get(client, pageUri(0)), StandardCharsets.UTF_8);
        int last = lastPage(first);
        List<byte[]> pages = new ArrayList<>();
        for (int page = 1; page <= last; page++) {
            pages.add(get(client, pageUri(page)));
        }
        laterPages = pages;
        return builder.uri(pageUri(0)).GET().build();
    }

    private URI pageUri(int page) {
        return URI.create(sourceUri() + "?page=" + page);
    }

    private static byte[] get(HttpClient client, URI uri) throws IOException, InterruptedException {
        HttpResponse<byte[]> response =
                client.send(
                        HttpRequest.newBuilder(uri)
                                .timeout(Duration.ofSeconds(60))
                                .header("Accept", "text/html")
                                .header("User-Agent", "sieve-aml/1.0")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) {
            throw new IOException(
                    "ICE most wanted page " + uri + " answered " + response.statusCode());
        }
        return response.body();
    }

    /**
     * Reads the highest page number in a page's pager.
     *
     * @param html a list page
     * @return the last page number (pages count from 0), at most {@value #MAX_PAGES} - 1
     */
    static int lastPage(String html) {
        int last = 0;
        Matcher page = PAGE.matcher(html);
        while (page.find()) {
            last = Math.max(last, Integer.parseInt(page.group(1)));
        }
        return Math.min(last, MAX_PAGES - 1);
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        List<byte[]> pages = new ArrayList<>();
        pages.add(responseBody);
        pages.addAll(laterPages);
        Instant now = Instant.now();
        Set<String> seen = new HashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (byte[] page : pages) {
            Matcher card = CARD.matcher(new String(page, StandardCharsets.UTF_8));
            while (card.find()) {
                SanctionedEntity entity = entity(card.group(1), seen, now);
                if (entity != null) {
                    entities.add(entity);
                }
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "No fugitives found on the ICE most wanted page; the page layout may have"
                            + " changed",
                    ListSource.US_ICE_MOST_WANTED);
        }
        return entities;
    }

    private SanctionedEntity entity(String card, Set<String> seen, Instant now) {
        Matcher link = LINK.matcher(card);
        Matcher heading = HEADING.matcher(card);
        if (!link.find() || !heading.find()) {
            return null;
        }
        String slug = link.group(2).toLowerCase(Locale.ROOT);
        if (!seen.add(slug)) {
            return null;
        }
        String written = HtmlTables.text(heading.group(1));
        String alt = "";
        String src = "";
        Matcher img = IMG.matcher(card);
        if (img.find()) {
            Matcher altMatch = ALT.matcher(img.group(1));
            alt = altMatch.find() ? HtmlTables.text(altMatch.group(1)) : "";
            Matcher srcMatch = SRC.matcher(img.group(1));
            src = srcMatch.find() ? HtmlTables.text(srcMatch.group(1)) : "";
        }
        if (written.endsWith("…") || written.endsWith("...")) {
            written = alt.isEmpty() ? written.replaceAll("(…|\\.\\.\\.)$", "").strip() : alt;
        }
        if (written.isEmpty()) {
            return null;
        }
        NameInfo primary = name(written);

        String pageUrl = sourceUri().resolve(HtmlTables.text(link.group(1))).toString();
        StringJoiner remarks = new StringJoiner("; ");
        Matcher tag = TAG.matcher(card);
        if (tag.find()) {
            String charges = HtmlTables.text(tag.group(1));
            if (!charges.isEmpty()) {
                remarks.add(charges);
            }
        }
        if (REWARD.matcher(card).find()) {
            remarks.add("Reward offered");
        }
        List<EntityImage> images = new ArrayList<>();
        if (!src.isEmpty()) {
            images.add(
                    new EntityImage(
                            sourceUri().resolve(src.replace(" ", "%20")).toString(),
                            null,
                            pageUrl,
                            "U.S. Immigration and Customs Enforcement",
                            null));
        }

        return new SanctionedEntity(
                        "us-ice-" + slug,
                        EntityType.INDIVIDUAL,
                        ListSource.US_ICE_MOST_WANTED,
                        primary,
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        remarks.length() == 0 ? null : remarks.toString(),
                        List.of(),
                        null,
                        now,
                        Set.of(RiskTopic.WANTED),
                        List.of())
                .withImages(images)
                .withLinks(
                        List.of(
                                new EntityLink(
                                        pageUrl,
                                        "ICE most wanted page",
                                        LinkKind.SOURCE_PAGE,
                                        null)));
    }

    /** Turns "Family, Given" round to "Given Family"; other forms are kept as written. */
    static NameInfo name(String written) {
        int comma = written.indexOf(',');
        if (comma > 0 && comma < written.length() - 1) {
            String family = written.substring(0, comma).strip();
            String given = written.substring(comma + 1).strip();
            return new NameInfo(
                    given + " " + family,
                    given,
                    family,
                    null,
                    null,
                    NameType.PRIMARY,
                    NameStrength.STRONG,
                    null);
        }
        return new NameInfo(
                written, null, null, null, null, NameType.PRIMARY, NameStrength.STRONG, null);
    }
}
