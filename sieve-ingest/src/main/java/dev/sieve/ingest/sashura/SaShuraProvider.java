package dev.sieve.ingest.sashura;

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
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the members of Saudi Arabia's Shura Council as politically exposed persons, from the
 * Council's English page of leadership and members.
 *
 * <p>The page opens with the leadership (the Speaker, the Vice Speaker and the Assistant Speaker,
 * each with the office), then shows one card per member with the title and the name; asked for 500
 * cards a page it shows every member at once. The General Secretary, who heads the Council's staff
 * and is not a member, is left out. Titles ("H.E", "Dr.", "Maj. Gen.", "H.R.H Princess.") are kept
 * apart from the name. The page publishes no date of birth, and the photos are left out. Ids are
 * {@code sa-shura-} plus the slug of the member's CV page. Tagged {@link RiskTopic#PEP}, so the
 * public site does not publish these records.
 *
 * @see <a href="https://www.shura.gov.sa/wps/wcm/connect/shuraen/internet/cv/">Shura Council:
 *     Leadership and Members</a>
 */
public final class SaShuraProvider extends AbstractListProvider {

    private static final String PAGER = "64c7eaaf-7977-40f9-8593-3711eb70462a";
    private static final String DEFAULT_URL =
            "https://www.shura.gov.sa/wps/wcm/connect/shuraen/internet/cv/?WCM_PI=1&WCM_Page."
                    + PAGER
                    + "=1&WCM_PageSize."
                    + PAGER
                    + "=500";
    private static final Pattern LEADER =
            Pattern.compile(
                    "<h5><a href=\"[^\"]*/cv/([^\"]+)\"[^>]*>([^<]*)</a></h5>\\s*<h6>([^<]*)</h6>",
                    Pattern.CASE_INSENSITIVE);
    private static final Pattern CARD =
            Pattern.compile(
                    "<a href=\"[^\"]*/cv/([^\"]+)\" class=\"card council-member-card\">.*?"
                            + "<h5>(.*?)</h5>",
                    Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern TITLE =
            Pattern.compile("^((?:(?:Dr|Mr|Ms|Mrs|Eng|Prof|Professor)\\.\\s*)+)");
    private static final String MEMBER = "Member of the Shura Council of Saudi Arabia";

    /** Creates a provider that reads the Council's page of leadership and members. */
    public SaShuraProvider() {
        super(ListSource.SA_SHURA, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the page of members
     * @param httpClient the HTTP client to use
     */
    public SaShuraProvider(URI uri, HttpClient httpClient) {
        super(ListSource.SA_SHURA, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the page of leadership and members.
     *
     * @param html the page
     * @return the leadership and one entity per member card
     * @throws ListIngestionException if the page holds no member card
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        Instant now = Instant.now();
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher leader = LEADER.matcher(html);
        while (leader.find()) {
            String office = clean(leader.group(3));
            String name = clean(leader.group(2));
            String slug = slug(leader.group(1));
            if (name.isEmpty()
                    || office.toLowerCase(Locale.ROOT).contains("secretary")
                    || !seen.add(slug)) {
                continue;
            }
            String role =
                    office.endsWith(" of Council")
                            ? office.substring(0, office.length() - " of Council".length())
                                    + " of the Shura Council of Saudi Arabia"
                            : office;
            entities.add(entity(slug, null, name, role + "; " + MEMBER, now));
        }
        int members = 0;
        Matcher card = CARD.matcher(html);
        while (card.find()) {
            String slug = slug(card.group(1));
            String text = clean(card.group(2).replace("&nbsp;", "\u0001"));
            String title = null;
            String name = text;
            int split = text.indexOf('\u0001');
            if (split >= 0) {
                title = text.substring(0, split).strip();
                name = text.substring(split + 1).strip();
            }
            Matcher t = TITLE.matcher(name);
            if (t.find()) {
                String more = t.group(1).strip();
                title = title == null || title.isEmpty() ? more : title + " " + more;
                name = name.substring(t.end()).strip();
            }
            if (name.isEmpty() || !seen.add(slug)) {
                continue;
            }
            members++;
            entities.add(
                    entity(
                            slug,
                            title == null || title.isEmpty() ? null : title,
                            name,
                            MEMBER,
                            now));
        }
        if (members == 0) {
            throw new ListIngestionException(
                    "Shura Council page had no member cards; the page changed",
                    ListSource.SA_SHURA);
        }
        return entities;
    }

    private static SanctionedEntity entity(
            String slug, String title, String name, String role, Instant now) {
        return new SanctionedEntity(
                "sa-shura-" + slug,
                EntityType.INDIVIDUAL,
                ListSource.SA_SHURA,
                new NameInfo(
                        name,
                        null,
                        null,
                        null,
                        title,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        ScriptType.LATIN),
                List.of(),
                List.of(),
                List.of(),
                List.of("SA"),
                List.of(),
                List.of(),
                List.of(),
                role,
                List.of(new SanctionsProgram("SA-SHURA", MEMBER, ListSource.SA_SHURA)),
                null,
                now,
                Set.of(RiskTopic.PEP),
                List.of());
    }

    private static String slug(String path) {
        String s = URLDecoder.decode(path.replaceAll("/+$", ""), StandardCharsets.UTF_8);
        return s.toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]+", "-")
                .replaceAll("^-+|-+$", "");
    }

    private static String clean(String s) {
        return s.replaceAll("<[^>]+>", " ")
                .replace("&#39;", "'")
                .replace("&amp;", "&")
                .replace("&nbsp;", " ")
                .replaceAll("[ \\t\\r\\n]+", " ")
                .strip();
    }
}
