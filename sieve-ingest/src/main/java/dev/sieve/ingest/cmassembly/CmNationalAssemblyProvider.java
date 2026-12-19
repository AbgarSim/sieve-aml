package dev.sieve.ingest.cmassembly;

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
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the members of the National Assembly of Cameroon from the Assembly's English list of
 * members of the 10th legislature, as politically exposed persons.
 *
 * <p>The list is paged, fifteen members a page ({@code ?start=15}, {@code ?start=30}, ...), and
 * each page links to at most ten pages around it; the provider reads the first page, then follows
 * every {@code start} offset the pages link to until no new one appears. Each member card gives a
 * photo, the name as published (family name in capitals), the party and region (such as "CPDM -
 * NORTH-WEST") and the member's committee. Ids are {@code cm-mp-} plus the article number the site
 * gives each card. Tagged {@link RiskTopic#PEP}, so the public site does not publish these records.
 * The legislature is part of the URL and changes after the next general election.
 *
 * @see <a href="https://www.assnat.cm/index.php/en/members/10th-legislative">National Assembly of
 *     Cameroon, 10th legislative</a>
 */
public final class CmNationalAssemblyProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.assnat.cm/index.php/en/members/10th-legislative";
    private static final String SITE = "https://www.assnat.cm";
    private static final int MAX_PAGES = 40;
    private static final Pattern START = Pattern.compile("href=\"[^\"]*?[?&;]start=(\\d+)\"");
    private static final Pattern ARTICLE =
            Pattern.compile("<article\\b[^>]*>(.*?)</article>", Pattern.DOTALL);
    private static final Pattern ID = Pattern.compile("name=\"cid\" value=\"(\\d+)\"");
    private static final Pattern TITLE =
            Pattern.compile("<h3 class=\"team-title\">(.*?)</h3>", Pattern.DOTALL);
    private static final Pattern POST =
            Pattern.compile("<span class=\"post\">(.*?)</span>", Pattern.DOTALL);
    private static final Pattern COMMITTEE =
            Pattern.compile("<p class=\"description\">(.*?)</p>", Pattern.DOTALL);
    private static final Pattern IMAGE = Pattern.compile("<img\\b[^>]*?\\bsrc=\"([^\"]+)\"");

    private volatile List<String> otherPages = List.of();

    /** Creates a provider that reads the Assembly's list of members. */
    public CmNationalAssemblyProvider() {
        super(ListSource.CM_NATIONAL_ASSEMBLY, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the list of members
     * @param httpClient the HTTP client to use
     */
    public CmNationalAssemblyProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.CM_NATIONAL_ASSEMBLY,
                uri,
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
        Set<Integer> done = new HashSet<>(Set.of(0));
        TreeSet<Integer> todo = new TreeSet<>(starts(get(client, sourceUri())));
        List<String> pages = new ArrayList<>();
        String base = sourceUri().toString();
        String sep = base.contains("?") ? "&" : "?";
        while (!todo.isEmpty() && pages.size() < MAX_PAGES) {
            int start = todo.pollFirst();
            if (!done.add(start)) {
                continue;
            }
            String page = get(client, URI.create(base + sep + "start=" + start));
            pages.add(page);
            for (int s : starts(page)) {
                if (!done.contains(s)) {
                    todo.add(s);
                }
            }
        }
        log.info("Cameroon National Assembly pages fetched [pages={}]", pages.size() + 1);
        otherPages = pages;
        return builder.uri(sourceUri()).GET().build();
    }

    /**
     * Returns the {@code start} offsets a member list page links to.
     *
     * @param html a member list page
     * @return the offsets, in ascending order; empty when the page links to no other page
     */
    static Set<Integer> starts(String html) {
        Set<Integer> starts = new TreeSet<>();
        Matcher m = START.matcher(html);
        while (m.find()) {
            starts.add(Integer.parseInt(m.group(1)));
        }
        return starts;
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
                    "Cameroon member page failed [uri=" + uri + ", status=" + r.statusCode() + "]");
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
     * Builds the entities from the member list pages.
     *
     * @param pages the pages' HTML
     * @return one entity per member, each once
     * @throws ListIngestionException if the pages list no members
     */
    static List<SanctionedEntity> parse(List<String> pages) throws ListIngestionException {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (String page : pages) {
            Matcher article = ARTICLE.matcher(page);
            while (article.find()) {
                String card = article.group(1);
                Matcher id = ID.matcher(card);
                Matcher title = TITLE.matcher(card);
                if (!id.find() || !title.find()) {
                    continue;
                }
                String name = HtmlTables.text(title.group(1)).replaceAll("\\.$", "").strip();
                if (name.isEmpty() || !seen.add(id.group(1))) {
                    continue;
                }
                StringBuilder role =
                        new StringBuilder("Member of the National Assembly of Cameroon");
                Matcher post = POST.matcher(card);
                if (post.find() && !HtmlTables.text(post.group(1)).isEmpty()) {
                    role.append("; party and region: ").append(HtmlTables.text(post.group(1)));
                }
                Matcher committee = COMMITTEE.matcher(card);
                if (committee.find() && !HtmlTables.text(committee.group(1)).isEmpty()) {
                    role.append("; ").append(HtmlTables.text(committee.group(1)));
                }
                SanctionedEntity entity =
                        new SanctionedEntity(
                                "cm-mp-" + id.group(1),
                                EntityType.INDIVIDUAL,
                                ListSource.CM_NATIONAL_ASSEMBLY,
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
                                List.of("CM"),
                                List.of(),
                                List.of(),
                                List.of(),
                                role.toString(),
                                List.of(
                                        new SanctionsProgram(
                                                "CM-NATIONAL-ASSEMBLY",
                                                "Member of the National Assembly of Cameroon",
                                                ListSource.CM_NATIONAL_ASSEMBLY)),
                                null,
                                Instant.now(),
                                Set.of(RiskTopic.PEP),
                                List.of());
                Matcher img = IMAGE.matcher(card);
                if (img.find() && img.group(1).startsWith("/") && !img.group(1).contains(" ")) {
                    entity =
                            entity.withImages(
                                    List.of(
                                            new EntityImage(
                                                    SITE + img.group(1),
                                                    null,
                                                    DEFAULT_URL,
                                                    "National Assembly of Cameroon",
                                                    null)));
                }
                entities.add(entity);
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Cameroon National Assembly list had no members; the page changed",
                    ListSource.CM_NATIONAL_ASSEMBLY);
        }
        return entities;
    }
}
