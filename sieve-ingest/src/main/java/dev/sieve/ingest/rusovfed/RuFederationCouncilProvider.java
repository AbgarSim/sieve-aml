package dev.sieve.ingest.rusovfed;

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
import dev.sieve.ingest.HtmlTables;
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
 * Fetches the members of the Federation Council of the Russian Federation from the Council's
 * English members page, as politically exposed persons.
 *
 * <p>The page lists every senator alphabetically with name (given name, then family name in bold,
 * in English transliteration) and the region the senator represents, as the Council names it. Ids
 * are {@code ru-fc-} plus the Council's person id. The photos are served over plain HTTP and are
 * not kept. Tagged {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="http://council.gov.ru/en/structure/members/">Federation Council of the Federal
 *     Assembly of the Russian Federation</a>
 */
public final class RuFederationCouncilProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "http://council.gov.ru/en/structure/members/";
    private static final Pattern PERSON =
            Pattern.compile(
                    "<a href=\"/en/structure/persons/(\\d+)/\"\\s*"
                            + "class=\"group__persons__item[^\"]*\"\\s*"
                            + "data-title=\"([^\"]*)\"\\s*"
                            + "(?:data-region-id=\"[^\"]*\"\\s*data-region-title=\"([^\"]*)\"\\s*)?>"
                            + ".*?<span class=\"group__persons__item__title\">(.*?)</span>",
                    Pattern.DOTALL);
    private static final Pattern FAMILY = Pattern.compile("<b>([^<]*)</b>");

    /** Creates a provider that reads the Council's members page. */
    public RuFederationCouncilProvider() {
        super(ListSource.RU_FEDERATION_COUNCIL, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the members page
     * @param httpClient the HTTP client to use
     */
    public RuFederationCouncilProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.RU_FEDERATION_COUNCIL,
                uri,
                "text/html",
                httpClient,
                Duration.ofSeconds(90));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the members page.
     *
     * @param html the page
     * @return one entity per senator
     */
    static List<SanctionedEntity> parse(String html) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher m = PERSON.matcher(html);
        while (m.find()) {
            String id = m.group(1);
            String full = HtmlTables.text(m.group(2));
            if (full.isEmpty() || !seen.add(id)) {
                continue;
            }
            String family = null;
            String given = null;
            Matcher b = FAMILY.matcher(m.group(4));
            if (b.find()) {
                String f = HtmlTables.text(b.group(1));
                if (!f.isEmpty() && full.endsWith(" " + f)) {
                    family = f;
                    given = full.substring(0, full.length() - f.length() - 1);
                }
            }
            StringBuilder role = new StringBuilder("Member of the Federation Council of Russia");
            String region = m.group(3) == null ? "" : HtmlTables.text(m.group(3));
            if (!region.isEmpty()) {
                role.append("; region as named by the Council: ").append(region);
            }
            entities.add(
                    new SanctionedEntity(
                            "ru-fc-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.RU_FEDERATION_COUNCIL,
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
                            List.of("RU"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "RU-FEDERATION-COUNCIL",
                                            "Member of the Federation Council of Russia",
                                            ListSource.RU_FEDERATION_COUNCIL)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Federation Council members page had no members; the page changed",
                    ListSource.RU_FEDERATION_COUNCIL);
        }
        return entities;
    }
}
