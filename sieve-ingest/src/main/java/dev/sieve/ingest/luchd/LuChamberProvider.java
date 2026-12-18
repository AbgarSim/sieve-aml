package dev.sieve.ingest.luchd;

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
 * Fetches the members of Luxembourg's Chamber of Deputies from the Chamber's deputies page, as
 * politically exposed persons.
 *
 * <p>The page shows a card per deputy with name, political group or sensitivity, role in it and
 * constituency (in French). Each deputy appears more than once on the page; the first card is kept.
 * Ids are {@code lu-mp-} plus the Chamber's deputy number. Tagged {@link RiskTopic#PEP}, so the
 * public site does not publish these records.
 *
 * @see <a href="https://www.chd.lu/en/deputies">Chambre des Députés du Grand-Duché de
 *     Luxembourg</a>
 */
public final class LuChamberProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.chd.lu/en/deputies";
    private static final Pattern CARD =
            Pattern.compile(
                    "<a href=\"/en/deputy/(\\d+)\"[^>]*>(?:(?!</a>).)*?<div class=\"h5\">([^<]+)</div>"
                            + "\\s*<div class=\"small\">([^<]*)</div>"
                            + "\\s*<div class=\"small text-gray-400\">\\s*([^<]*?)\\s*</div>",
                    Pattern.DOTALL);

    /** Creates a provider that reads the Chamber's deputies page. */
    public LuChamberProvider() {
        super(ListSource.LU_CHAMBER, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the deputies page
     * @param httpClient the HTTP client to use
     */
    public LuChamberProvider(URI uri, HttpClient httpClient) {
        super(ListSource.LU_CHAMBER, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the deputies page.
     *
     * @param html the page
     * @return one entity per deputy
     */
    static List<SanctionedEntity> parse(String html) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher m = CARD.matcher(html);
        while (m.find()) {
            String id = m.group(1);
            String name = clean(m.group(2));
            if (name.isEmpty() || !seen.add(id)) {
                continue;
            }
            StringBuilder role =
                    new StringBuilder("Member of the Chamber of Deputies of Luxembourg");
            String line = clean(m.group(4));
            int at = line.indexOf("Circonscription ");
            if (at >= 0) {
                role.append(" for the ")
                        .append(line.substring(at + "Circonscription ".length()).strip())
                        .append(" constituency");
            }
            String group = clean(m.group(3));
            if (!group.isEmpty()) {
                role.append("; group: ").append(group);
            }
            String function = at > 0 ? line.substring(0, at).replaceAll("[,\\s]+$", "") : "";
            if (function.startsWith("Président")) {
                role.append("; group president");
            }
            entities.add(
                    new SanctionedEntity(
                            "lu-mp-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.LU_CHAMBER,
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
                            List.of("LU"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "LU-CHAMBER",
                                            "Member of the Chamber of Deputies of Luxembourg",
                                            ListSource.LU_CHAMBER)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Chamber deputies page had no deputies; the page changed",
                    ListSource.LU_CHAMBER);
        }
        return entities;
    }

    private static String clean(String s) {
        return s.replace("&quot;", "\"")
                .replace("&amp;", "&")
                .replace("&#039;", "'")
                .replace("&nbsp;", " ")
                .replaceAll("\\s+", " ")
                .strip();
    }
}
