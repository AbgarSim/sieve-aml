package dev.sieve.ingest.lvsaeima;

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
 * Fetches the sitting members of Latvia's parliament, the Saeima, from the Saeima's list of
 * deputies of the current (15th) Saeima, as politically exposed persons.
 *
 * <p>Each deputy card carries its data as attributes: given name, family name, electoral
 * constituency, faction, whether the deputy is current or former and whether the mandate is
 * permanent or temporary (a substitute for a deputy whose mandate is suspended). The page shows
 * every card twice, in a list and a gallery. Former deputies are left out. The page publishes no
 * date of birth. Ids are {@code lv-saeima-} plus the slug of the deputy's page. Tagged {@link
 * RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://www.saeima.lv/lv/sasaukumi/15-saeima/deputati/">15. Saeimas deputāti</a>
 */
public final class LvSaeimaProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.saeima.lv/lv/sasaukumi/15-saeima/deputati/";
    private static final Pattern CARD =
            Pattern.compile("<li (data-name=[^>]*)>(.*?)</li>", Pattern.DOTALL);
    private static final Pattern ATTR = Pattern.compile("data-([a-z-]+)=\"([^\"]*)\"");
    private static final Pattern LINK =
            Pattern.compile("href=\"/lv/sasaukumi/[^/\"]+/deputati/([a-z0-9-]+)/\"");

    /** Creates a provider that reads the list of deputies of the current Saeima. */
    public LvSaeimaProvider() {
        super(ListSource.LV_SAEIMA, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the list of deputies
     * @param httpClient the HTTP client to use
     */
    public LvSaeimaProvider(URI uri, HttpClient httpClient) {
        super(ListSource.LV_SAEIMA, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the list of deputies.
     *
     * @param html the page
     * @return one entity per current deputy
     */
    static List<SanctionedEntity> parse(String html) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher card = CARD.matcher(html);
        while (card.find()) {
            Map<String, String> data = new HashMap<>();
            Matcher a = ATTR.matcher(card.group(1));
            while (a.find()) {
                data.put(a.group(1), clean(a.group(2)));
            }
            Matcher link = LINK.matcher(card.group(2));
            if (!"current".equals(data.get("status")) || !link.find()) {
                continue;
            }
            String slug = link.group(1);
            String given = blankToNull(data.get("vards"));
            String family = blankToNull(data.get("uzvards"));
            if ((given == null && family == null) || !seen.add(slug)) {
                continue;
            }
            String full = given == null ? family : family == null ? given : given + " " + family;
            StringBuilder role = new StringBuilder("Member of the Saeima of Latvia");
            if ("uz_laiku".equals(data.get("mandats"))) {
                role.append(" (temporary mandate)");
            }
            String constituency = blankToNull(data.get("apgabals"));
            if (constituency != null) {
                role.append(" for ").append(constituency);
            }
            String faction = blankToNull(data.get("frakcija-label"));
            if (faction != null) {
                role.append("; faction: ").append(faction);
            }
            entities.add(
                    new SanctionedEntity(
                            "lv-saeima-" + slug,
                            EntityType.INDIVIDUAL,
                            ListSource.LV_SAEIMA,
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
                            List.of("LV"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "LV-SAEIMA",
                                            "Member of the Saeima of Latvia",
                                            ListSource.LV_SAEIMA)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Saeima list had no current deputies; the page changed", ListSource.LV_SAEIMA);
        }
        return entities;
    }

    private static String blankToNull(String s) {
        return s == null || s.isEmpty() ? null : s;
    }

    private static String clean(String s) {
        return s.replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&amp;", "&")
                .replaceAll("\\s+", " ")
                .strip();
    }
}
