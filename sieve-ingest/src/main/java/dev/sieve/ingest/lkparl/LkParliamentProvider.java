package dev.sieve.ingest.lkparl;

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
 * Fetches the members of Sri Lanka's Parliament from the Parliament's directory of members, as
 * politically exposed persons.
 *
 * <p>The directory ({@code /en/members-of-parliament/mp-listing}) is paged, eight members a page
 * ({@code ?page=2}, {@code ?page=3}, ...); the provider reads the first page, then every page up to
 * the last one it links to. Each card gives the member's number, photo, name as "Hon. (title) ...,
 * M.P.", ministerial office if any, political party and electoral district (or National List). The
 * honorific and "M.P." are removed; a title in brackets is kept as the title, and "(Mrs.)", "(Ms.)"
 * or "(Miss)" sets the gender to female. Ids are {@code lk-mp-} plus the member's number. Tagged
 * {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://www.parliament.lk/en/members-of-parliament/mp-listing">Parliament of Sri
 *     Lanka directory of members</a>
 */
public final class LkParliamentProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.parliament.lk/en/members-of-parliament/mp-listing";
    private static final int MAX_PAGES = 60;
    private static final Pattern PAGE = Pattern.compile("data-page=\"(\\d+)\"");
    private static final Pattern CARD =
            Pattern.compile("<a href='([^']*/mp-profile/(\\d+))'>(.*?)</a>", Pattern.DOTALL);
    private static final Pattern IMG = Pattern.compile("<img\\s+src='([^']+)'");
    private static final Pattern NAME =
            Pattern.compile(
                    "<div class='mp_name_div'>\\s*<p[^>]*>(.*?)</p>\\s*(?:<p[^>]*>(.*?)</p>)?",
                    Pattern.DOTALL);
    private static final Pattern PARTY =
            Pattern.compile("<b>Political Party</b></p>\\s*<p[^>]*>(.*?)</p>", Pattern.DOTALL);
    private static final Pattern DISTRICT =
            Pattern.compile("<b>District</b></p>\\s*<p[^>]*>(.*?)</p>", Pattern.DOTALL);
    private static final Pattern TITLE = Pattern.compile("^\\(([^)]*)\\)\\s*");

    private volatile List<String> otherPages = List.of();

    /** Creates a provider that reads the Parliament's directory of members. */
    public LkParliamentProvider() {
        super(ListSource.LK_PARLIAMENT, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the directory of members
     * @param httpClient the HTTP client to use
     */
    public LkParliamentProvider(URI uri, HttpClient httpClient) {
        super(ListSource.LK_PARLIAMENT, uri, "text/html", httpClient, Duration.ofSeconds(60));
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
        log.info("Sri Lanka Parliament pages fetched [pages={}]", pages.size() + 1);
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
                    "Sri Lanka member page failed [uri="
                            + uri
                            + ", status="
                            + r.statusCode()
                            + "]");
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
     * Builds the entities from the directory pages.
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
                String profile = card.group(1);
                String id = card.group(2);
                String body = card.group(3);
                Matcher n = NAME.matcher(body);
                if (!n.find()) {
                    continue;
                }
                String listed = HtmlTables.text(n.group(1));
                String office = n.group(2) == null ? "" : HtmlTables.text(n.group(2));
                String name = listed.replaceFirst("^Hon\\.\\s*", "");
                List<String> titles = new ArrayList<>();
                Matcher t = TITLE.matcher(name);
                while (t.find()) {
                    titles.add(t.group(1).strip());
                    name = name.substring(t.end());
                    t = TITLE.matcher(name);
                }
                name = name.replaceFirst(",?\\s*M\\.P\\.?$", "").strip();
                if (name.isEmpty() || !seen.add(id)) {
                    continue;
                }
                StringBuilder role = new StringBuilder("Member of the Parliament of Sri Lanka");
                if (!office.isEmpty()) {
                    role.append("; ").append(office);
                }
                Matcher party = PARTY.matcher(body);
                if (party.find() && !HtmlTables.text(party.group(1)).isEmpty()) {
                    role.append("; party: ").append(HtmlTables.text(party.group(1)));
                }
                Matcher district = DISTRICT.matcher(body);
                if (district.find() && !HtmlTables.text(district.group(1)).isEmpty()) {
                    role.append("; district: ").append(HtmlTables.text(district.group(1)));
                }
                SanctionedEntity entity =
                        new SanctionedEntity(
                                "lk-mp-" + id,
                                EntityType.INDIVIDUAL,
                                ListSource.LK_PARLIAMENT,
                                new NameInfo(
                                        name,
                                        null,
                                        null,
                                        null,
                                        titles.isEmpty() ? null : String.join(" ", titles),
                                        NameType.PRIMARY,
                                        NameStrength.STRONG,
                                        ScriptType.LATIN),
                                List.of(),
                                List.of(),
                                List.of(),
                                List.of("LK"),
                                List.of(),
                                List.of(),
                                List.of(),
                                role.toString(),
                                List.of(
                                        new SanctionsProgram(
                                                "LK-PARLIAMENT",
                                                "Member of the Parliament of Sri Lanka",
                                                ListSource.LK_PARLIAMENT)),
                                null,
                                Instant.now(),
                                Set.of(RiskTopic.PEP),
                                List.of());
                if (titles.stream().anyMatch(LkParliamentProvider::isFemaleTitle)) {
                    entity = entity.withGender(Gender.FEMALE);
                }
                Matcher img = IMG.matcher(body);
                if (img.find()) {
                    entity =
                            entity.withImages(
                                    List.of(
                                            new EntityImage(
                                                    img.group(1),
                                                    null,
                                                    profile,
                                                    "Parliament of Sri Lanka",
                                                    null)));
                }
                entities.add(entity);
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Sri Lanka Parliament directory had no members; the page changed",
                    ListSource.LK_PARLIAMENT);
        }
        return entities;
    }

    private static boolean isFemaleTitle(String title) {
        return title.equals("Mrs.") || title.equals("Ms.") || title.equals("Miss");
    }
}
