package dev.sieve.ingest.rwparl;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityImage;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the members of Rwanda's parliament, the Senate and the Chamber of Deputies, from the
 * Parliament's member list, as politically exposed persons.
 *
 * <p>The list ({@code /parliament/members}) is server-rendered with a Senate panel and a Deputies
 * panel, each with the bureau (president or speaker and the two vice-presidents or deputy speakers)
 * and a grid of members. Each card gives the name ("Hon. ..."), the position, a photo, a link to
 * the profile and, in the grid, the gender. A panel whose grid does not fit on the page ends with a
 * "Load more" link; the provider follows those links as the page gives them, up to {@value
 * #MAX_PAGES} of them, and reads the cards in each answer as members of that link's chamber. Ids
 * are {@code rw-mp-} plus the profile slug. Tagged {@link RiskTopic#PEP}, so the public site does
 * not publish these records.
 *
 * @see <a href="https://www.parliament.gov.rw/parliament/members">Parliament of Rwanda members</a>
 */
public final class RwParliamentProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.parliament.gov.rw/parliament/members";
    private static final String SITE = "https://www.parliament.gov.rw";
    private static final int MAX_PAGES = 20;
    private static final String DEPUTIES_PANEL = "data-admin-panel=\"deputies\"";
    private static final String SENATE = "Senate";
    private static final String DEPUTIES = "Chamber of Deputies";
    private static final Pattern ARTICLE =
            Pattern.compile("<article([^>]*)>(.*?)</article>", Pattern.DOTALL);
    private static final Pattern ATTR = Pattern.compile("data-member-([a-z]+)=\"([^\"]*)\"");
    private static final Pattern POSITION =
            Pattern.compile(
                    "<span class=\"text-parliament-text-gray[^\"]*\">(.*?)</span>", Pattern.DOTALL);
    private static final Pattern PROFILE = Pattern.compile("href=\"/members-details/([^\"/?#]+)\"");
    private static final Pattern IMG = Pattern.compile("<img [^>]*src=\"([^\"]+)\"");
    private static final Pattern LOAD_MORE =
            Pattern.compile("<a data-load-more=\"[^\"]*\"[^>]*href=\"([^\"]+)\"");

    private volatile List<String[]> morePages = List.of();

    /** Creates a provider that reads the Parliament's member list. */
    public RwParliamentProvider() {
        super(ListSource.RW_PARLIAMENT, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the member list
     * @param httpClient the HTTP client to use
     */
    public RwParliamentProvider(URI uri, HttpClient httpClient) {
        super(ListSource.RW_PARLIAMENT, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        List<String[]> pages = new ArrayList<>();
        Set<String> visited = new LinkedHashSet<>();
        List<String> queue = new ArrayList<>(loadMoreLinks(get(client, sourceUri())));
        while (!queue.isEmpty() && visited.size() < MAX_PAGES) {
            String link = queue.remove(0);
            if (!visited.add(link)) {
                continue;
            }
            String html = get(client, sourceUri().resolve(link));
            pages.add(new String[] {chamberOf(link), html});
            queue.addAll(loadMoreLinks(html));
        }
        log.info("Rwanda Parliament pages fetched [pages={}]", pages.size() + 1);
        morePages = pages;
        return builder.uri(sourceUri()).GET().build();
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
                    "Rwanda member page failed [uri=" + uri + ", status=" + r.statusCode() + "]");
        }
        return new String(r.body(), StandardCharsets.UTF_8);
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8), morePages);
    }

    /**
     * Returns the "Load more" links of a page, with {@code &amp;} decoded.
     *
     * @param html the page
     * @return the links, in page order
     */
    static List<String> loadMoreLinks(String html) {
        List<String> links = new ArrayList<>();
        Matcher m = LOAD_MORE.matcher(html);
        while (m.find()) {
            links.add(m.group(1).replace("&amp;", "&"));
        }
        return links;
    }

    /**
     * Returns the chamber a "Load more" link asks for.
     *
     * @param link the link
     * @return {@code "Senate"} or {@code "Chamber of Deputies"}
     */
    static String chamberOf(String link) {
        return link.contains("activeTab%5D=senate") || link.contains("activeTab]=senate")
                ? SENATE
                : DEPUTIES;
    }

    /**
     * Builds the entities from the member list and the pages its "Load more" links gave.
     *
     * @param first the member list page
     * @param more each further page as {chamber, html}
     * @return one entity per member
     */
    static List<SanctionedEntity> parse(String first, List<String[]> more) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        int split = first.indexOf(DEPUTIES_PANEL);
        Matcher a = ARTICLE.matcher(first);
        while (a.find()) {
            String chamber = split >= 0 && a.start() > split ? DEPUTIES : SENATE;
            add(a, chamber, seen, entities);
        }
        for (String[] page : more) {
            Matcher m = ARTICLE.matcher(page[1]);
            while (m.find()) {
                add(m, page[0], seen, entities);
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Rwanda Parliament list had no members; the page changed",
                    ListSource.RW_PARLIAMENT);
        }
        return entities;
    }

    private static void add(
            Matcher article, String chamber, Set<String> seen, List<SanctionedEntity> entities) {
        String attrs = article.group(1);
        String body = article.group(2);
        String name = null;
        String gender = null;
        Matcher at = ATTR.matcher(attrs);
        while (at.find()) {
            switch (at.group(1)) {
                case "name" -> name = HtmlTables.text(at.group(2));
                case "gender" -> gender = at.group(2);
                default -> {}
            }
        }
        Matcher p = PROFILE.matcher(body);
        if (name == null || !p.find()) {
            return;
        }
        String slug = p.group(1);
        if (!seen.add(slug)) {
            return;
        }
        name = name.replaceFirst("^Hon\\.\\s*", "").strip();
        if (name.isEmpty()) {
            return;
        }
        Matcher pos = POSITION.matcher(body);
        String position = pos.find() ? HtmlTables.text(pos.group(1)) : "";
        String office =
                SENATE.equals(chamber)
                        ? "Member of the Senate of Rwanda"
                        : "Member of the Chamber of Deputies of Rwanda";
        String role = position.isEmpty() ? office : office + "; " + position;
        SanctionedEntity entity =
                new SanctionedEntity(
                        "rw-mp-" + slug.replaceFirst("^hon-", ""),
                        EntityType.INDIVIDUAL,
                        ListSource.RW_PARLIAMENT,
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
                        List.of("RW"),
                        List.of(),
                        List.of(),
                        List.of(),
                        role,
                        List.of(
                                new SanctionsProgram(
                                        "RW-PARLIAMENT", office, ListSource.RW_PARLIAMENT)),
                        null,
                        Instant.now(),
                        Set.of(RiskTopic.PEP),
                        List.of());
        if ("male".equals(gender)) {
            entity = entity.withGender(Gender.MALE);
        } else if ("female".equals(gender)) {
            entity = entity.withGender(Gender.FEMALE);
        }
        Matcher img = IMG.matcher(body);
        if (img.find()) {
            String src = img.group(1);
            entity =
                    entity.withImages(
                            List.of(
                                    new EntityImage(
                                            src.startsWith("/") ? SITE + src : src,
                                            null,
                                            SITE + "/members-details/" + slug,
                                            "Parliament of Rwanda",
                                            null)));
        }
        entities.add(entity);
    }
}
