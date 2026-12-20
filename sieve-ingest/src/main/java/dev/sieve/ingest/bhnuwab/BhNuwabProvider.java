package dev.sieve.ingest.bhnuwab;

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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the sitting members of Bahrain's Council of Representatives (Majlis al-Nuwab) as
 * politically exposed persons, from the Council's English page of members of parliament.
 *
 * <p>The page opens with the Speaker, in a block of his own with his name and electoral district,
 * then shows one card per member: the WordPress post number of the member's page, the name and the
 * governorate and district. Honorifics ("MP", "His Excellency Mr.", "Dr.") are taken off the name.
 * The page publishes no date of birth, and the photos are left out. Ids are {@code bh-nuwab-} plus
 * the post number, and {@code bh-nuwab-speaker} for the Speaker, whose block has none. Tagged
 * {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://www.nuwab.bh/en/members-of-parliament/">Council of Representatives: Members
 *     of Parliament</a>
 */
public final class BhNuwabProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.nuwab.bh/en/members-of-parliament/";
    private static final Pattern SPEAKER =
            Pattern.compile(
                    "<div class=\"cor-executive-area\">.*?<h4>(.*?)</h4>\\s*"
                            + "<h5 class=\"mp-circle\">(.*?)</h5>",
                    Pattern.DOTALL);
    private static final Pattern CARD =
            Pattern.compile(
                    "<article id=\"post-(\\d+)\" class=\"js-filterable\"[^>]*>(.*?)</article>",
                    Pattern.DOTALL);
    private static final Pattern NAME =
            Pattern.compile("<a href=\"[^\"]*/mps/[^\"]*\">(.*?)</a>", Pattern.DOTALL);
    private static final Pattern DISTRICT =
            Pattern.compile("<h3 class=\"mp-circle\">(.*?)</h3>", Pattern.DOTALL);
    private static final Pattern HONORIFIC =
            Pattern.compile(
                    "^(?:(?:MP|His Excellency|Her Excellency|Mr\\.|Mrs\\.|Ms\\.|Dr\\.)\\s+)+");
    private static final String MEMBER = "Member of the Council of Representatives of Bahrain";

    /** Creates a provider that reads the Council's page of members. */
    public BhNuwabProvider() {
        super(ListSource.BH_NUWAB, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the page of members
     * @param httpClient the HTTP client to use
     */
    public BhNuwabProvider(URI uri, HttpClient httpClient) {
        super(ListSource.BH_NUWAB, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the page of members.
     *
     * @param html the page
     * @return the Speaker and one entity per member card
     * @throws ListIngestionException if the page holds no member card
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        Instant now = Instant.now();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher speaker = SPEAKER.matcher(html);
        if (speaker.find()) {
            String name = name(speaker.group(1));
            if (!name.isEmpty()) {
                entities.add(
                        entity(
                                "bh-nuwab-speaker",
                                name,
                                "Speaker of the Council of Representatives of Bahrain; "
                                        + MEMBER
                                        + district(clean(speaker.group(2))),
                                now));
            }
        }
        Set<String> seen = new LinkedHashSet<>();
        Matcher card = CARD.matcher(html);
        while (card.find()) {
            Matcher n = NAME.matcher(card.group(2));
            if (!n.find() || !seen.add(card.group(1))) {
                continue;
            }
            String name = name(n.group(1));
            if (name.isEmpty()) {
                continue;
            }
            Matcher d = DISTRICT.matcher(card.group(2));
            String district = d.find() ? clean(d.group(1)) : "";
            entities.add(
                    entity("bh-nuwab-" + card.group(1), name, MEMBER + district(district), now));
        }
        if (seen.isEmpty()) {
            throw new ListIngestionException(
                    "Council of Representatives page had no member cards; the page changed",
                    ListSource.BH_NUWAB);
        }
        return entities;
    }

    private static SanctionedEntity entity(String id, String name, String role, Instant now) {
        return new SanctionedEntity(
                id,
                EntityType.INDIVIDUAL,
                ListSource.BH_NUWAB,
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
                List.of("BH"),
                List.of(),
                List.of(),
                List.of(),
                role,
                List.of(new SanctionsProgram("BH-NUWAB", MEMBER, ListSource.BH_NUWAB)),
                null,
                now,
                Set.of(RiskTopic.PEP),
                List.of());
    }

    private static String district(String district) {
        return district.isEmpty() ? "" : " for " + district;
    }

    private static String name(String raw) {
        return HONORIFIC.matcher(clean(raw)).replaceFirst("").strip();
    }

    private static String clean(String s) {
        return s.replaceAll("<[^>]+>", " ")
                .replace("&#8217;", "’")
                .replace("&#039;", "'")
                .replace("&amp;", "&")
                .replace("&nbsp;", " ")
                .replaceAll("\\s+", " ")
                .strip();
    }
}
