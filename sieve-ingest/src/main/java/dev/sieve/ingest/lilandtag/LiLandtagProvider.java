package dev.sieve.ingest.lilandtag;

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
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the members and deputy members of the Landtag of the Principality of Liechtenstein from
 * the Landtag's members page, as politically exposed persons.
 *
 * <p>The page lists the 25 members and their deputies by electoral district (Oberland, Unterland),
 * with photo, name (family name first), party and, for the president and vice-president, their
 * office. The member's title ("Abgeordneter" or "Abgeordnete") gives the gender. Ids are {@code
 * li-lt-} plus the Landtag's person id. Tagged {@link RiskTopic#PEP}, so the public site does not
 * publish these records.
 *
 * @see <a href="https://www.landtag.li/abgeordnete">Landtag des Fürstentum Liechtensteins</a>
 */
public final class LiLandtagProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.landtag.li/abgeordnete";
    private static final String SITE = "https://www.landtag.li";
    private static final Pattern ITEM =
            Pattern.compile(
                    "<label class=\"abglist__districtlabel\">([^<]*)</label>\\s*"
                            + "<h3 class=\"abglist__districttitle\">([^<]*)</h3>"
                            + "|<div id=\"main_rep(\\w+?)_div_\\d+\" class=\"abglist__member member[^\"]*\""
                            + " data-id=\"(\\d+)\">(.*?)<div class=\"member__name\"><a href=\"([^\"]*)\">"
                            + "([^<]*)</a>(?:<br/><span class=\"member__role\">([^<]*)</span>)?",
                    Pattern.DOTALL);
    private static final Pattern PHOTO =
            Pattern.compile(
                    "<img class=\"member__thumb\" src=\"(https://[^\"]+)\" alt=\"Portraitbild von ([^\"]*)\"");
    private static final Pattern TITLE =
            Pattern.compile("<span class=\"member__role2\">([^<]*)</span>");
    private static final Pattern PARTY =
            Pattern.compile("<span class=\"member__party\">([^<]*)</span>");

    /** Creates a provider that reads the Landtag's members page. */
    public LiLandtagProvider() {
        super(ListSource.LI_LANDTAG, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the members page
     * @param httpClient the HTTP client to use
     */
    public LiLandtagProvider(URI uri, HttpClient httpClient) {
        super(ListSource.LI_LANDTAG, uri, "text/html", httpClient, Duration.ofSeconds(90));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    private static final class Member {
        String listed;
        String alt;
        String photo;
        String page;
        String title;
        String party;
        String office;
        boolean deputy;
        String district;
    }

    /**
     * Builds the entities from the members page.
     *
     * @param html the page
     * @return one entity per member and deputy member
     */
    static List<SanctionedEntity> parse(String html) {
        Map<String, Member> members = new LinkedHashMap<>();
        String label = null;
        String district = null;
        Matcher m = ITEM.matcher(html);
        while (m.find()) {
            if (m.group(1) != null) {
                label = HtmlTables.text(m.group(1));
                district = HtmlTables.text(m.group(2));
                continue;
            }
            boolean leaders = m.group(3).startsWith("Leaders");
            Member member = members.computeIfAbsent(m.group(4), k -> new Member());
            String block = m.group(5);
            member.listed = HtmlTables.text(m.group(7));
            member.page = SITE + m.group(6);
            Matcher photo = PHOTO.matcher(block);
            if (photo.find()) {
                member.photo = photo.group(1);
                member.alt = HtmlTables.text(photo.group(2));
            }
            Matcher title = TITLE.matcher(block);
            if (title.find()) {
                member.title = HtmlTables.text(title.group(1));
            }
            Matcher party = PARTY.matcher(block);
            if (party.find() && !HtmlTables.text(party.group(1)).isEmpty()) {
                member.party = HtmlTables.text(party.group(1));
            }
            if (m.group(8) != null && !HtmlTables.text(m.group(8)).isEmpty()) {
                member.office = HtmlTables.text(m.group(8));
            }
            if (!leaders && district != null) {
                member.district = district;
                member.deputy = label != null && label.startsWith("Stellvertret");
            }
        }
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Map.Entry<String, Member> e : members.entrySet()) {
            Member mb = e.getValue();
            NameInfo name = name(mb.listed, mb.alt);
            if (name == null) {
                continue;
            }
            StringBuilder role =
                    new StringBuilder(
                            mb.deputy
                                    ? "Deputy member of the Landtag of Liechtenstein"
                                    : "Member of the Landtag of Liechtenstein");
            if (mb.district != null) {
                role.append(" for ").append(mb.district);
            }
            if (mb.office != null) {
                role.append("; ").append(mb.office);
            }
            if (mb.party != null) {
                role.append("; party: ").append(mb.party);
            }
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "li-lt-" + e.getKey(),
                            EntityType.INDIVIDUAL,
                            ListSource.LI_LANDTAG,
                            name,
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of("LI"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "LI-LANDTAG",
                                            "Member of the Landtag of Liechtenstein",
                                            ListSource.LI_LANDTAG)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            if ("Abgeordneter".equals(mb.title)) {
                entity = entity.withGender(Gender.MALE);
            } else if ("Abgeordnete".equals(mb.title)) {
                entity = entity.withGender(Gender.FEMALE);
            }
            if (mb.photo != null) {
                entity =
                        entity.withImages(
                                List.of(
                                        new EntityImage(
                                                mb.photo,
                                                null,
                                                mb.page,
                                                "Landtag des Fürstentum Liechtensteins",
                                                null)));
            }
            entities.add(entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Landtag members page had no members; the page changed", ListSource.LI_LANDTAG);
        }
        return entities;
    }

    /**
     * The list shows "Bühler-Nigsch Dagmar" and the photo's caption "Dagmar Bühler-Nigsch": the
     * caption gives the order, the list where the family name ends.
     *
     * @param listed the name as the list shows it, family name first
     * @param alt the photo's caption, given name first, or {@code null}
     * @return the name, or {@code null} when the list shows none
     */
    static NameInfo name(String listed, String alt) {
        if (listed == null || listed.isEmpty()) {
            return null;
        }
        String full = alt == null || alt.isEmpty() ? listed : alt;
        String given = null;
        String family = null;
        String[] words = listed.split(" ");
        for (int i = 1; i < words.length; i++) {
            String f = String.join(" ", List.of(words).subList(0, i));
            String g = String.join(" ", List.of(words).subList(i, words.length));
            if (full.equals(g + " " + f)) {
                family = f;
                given = g;
                break;
            }
        }
        return new NameInfo(
                full,
                given,
                family,
                null,
                null,
                NameType.PRIMARY,
                NameStrength.STRONG,
                ScriptType.LATIN);
    }
}
