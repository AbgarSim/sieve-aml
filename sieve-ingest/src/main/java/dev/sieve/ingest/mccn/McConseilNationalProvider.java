package dev.sieve.ingest.mccn;

import dev.sieve.core.ListIngestionException;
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
 * Fetches the members of Monaco's parliament, the National Council (Conseil National), from the
 * Council's page of elected members, as politically exposed persons.
 *
 * <p>The page lists the members of the current legislature by political group: each card gives the
 * given name and family name in separate fields and the member's office in the Council (President,
 * committee chair, "Conseiller National"). The gender is read from the grammatical gender of the
 * office ("Présidente", "Conseillère") when it has one. The page publishes no date of birth; photos
 * are not read. Ids are {@code mc-cn-} plus the slug of the member's page. Tagged {@link
 * RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://www.conseil-national.mc/elus-et-commissions/les-elus/">Conseil National:
 *     les élus</a>
 */
public final class McConseilNationalProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.conseil-national.mc/elus-et-commissions/les-elus/";
    private static final Pattern GROUP =
            Pattern.compile("<article class=\"elus-group\"[^>]*>(.*?)</article>", Pattern.DOTALL);
    private static final Pattern GROUP_TITLE =
            Pattern.compile("<h3 class=\"elus-group__title\">([^<]+)</h3>");
    private static final Pattern MEMBER =
            Pattern.compile(
                    "<li class=\"legislature-member\">.*?href=\"[^\"]*/elus/([a-z0-9-]+)/\""
                            + ".*?</li>",
                    Pattern.DOTALL);
    private static final Pattern FIRST =
            Pattern.compile("legislature-member__firstname\">([^<]*)</span>");
    private static final Pattern LAST =
            Pattern.compile("legislature-member__lastname\">([^<]*)</span>");
    private static final Pattern ROLE = Pattern.compile("legislature-member__role\">([^<]*)</p>");
    private static final Pattern FEMININE =
            Pattern.compile("^(Vice-)?Présidente\\b|^Conseillère\\b");
    private static final Pattern MASCULINE =
            Pattern.compile("^(Vice-)?Président\\b|^Conseiller\\b");

    /** Creates a provider that reads the page of elected members. */
    public McConseilNationalProvider() {
        super(ListSource.MC_CONSEIL_NATIONAL, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the page of elected members
     * @param httpClient the HTTP client to use
     */
    public McConseilNationalProvider(URI uri, HttpClient httpClient) {
        super(ListSource.MC_CONSEIL_NATIONAL, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the page of elected members.
     *
     * @param html the page
     * @return one entity per member
     * @throws ListIngestionException if the page lists no members
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher group = GROUP.matcher(html);
        while (group.find()) {
            String block = group.group(1);
            String groupName = first(GROUP_TITLE, block);
            Matcher member = MEMBER.matcher(block);
            while (member.find()) {
                String slug = member.group(1);
                String card = member.group();
                String given = first(FIRST, card);
                String family = first(LAST, card);
                if ((given.isEmpty() && family.isEmpty()) || !seen.add(slug)) {
                    continue;
                }
                entities.add(entity(slug, given, family, first(ROLE, card), groupName));
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "National Council page had no members; the page changed",
                    ListSource.MC_CONSEIL_NATIONAL);
        }
        return entities;
    }

    private static SanctionedEntity entity(
            String slug, String given, String family, String office, String group) {
        String full = (given + " " + family).strip();
        StringBuilder remarks = new StringBuilder("Member of the National Council of Monaco");
        if (!office.isEmpty()) {
            remarks.append("; ").append(office);
        }
        if (!group.isEmpty()) {
            remarks.append("; group: ").append(group);
        }
        Gender gender =
                FEMININE.matcher(office).find()
                        ? Gender.FEMALE
                        : MASCULINE.matcher(office).find() ? Gender.MALE : null;
        return new SanctionedEntity(
                "mc-cn-" + slug,
                EntityType.INDIVIDUAL,
                ListSource.MC_CONSEIL_NATIONAL,
                new NameInfo(
                        full,
                        given.isEmpty() ? null : given,
                        family.isEmpty() ? null : family,
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        ScriptType.LATIN),
                List.of(),
                List.of(),
                List.of(),
                List.of("MC"),
                List.of(),
                List.of(),
                List.of(),
                gender,
                null,
                remarks.toString(),
                List.of(),
                null,
                List.of(
                        new SanctionsProgram(
                                "MC-CONSEIL-NATIONAL",
                                "Member of the National Council of Monaco",
                                ListSource.MC_CONSEIL_NATIONAL)),
                null,
                Instant.now(),
                Set.of(RiskTopic.PEP),
                List.of(),
                List.of());
    }

    private static String first(Pattern pattern, String html) {
        Matcher m = pattern.matcher(html);
        return m.find() ? clean(m.group(1)) : "";
    }

    private static String clean(String s) {
        return s.replace("&nbsp;", " ")
                .replace("&#039;", "'")
                .replace("&#8217;", "’")
                .replace("&quot;", "\"")
                .replace("&amp;", "&")
                .replaceAll("\\s+", " ")
                .strip();
    }
}
