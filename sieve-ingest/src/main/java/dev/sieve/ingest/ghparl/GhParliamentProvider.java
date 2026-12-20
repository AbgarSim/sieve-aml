package dev.sieve.ingest.ghparl;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityImage;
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
 * Fetches the members of Ghana's Parliament from the Parliament's member list, as politically
 * exposed persons.
 *
 * <p>The list ({@code /members}) is paged ({@code ?page=2}, {@code ?page=3}, ...); the provider
 * reads the first page, then every page up to the last one it links to. Each card gives the
 * member's number, photo, name, constituency and party. Ids are {@code gh-mp-} plus the member's
 * number. Tagged {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://www.parliament.gh/members">Parliament of Ghana members</a>
 */
public final class GhParliamentProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.parliament.gh/members";
    private static final String SITE = "https://www.parliament.gh/";
    private static final int MAX_PAGES = 30;
    private static final Pattern PAGE = Pattern.compile("href=\"members\\?page=(\\d+)\"");
    private static final Pattern CARD =
            Pattern.compile(
                    "<a class=\"col-10\" href=\"members\\?mp=(\\d+)\"[^>]*>(.*?)</a>",
                    Pattern.DOTALL);
    private static final Pattern IMG = Pattern.compile("<img [^>]*src=\"([^\"]+)\"");
    private static final Pattern NAME = Pattern.compile("<h5[^>]*>(.*?)</h5>", Pattern.DOTALL);
    private static final Pattern PLACE =
            Pattern.compile("<p[^>]*>(.*?)<br\\s*/?>(.*?)</p>", Pattern.DOTALL);

    private volatile List<String> otherPages = List.of();

    /** Creates a provider that reads the Parliament's member list. */
    public GhParliamentProvider() {
        super(ListSource.GH_PARLIAMENT, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the member list
     * @param httpClient the HTTP client to use
     */
    public GhParliamentProvider(URI uri, HttpClient httpClient) {
        super(ListSource.GH_PARLIAMENT, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        int last = lastPage(get(client, sourceUri()));
        List<String> pages = new ArrayList<>();
        for (int p = 2; p <= Math.min(last, MAX_PAGES); p++) {
            pages.add(get(client, URI.create(sourceUri() + "?page=" + p)));
        }
        log.info("Ghana Parliament pages fetched [pages={}]", pages.size() + 1);
        otherPages = pages;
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
                    "Ghana member page failed [uri=" + uri + ", status=" + r.statusCode() + "]");
        }
        return new String(r.body(), StandardCharsets.UTF_8);
    }

    /**
     * Returns the highest page number a page links to.
     *
     * @param html the page
     * @return the last page, 1 when there are no page links
     */
    static int lastPage(String html) {
        int last = 1;
        Matcher m = PAGE.matcher(html);
        while (m.find()) {
            last = Math.max(last, Integer.parseInt(m.group(1)));
        }
        return last;
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<String> pages = new ArrayList<>();
        pages.add(new String(body, StandardCharsets.UTF_8));
        pages.addAll(otherPages);
        return parse(pages);
    }

    /**
     * Builds the entities from the member list pages.
     *
     * @param pages the pages' HTML
     * @return one entity per member
     */
    static List<SanctionedEntity> parse(List<String> pages) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (String page : pages) {
            Matcher card = CARD.matcher(page);
            while (card.find()) {
                String id = card.group(1);
                Matcher n = NAME.matcher(card.group(2));
                if (!n.find()) {
                    continue;
                }
                String name = HtmlTables.text(n.group(1));
                if (name.isEmpty() || !seen.add(id)) {
                    continue;
                }
                StringBuilder role = new StringBuilder("Member of the Parliament of Ghana");
                Matcher place = PLACE.matcher(card.group(2));
                if (place.find()) {
                    String constituency = HtmlTables.text(place.group(1));
                    String party = HtmlTables.text(place.group(2));
                    if (!constituency.isEmpty()) {
                        role.append("; constituency: ").append(constituency);
                    }
                    if (!party.isEmpty()) {
                        role.append("; party: ").append(party);
                    }
                }
                SanctionedEntity entity =
                        new SanctionedEntity(
                                "gh-mp-" + id,
                                EntityType.INDIVIDUAL,
                                ListSource.GH_PARLIAMENT,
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
                                List.of("GH"),
                                List.of(),
                                List.of(),
                                List.of(),
                                role.toString(),
                                List.of(
                                        new SanctionsProgram(
                                                "GH-PARLIAMENT",
                                                "Member of the Parliament of Ghana",
                                                ListSource.GH_PARLIAMENT)),
                                null,
                                Instant.now(),
                                Set.of(RiskTopic.PEP),
                                List.of());
                Matcher img = IMG.matcher(card.group(2));
                if (img.find()) {
                    String src = img.group(1);
                    entity =
                            entity.withImages(
                                    List.of(
                                            new EntityImage(
                                                    src.startsWith("http") ? src : SITE + src,
                                                    null,
                                                    SITE + "members?mp=" + id,
                                                    "Parliament of Ghana",
                                                    null)));
                }
                entities.add(entity);
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Ghana Parliament list had no members; the page changed",
                    ListSource.GH_PARLIAMENT);
        }
        return entities;
    }
}
