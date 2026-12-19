package dev.sieve.ingest.tjmajlis;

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
import dev.sieve.ingest.StableIds;
import java.net.URI;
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
 * Fetches the members of the Majlisi milli, the upper chamber of Tajikistan's parliament (Majlisi
 * Olii), from the chamber's list of members, as politically exposed persons.
 *
 * <p>The list ({@code /azoi-majlisi-milli/}) is one server-rendered page of the seventh convocation
 * (2025-2030) with a picture box per member: a photo and the name, family name first, in Tajik
 * Cyrillic. The chair and the deputy chairs link to their office pages ({@code
 * raisi-majlisi-milli}, {@code muovini-yakumi-rais}, {@code muovini-rais}); their office is added
 * to the remarks. The page writes some names in capitals or lower case; each word is given a
 * capital first letter. Ids are {@code tj-mm-} plus a hash of the name, as the page has no member
 * number. Tagged {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://majmilli.tj/azoi-majlisi-milli/">Majlisi milli members</a>
 */
public final class TjMajlisiMilliProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://majmilli.tj/azoi-majlisi-milli/";
    private static final String ROLE = "Member of the Majlisi milli of Tajikistan";
    private static final Pattern BOX =
            Pattern.compile(
                    "<div class=\"elementor-image-box-wrapper\">(.*?)</h3>", Pattern.DOTALL);
    private static final Pattern TITLE =
            Pattern.compile(
                    "<h3 class=\"elementor-image-box-title\"><a href=\"([^\"]+)\">(.*)</a>",
                    Pattern.DOTALL);
    private static final Pattern IMG = Pattern.compile("<img [^>]*src=\"([^\"]+)\"");

    /** Creates a provider that reads the Majlisi milli list of members. */
    public TjMajlisiMilliProvider() {
        super(ListSource.TJ_MAJLISI_MILLI, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the list of members
     * @param httpClient the HTTP client to use
     */
    public TjMajlisiMilliProvider(URI uri, HttpClient httpClient) {
        super(ListSource.TJ_MAJLISI_MILLI, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the list page.
     *
     * @param html the page
     * @return one entity per member
     */
    static List<SanctionedEntity> parse(String html) {
        StableIds ids = new StableIds("tj-mm-");
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher box = BOX.matcher(html);
        while (box.find()) {
            Matcher t = TITLE.matcher(box.group(1));
            if (!t.find()) {
                continue;
            }
            String page = t.group(1);
            String name = capitalise(HtmlTables.text(t.group(2)));
            if (name.isEmpty() || !seen.add(name.toLowerCase(Locale.ROOT))) {
                continue;
            }
            String[] words = name.split(" ");
            String office = office(page);
            String role = office == null ? ROLE : ROLE + "; " + office;
            SanctionedEntity entity =
                    new SanctionedEntity(
                            ids.next(name),
                            EntityType.INDIVIDUAL,
                            ListSource.TJ_MAJLISI_MILLI,
                            new NameInfo(
                                    name,
                                    words.length == 2 ? words[1] : null,
                                    words.length == 2 ? words[0] : null,
                                    null,
                                    null,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.CYRILLIC),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of("TJ"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role,
                            List.of(
                                    new SanctionsProgram(
                                            "TJ-MAJLISI-MILLI", ROLE, ListSource.TJ_MAJLISI_MILLI)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            Matcher img = IMG.matcher(box.group(1));
            if (img.find()) {
                entity =
                        entity.withImages(
                                List.of(
                                        new EntityImage(
                                                img.group(1), null, page, "Majlisi milli", null)));
            }
            entities.add(entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Majlisi milli list had no members; the page changed",
                    ListSource.TJ_MAJLISI_MILLI);
        }
        return entities;
    }

    private static String office(String page) {
        if (page.endsWith("/raisi-majlisi-milli/")) {
            return "Chair of the Majlisi milli";
        }
        if (page.endsWith("/muovini-yakumi-rais/")) {
            return "First Deputy Chair of the Majlisi milli";
        }
        if (page.endsWith("/muovini-rais/")) {
            return "Deputy Chair of the Majlisi milli";
        }
        return null;
    }

    /**
     * Gives each word of a name a capital first letter and lower-case rest.
     *
     * @param name the name as written on the page
     * @return the name
     */
    static String capitalise(String name) {
        StringBuilder out = new StringBuilder();
        for (String word : name.strip().split("\\s+")) {
            if (word.isEmpty()) {
                continue;
            }
            if (!out.isEmpty()) {
                out.append(' ');
            }
            int first = word.offsetByCodePoints(0, 1);
            out.append(word.substring(0, first).toUpperCase(Locale.ROOT))
                    .append(word.substring(first).toLowerCase(Locale.ROOT));
        }
        return out.toString();
    }
}
