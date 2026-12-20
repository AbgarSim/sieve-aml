package dev.sieve.ingest.autas;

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
 * Fetches the members of both houses of the Parliament of Tasmania from the House of Assembly's
 * current members page, as politically exposed persons.
 *
 * <p>The page links every current member of the House of Assembly and, in its site menu, every
 * member of the Legislative Council, by name ("The Honourable Eric Abetz", "Tabatha Badger"). "The
 * Honourable" becomes the title "Hon" and the last word is taken as the family name. The page names
 * no division, party or date of birth. Ids are {@code au-tas-ha-} or {@code au-tas-lc-} plus the
 * slug of the member's page. Tagged {@link RiskTopic#PEP}, so the public site does not publish
 * these records.
 *
 * @see <a href="https://www.parliament.tas.gov.au/house-of-assembly/currentmembers">Parliament of
 *     Tasmania, House of Assembly members</a>
 */
public final class AuTasParliamentProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.parliament.tas.gov.au/house-of-assembly/currentmembers";
    private static final Pattern MEMBER =
            Pattern.compile(
                    "<a href=\"[^\"]*/(house-of-assembly/currentmembers|legislative-council/members)"
                            + "/([a-z0-9-]+)\"[^>]*>(.*?)</a>",
                    Pattern.DOTALL);
    private static final String HONOURABLE = "The Honourable ";

    /** Creates a provider that reads the House of Assembly's current members page. */
    public AuTasParliamentProvider() {
        super(ListSource.AU_TAS_PARLIAMENT, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the current members page
     * @param httpClient the HTTP client to use
     */
    public AuTasParliamentProvider(URI uri, HttpClient httpClient) {
        super(ListSource.AU_TAS_PARLIAMENT, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the current members page.
     *
     * @param html the page
     * @return one entity per member of either house
     * @throws ListIngestionException if the page links no member of one of the houses
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        int council = 0;
        Matcher m = MEMBER.matcher(html);
        while (m.find()) {
            boolean lc = m.group(1).startsWith("legislative");
            String id = (lc ? "au-tas-lc-" : "au-tas-ha-") + m.group(2);
            String name = HtmlTables.text(m.group(3));
            String title = null;
            if (name.startsWith(HONOURABLE)) {
                title = "Hon";
                name = name.substring(HONOURABLE.length()).strip();
            }
            if (name.isEmpty() || !seen.add(id)) {
                continue;
            }
            int space = name.lastIndexOf(' ');
            String house =
                    lc
                            ? "Member of the Tasmanian Legislative Council"
                            : "Member of the Tasmanian House of Assembly";
            council += lc ? 1 : 0;
            entities.add(
                    new SanctionedEntity(
                            id,
                            EntityType.INDIVIDUAL,
                            ListSource.AU_TAS_PARLIAMENT,
                            new NameInfo(
                                    name,
                                    space < 0 ? null : name.substring(0, space),
                                    space < 0 ? null : name.substring(space + 1),
                                    null,
                                    title,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of("AU"),
                            List.of(),
                            List.of(),
                            List.of(),
                            house,
                            List.of(
                                    new SanctionsProgram(
                                            lc ? "AU-TAS-LC" : "AU-TAS-HA",
                                            house,
                                            ListSource.AU_TAS_PARLIAMENT)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (council == 0 || council == entities.size()) {
            throw new ListIngestionException(
                    "Tasmanian Parliament members page did not link members of both houses; the"
                            + " page changed",
                    ListSource.AU_TAS_PARLIAMENT);
        }
        return entities;
    }
}
