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
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the parties to the SEC enforcement actions listed on its Distributions to Harmed
 * Investors page: cases in which defendants or respondents paid funds that the SEC may distribute
 * to the investors they harmed.
 *
 * <p>The page lists one case per item under "Search Cases:", its caption linked to the case page;
 * related matters sit in a nested list under the case. Each caption is split into its parties
 * ({@link CaseParties}); a party named in several cases is one record, with every caption in the
 * remarks and a link to every case page. Parties are typed as organisations when their name carries
 * a company word, otherwise as people. Ids are {@code us-sec-hi-} followed by a hash of the name.
 *
 * @see <a
 *     href="https://www.sec.gov/enforcement-litigation/distributions-harmed-investors">Distributions
 *     to Harmed Investors</a>
 */
public final class SecHarmedInvestorsProvider extends AbstractListProvider {

    /** The SEC page listing the cases. */
    public static final String DEFAULT_URL =
            "https://www.sec.gov/enforcement-litigation/distributions-harmed-investors";

    private static final String SITE = "https://www.sec.gov";
    private static final Pattern LIST_TAG =
            Pattern.compile("<(/?)(ul|li)\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern LINK =
            Pattern.compile("<a\\b[^>]*href=\"([^\"]+)\"", Pattern.CASE_INSENSITIVE);
    private static final SanctionsProgram PROGRAM =
            new SanctionsProgram(
                    "SEC-DISTRIBUTION",
                    "SEC enforcement action with a distribution to harmed investors",
                    ListSource.US_SEC_HARMED_INVESTORS);

    /** Creates a provider that reads the SEC page. */
    public SecHarmedInvestorsProvider() {
        super(ListSource.US_SEC_HARMED_INVESTORS, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom page URI and HTTP client (for testing).
     *
     * @param sourceUri the URI to fetch the page from
     * @param httpClient the HTTP client to use for requests
     */
    public SecHarmedInvestorsProvider(URI sourceUri, HttpClient httpClient) {
        super(
                ListSource.US_SEC_HARMED_INVESTORS,
                sourceUri,
                "text/html",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        return builder.setHeader("User-Agent", SecPauseProvider.USER_AGENT).GET().build();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        List<SanctionedEntity> entities = parse(new String(responseBody, StandardCharsets.UTF_8));
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "The Distributions to Harmed Investors page lists no cases",
                    ListSource.US_SEC_HARMED_INVESTORS);
        }
        return entities;
    }

    /**
     * Reads the cases on the page and returns their parties.
     *
     * @param html the page
     * @return one entity per party, merged across cases
     */
    static List<SanctionedEntity> parse(String html) {
        Map<String, Party> parties = new LinkedHashMap<>();
        for (Case c : cases(html)) {
            for (CaseParties p : CaseParties.split(c.caption())) {
                String key = p.name().toLowerCase(Locale.ROOT);
                Party party = parties.computeIfAbsent(key, k -> new Party(p.name()));
                party.aliases.addAll(p.aliases());
                party.cases.add(c);
            }
        }
        StableIds ids = new StableIds("us-sec-hi-");
        Instant now = Instant.now();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Party p : parties.values()) {
            entities.add(p.toEntity(ids.next(p.name), now));
        }
        return entities;
    }

    /**
     * Reads the case list under "Search Cases:": one case per item, and one per item of a nested
     * list, which takes the link of its parent case when it has none of its own.
     *
     * @param html the page
     * @return the cases in page order
     */
    static List<Case> cases(String html) {
        int heading = html.indexOf("Search Cases:");
        if (heading < 0) {
            return List.of();
        }
        Matcher tag = LIST_TAG.matcher(html);
        if (!tag.find(heading) || !tag.group(2).equalsIgnoreCase("ul") || !tag.group(1).isEmpty()) {
            return List.of();
        }
        List<Case> cases = new ArrayList<>();
        Deque<Item> open = new ArrayDeque<>();
        int depth = 1;
        while (depth > 0 && tag.find()) {
            boolean closing = !tag.group(1).isEmpty();
            if (tag.group(2).equalsIgnoreCase("ul")) {
                depth += closing ? -1 : 1;
                continue;
            }
            if (!closing) {
                open.push(new Item(tag.end()));
                continue;
            }
            if (open.isEmpty()) {
                continue;
            }
            Item item = open.pop();
            String inner = html.substring(item.start, tag.start());
            int sub = inner.toLowerCase(Locale.ROOT).indexOf("<ul");
            String own = sub < 0 ? inner : inner.substring(0, sub);
            item.caption =
                    HtmlTables.text(own)
                            .replace('\u00a0', ' ')
                            .replaceAll("\\s+", " ")
                            .replaceAll("\\s+([;,.])", "$1")
                            .strip();
            Matcher link = LINK.matcher(own);
            item.url = link.find() ? absolute(link.group(1)) : null;
            if (!open.isEmpty()) {
                open.peek().children.add(item);
            } else {
                flatten(item, null, cases);
            }
        }
        return cases;
    }

    private static void flatten(Item item, Case parent, List<Case> cases) {
        Case c = parent;
        if (!item.caption.isEmpty()) {
            c =
                    new Case(
                            item.caption,
                            item.url != null ? item.url : parent == null ? null : parent.url(),
                            parent == null ? null : parent.caption());
            cases.add(c);
        }
        for (Item child : item.children) {
            flatten(child, c, cases);
        }
    }

    private static String absolute(String href) {
        String h = href.strip().replace("&amp;", "&");
        if (h.startsWith("/")) {
            return SITE + h;
        }
        return h;
    }

    /**
     * One case on the page.
     *
     * @param caption the case caption, naming its parties
     * @param url the case page, {@code null} when the item has no link
     * @param parentCaption the caption of the case this related matter is listed under, {@code
     *     null} for a top-level case
     */
    record Case(String caption, String url, String parentCaption) {}

    /** One list item while the page is read. */
    private static final class Item {
        private final int start;
        private final List<Item> children = new ArrayList<>();
        private String caption = "";
        private String url;

        Item(int start) {
            this.start = start;
        }
    }

    /** One party while the cases are read. */
    private static final class Party {
        private final String name;
        private final Set<String> aliases = new LinkedHashSet<>();
        private final Set<Case> cases = new LinkedHashSet<>();

        Party(String name) {
            this.name = name;
        }

        SanctionedEntity toEntity(String id, Instant now) {
            List<NameInfo> akas = new ArrayList<>();
            for (String alias : aliases) {
                if (!alias.equals(name)) {
                    akas.add(new NameInfo(alias, null, null, null, null, NameType.AKA, null, null));
                }
            }
            List<String> remarks = new ArrayList<>();
            List<EntityLink> links = new ArrayList<>();
            Set<String> urls = new LinkedHashSet<>();
            for (Case c : cases) {
                remarks.add(
                        c.parentCaption() == null
                                ? "Case: " + c.caption()
                                : "Case: "
                                        + c.caption()
                                        + " (related to "
                                        + c.parentCaption()
                                        + ")");
                if (c.url() != null && urls.add(c.url())) {
                    links.add(new EntityLink(c.url(), c.caption(), LinkKind.SOURCE_PAGE, null));
                }
            }
            EntityType type =
                    CaseParties.looksLikeOrganisation(name) || !name.contains(" ")
                            ? EntityType.ORGANIZATION
                            : EntityType.INDIVIDUAL;
            return new SanctionedEntity(
                            id,
                            type,
                            ListSource.US_SEC_HARMED_INVESTORS,
                            new NameInfo(
                                    name,
                                    null,
                                    null,
                                    null,
                                    null,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    null),
                            akas,
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of(),
                            String.join("\n", remarks),
                            List.of(PROGRAM),
                            null,
                            now,
                            Set.of(RiskTopic.REGULATORY),
                            List.of())
                    .withLinks(links);
        }
    }
}
