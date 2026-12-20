package dev.sieve.ingest.mtparl;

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
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the members of the Parliament of Malta (House of Representatives) from the Parliament's
 * list of political groups of the current (15th) legislature, as politically exposed persons.
 *
 * <p>The page lists each group under a heading, then its members as "family name, given name", some
 * followed by an office ("- Prime Minister", "- Opposition Whip"). The page repeats each member
 * inside an HTML comment; comments are dropped before reading. The page publishes no date of birth.
 * Ids are {@code mt-mp-} plus the slug of the member's page. Tagged {@link RiskTopic#PEP}, so the
 * public site does not publish these records.
 *
 * @see <a href="https://parlament.mt/en/15th-leg/political-groups/">Parliament of Malta, political
 *     groups</a>
 */
public final class MtParliamentProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://parlament.mt/en/15th-leg/political-groups/";
    private static final Pattern COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
    private static final Pattern GROUP =
            Pattern.compile(
                    "<h3>\\s*<a href=\"/en/[^/\"]+/political-groups/([a-z0-9-]+)/\">([^<]+)</a>"
                            + "\\s*</h3>");
    private static final Pattern MEMBER =
            Pattern.compile(
                    "<a href=\"/en/[^/\"]+/political-groups/([a-z0-9-]+)/([a-z0-9-]+)/\">([^<]+)</a>");

    /** Creates a provider that reads the political groups page of the current legislature. */
    public MtParliamentProvider() {
        super(ListSource.MT_PARLAMENT, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the political groups page
     * @param httpClient the HTTP client to use
     */
    public MtParliamentProvider(URI uri, HttpClient httpClient) {
        super(ListSource.MT_PARLAMENT, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the political groups page.
     *
     * @param html the page
     * @return one entity per member
     */
    static List<SanctionedEntity> parse(String html) {
        String page = COMMENT.matcher(html).replaceAll("");
        Map<String, String> groups = new HashMap<>();
        Matcher g = GROUP.matcher(page);
        while (g.find()) {
            groups.put(g.group(1), clean(g.group(2)));
        }
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher m = MEMBER.matcher(page);
        while (m.find()) {
            String slug = m.group(2);
            String listed = clean(m.group(3));
            if (listed.isEmpty() || !seen.add(slug)) {
                continue;
            }
            String office = null;
            int dash = listed.indexOf(" - ");
            if (dash >= 0) {
                office = listed.substring(dash + 3).strip();
                listed = listed.substring(0, dash).strip();
            }
            int comma = listed.indexOf(',');
            String family = comma < 0 ? null : listed.substring(0, comma).strip();
            String given = comma < 0 ? null : listed.substring(comma + 1).strip();
            String full = comma < 0 ? listed : given + " " + family;
            StringBuilder role = new StringBuilder("Member of the Parliament of Malta");
            if (office != null && !office.isEmpty()) {
                role.append("; ").append(office);
            }
            String group = groups.get(m.group(1));
            if (group != null) {
                role.append("; group: ").append(group);
            }
            entities.add(
                    new SanctionedEntity(
                            "mt-mp-" + slug,
                            EntityType.INDIVIDUAL,
                            ListSource.MT_PARLAMENT,
                            new NameInfo(
                                    full,
                                    given,
                                    family,
                                    null,
                                    null,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of("MT"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "MT-PARLAMENT",
                                            "Member of the Parliament of Malta",
                                            ListSource.MT_PARLAMENT)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Parliament of Malta groups page had no members; the page changed",
                    ListSource.MT_PARLAMENT);
        }
        return entities;
    }

    private static String clean(String s) {
        return s.replace("&nbsp;", " ")
                .replace("&#39;", "'")
                .replace("&quot;", "\"")
                .replace("&amp;", "&")
                .replaceAll("\\s+", " ")
                .strip();
    }
}
