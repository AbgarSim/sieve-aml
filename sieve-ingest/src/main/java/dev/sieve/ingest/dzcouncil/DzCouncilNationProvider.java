package dev.sieve.ingest.dzcouncil;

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
 * Fetches the sitting members of Algeria's Council of the Nation (مجلس الأمة), the upper house of
 * Parliament, as politically exposed persons, from the Council's Arabic list of current members.
 *
 * <p>The list shows fifteen members a page; this provider reads {@code ?page=N} until a page has no
 * member. Each card gives the member's id, the name in Arabic (family name, two spaces, given
 * name), the parliamentary group or the presidential third (members appointed by the President)
 * and, for some, an office in the Council; an office the card marks as ended is left out. The list
 * publishes no wilaya or date of birth, and the photos are left out. Ids are {@code dz-cn-} plus
 * the member's id. Tagged {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://www.majliselouma.dz/ara/members">مجلس الأمة: قائمة الأعضاء</a>
 */
public final class DzCouncilNationProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.majliselouma.dz/ara/members";
    private static final int MAX_PAGES = 40;
    private static final Pattern CARD =
            Pattern.compile(
                    "<div class=\"member[^\"]*\" id=\"m_([0-9a-f]+)\"[^>]*>(.*?)<div class=\"socials\">",
                    Pattern.DOTALL);
    private static final Pattern NAME = Pattern.compile("<h3>(.*?)</h3>", Pattern.DOTALL);
    private static final Pattern GROUP = Pattern.compile("<h4>(.*?)</h4>", Pattern.DOTALL);
    private static final Pattern OFFICE =
            Pattern.compile("<span class=\"respo-name ([^\"]*)\"[^>]*>([^<]*)", Pattern.DOTALL);
    private static final String ROLE = "Member of the Council of the Nation of Algeria";

    private volatile List<String> laterPages = List.of();

    /** Creates a provider that reads the Council's list of current members. */
    public DzCouncilNationProvider() {
        super(ListSource.DZ_COUNCIL_NATION, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the first page; {@code ?page=N} is added for the others
     * @param httpClient the HTTP client to use
     */
    public DzCouncilNationProvider(URI uri, HttpClient httpClient) {
        super(ListSource.DZ_COUNCIL_NATION, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    /** The other pages are fetched before the first, so a retry starts the whole download again. */
    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        List<String> pages = new ArrayList<>();
        for (int page = 2; page <= MAX_PAGES; page++) {
            HttpRequest request =
                    HttpRequest.newBuilder()
                            .uri(URI.create(sourceUri() + "?page=" + page))
                            .timeout(Duration.ofSeconds(60))
                            .header("Accept", "text/html")
                            .header("User-Agent", "sieve-aml/1.0")
                            .GET()
                            .build();
            HttpResponse<byte[]> response =
                    client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                throw new IOException(
                        "Council of the Nation page "
                                + page
                                + " download failed [status="
                                + response.statusCode()
                                + "]");
            }
            String html = new String(response.body(), StandardCharsets.UTF_8);
            if (!CARD.matcher(html).find()) {
                break;
            }
            pages.add(html);
        }
        laterPages = pages;
        return builder.GET().build();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<String> pages = new ArrayList<>();
        pages.add(new String(body, StandardCharsets.UTF_8));
        pages.addAll(laterPages);
        return parse(pages);
    }

    /**
     * Builds the entities from the pages of the list.
     *
     * @param pages the pages, in order
     * @return one entity per member
     * @throws ListIngestionException if no page holds a member
     */
    static List<SanctionedEntity> parse(List<String> pages) throws ListIngestionException {
        Instant now = Instant.now();
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (String html : pages) {
            Matcher card = CARD.matcher(html);
            while (card.find()) {
                String id = card.group(1);
                String body = card.group(2);
                Matcher n = NAME.matcher(body);
                if (!n.find() || !seen.add(id)) {
                    continue;
                }
                String raw = n.group(1).replace('\u00a0', ' ').strip();
                String full = clean(raw);
                if (full.isEmpty()) {
                    continue;
                }
                String family = null;
                String given = null;
                int gap = raw.indexOf("  ");
                if (gap > 0) {
                    family = clean(raw.substring(0, gap));
                    given = clean(raw.substring(gap));
                }
                StringBuilder role = new StringBuilder(ROLE);
                Matcher office = OFFICE.matcher(body);
                while (office.find()) {
                    String text = clean(office.group(2));
                    if (!office.group(1).contains("d-none") && !text.isEmpty()) {
                        role.append("; office: ").append(text);
                    }
                }
                Matcher group = GROUP.matcher(body);
                if (group.find() && !clean(group.group(1)).isEmpty()) {
                    role.append("; group: ").append(clean(group.group(1)));
                }
                entities.add(
                        new SanctionedEntity(
                                "dz-cn-" + id,
                                EntityType.INDIVIDUAL,
                                ListSource.DZ_COUNCIL_NATION,
                                new NameInfo(
                                        full,
                                        given,
                                        family,
                                        null,
                                        null,
                                        NameType.PRIMARY,
                                        NameStrength.STRONG,
                                        ScriptType.ARABIC),
                                List.of(),
                                List.of(),
                                List.of(),
                                List.of("DZ"),
                                List.of(),
                                List.of(),
                                List.of(),
                                role.toString(),
                                List.of(
                                        new SanctionsProgram(
                                                "DZ-COUNCIL-NATION",
                                                ROLE,
                                                ListSource.DZ_COUNCIL_NATION)),
                                null,
                                now,
                                Set.of(RiskTopic.PEP),
                                List.of()));
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Council of the Nation list had no members; the page changed",
                    ListSource.DZ_COUNCIL_NATION);
        }
        return entities;
    }

    private static String clean(String s) {
        return s.replaceAll("<[^>]+>", " ")
                .replace("&#039;", "'")
                .replace("&amp;", "&")
                .replace("&nbsp;", " ")
                .replaceAll("\\s+", " ")
                .strip();
    }
}
