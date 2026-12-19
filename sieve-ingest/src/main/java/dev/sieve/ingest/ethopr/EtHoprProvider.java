package dev.sieve.ingest.ethopr;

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
 * Fetches the members of Ethiopia's House of Peoples' Representatives from the House's member list,
 * as politically exposed persons.
 *
 * <p>The list ({@code /Members/Index}) is paged, eight members a page ({@code ?page=2}, {@code
 * ?page=3}, ...); the provider reads the first page, then every page up to the last one it links
 * to, at most {@value #MAX_PAGES}. Each card gives the member's number, photo, name in Amharic with
 * the honorific "የተከበሩ" and a title, party, region and constituency. The honorific is removed; "አቶ"
 * (Mr) sets the gender to male and "ወ/ሮ" (Mrs) or "ወ/ት" (Miss) to female; the title is kept as the
 * title. The list is not limited to one term, so it can hold former members. Ids are {@code
 * et-hopr-} plus the member's number. Tagged {@link RiskTopic#PEP}, so the public site does not
 * publish these records.
 *
 * @see <a href="https://www.hopr.gov.et/Members/Index">House of Peoples' Representatives
 *     members</a>
 */
public final class EtHoprProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.hopr.gov.et/Members/Index";
    private static final String SITE = "https://www.hopr.gov.et";
    private static final int MAX_PAGES = 500;
    private static final String HONORIFIC = "የተከበሩ";
    private static final Pattern PAGE = Pattern.compile("href=\"/Members/Index\\?page=(\\d+)\"");
    private static final Pattern CARD =
            Pattern.compile(
                    "<div class=\"member-card\">(.*?)<p class=\"member-location\">(.*?)</p>",
                    Pattern.DOTALL);
    private static final Pattern IMG = Pattern.compile("<img src=\"([^\"]+)\"");
    private static final Pattern NAME =
            Pattern.compile(
                    "<a class=\"member-name\" href=\"/Members/MemberInformation\\?MemberId=(\\d+)\">"
                            + "(.*?)</a>",
                    Pattern.DOTALL);
    private static final Pattern PARTY =
            Pattern.compile("<p class=\"member-party\">(.*?)</p>", Pattern.DOTALL);
    private static final Pattern REGION = Pattern.compile("<strong>(.*?)</strong>", Pattern.DOTALL);

    private volatile List<String> otherPages = List.of();

    /** Creates a provider that reads the House's member list. */
    public EtHoprProvider() {
        super(ListSource.ET_HOPR, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the member list
     * @param httpClient the HTTP client to use
     */
    public EtHoprProvider(URI uri, HttpClient httpClient) {
        super(ListSource.ET_HOPR, uri, "text/html", httpClient, Duration.ofSeconds(60));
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
        log.info("Ethiopia HoPR pages fetched [pages={}]", pages.size() + 1);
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
                    "Ethiopia HoPR member page failed [uri="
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
                Matcher n = NAME.matcher(card.group(1));
                if (!n.find()) {
                    continue;
                }
                String id = n.group(1);
                String[] name = name(HtmlTables.text(n.group(2)));
                if (name[0].isEmpty() || !seen.add(id)) {
                    continue;
                }
                StringBuilder role =
                        new StringBuilder(
                                "Member of the House of Peoples' Representatives of Ethiopia");
                Matcher party = PARTY.matcher(card.group(1));
                if (party.find() && !HtmlTables.text(party.group(1)).isEmpty()) {
                    role.append("; party: ").append(HtmlTables.text(party.group(1)));
                }
                String location = card.group(2);
                Matcher region = REGION.matcher(location);
                if (region.find()) {
                    String r = HtmlTables.text(region.group(1));
                    String constituency = HtmlTables.text(location.substring(region.end()));
                    if (!r.isEmpty()) {
                        role.append("; region: ").append(r);
                    }
                    if (!constituency.isEmpty()) {
                        role.append("; constituency: ").append(constituency);
                    }
                }
                String[] words = name[0].split(" ");
                SanctionedEntity entity =
                        new SanctionedEntity(
                                "et-hopr-" + id,
                                EntityType.INDIVIDUAL,
                                ListSource.ET_HOPR,
                                new NameInfo(
                                        name[0],
                                        words.length > 1 ? words[0] : null,
                                        null,
                                        null,
                                        name[1],
                                        NameType.PRIMARY,
                                        NameStrength.STRONG,
                                        ScriptType.OTHER),
                                List.of(),
                                List.of(),
                                List.of(),
                                List.of("ET"),
                                List.of(),
                                List.of(),
                                List.of(),
                                role.toString(),
                                List.of(
                                        new SanctionsProgram(
                                                "ET-HOPR",
                                                "Member of the House of Peoples' Representatives"
                                                        + " of Ethiopia",
                                                ListSource.ET_HOPR)),
                                null,
                                Instant.now(),
                                Set.of(RiskTopic.PEP),
                                List.of());
                Gender gender = gender(name[1]);
                if (gender != null) {
                    entity = entity.withGender(gender);
                }
                Matcher img = IMG.matcher(card.group(1));
                if (img.find()) {
                    String src = HtmlTables.text(img.group(1)).replace(" ", "%20");
                    entity =
                            entity.withImages(
                                    List.of(
                                            new EntityImage(
                                                    src.startsWith("/") ? SITE + src : src,
                                                    null,
                                                    SITE
                                                            + "/Members/MemberInformation?MemberId="
                                                            + id,
                                                    "House of Peoples' Representatives",
                                                    null)));
                }
                entities.add(entity);
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Ethiopia HoPR list had no members; the page changed", ListSource.ET_HOPR);
        }
        return entities;
    }

    /**
     * Removes the honorific and the title from a listed name.
     *
     * @param listed the name as on the page
     * @return the name and the title ({@code null} when there is none)
     */
    static String[] name(String listed) {
        String s = listed.strip();
        if (s.startsWith(HONORIFIC)) {
            s = s.substring(HONORIFIC.length()).strip();
        }
        String title = null;
        for (String t : List.of("አቶ.", "አቶ", "ወ/ሮ", "ወ/ት", "ዶ/ር")) {
            if (s.startsWith(t + " ") || s.startsWith(t + ".")) {
                title = t.endsWith(".") ? t.substring(0, t.length() - 1) : t;
                s = s.substring(t.length()).replaceFirst("^\\.", "").strip();
                break;
            }
        }
        return new String[] {s.replaceAll("\\s+", " "), title};
    }

    private static Gender gender(String title) {
        if ("አቶ".equals(title)) {
            return Gender.MALE;
        }
        if ("ወ/ሮ".equals(title) || "ወ/ት".equals(title)) {
            return Gender.FEMALE;
        }
        return null;
    }
}
