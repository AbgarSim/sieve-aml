package dev.sieve.ingest.usstate;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.HtmlTables;
import dev.sieve.ingest.StableIds;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the U.S. Department of State's Terrorist Exclusion List: organisations designated under
 * section 411 of the USA PATRIOT Act, whose members and supporters are inadmissible to the United
 * States.
 *
 * <p>The page lists the designees as one bulleted list under the heading "Terrorist Exclusion List
 * Designees" and the delisted groups under a second heading, which is not read. "a.k.a." and
 * "f.k.a." names and bracketed acronyms become aliases. Ids are {@code us-tel-} followed by a hash
 * of the name.
 *
 * @see <a href="https://www.state.gov/terrorist-exclusion-list/">Terrorist Exclusion List</a>
 */
public final class UsStateTelProvider extends AbstractListProvider {

    /** The State Department page listing the designees. */
    public static final String DEFAULT_URL = "https://www.state.gov/terrorist-exclusion-list/";

    private static final Pattern DESIGNEES =
            Pattern.compile(
                    "<h[1-6][^>]*>[^<]*Exclusion List Designees[^<]*</h[1-6]>\\s*<ul[^>]*>(.*?)</ul>",
                    Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern ITEM =
            Pattern.compile("<li[^>]*>(.*?)</li>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    /** Creates a provider that reads the State Department page. */
    public UsStateTelProvider() {
        super(ListSource.US_STATE_TEL, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom source URI and HTTP client (for testing).
     *
     * @param sourceUri the URI to fetch the page from
     * @param httpClient the HTTP client to use for requests
     */
    public UsStateTelProvider(URI sourceUri, HttpClient httpClient) {
        super(ListSource.US_STATE_TEL, sourceUri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        String html = new String(responseBody, StandardCharsets.UTF_8);
        Matcher list = DESIGNEES.matcher(html);
        if (!list.find()) {
            throw new ListIngestionException(
                    "The TEL page has no designees list", ListSource.US_STATE_TEL);
        }
        List<SanctionedEntity> entities = new ArrayList<>();
        StableIds ids = new StableIds("us-tel-");
        Instant now = Instant.now();
        Matcher item = ITEM.matcher(list.group(1));
        while (item.find()) {
            StateNames names = StateNames.parse(HtmlTables.text(item.group(1)));
            if (names == null) {
                continue;
            }
            List<NameInfo> aliases = new ArrayList<>();
            for (String alias : names.aliases()) {
                aliases.add(new NameInfo(alias, null, null, null, null, NameType.AKA, null, null));
            }
            entities.add(
                    new SanctionedEntity(
                            ids.next(names.primary()),
                            EntityType.ORGANIZATION,
                            ListSource.US_STATE_TEL,
                            new NameInfo(
                                    names.primary(),
                                    null,
                                    null,
                                    null,
                                    null,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    null),
                            aliases,
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of(),
                            names.notes().isEmpty() ? null : String.join("\n", names.notes()),
                            List.of(
                                    new SanctionsProgram(
                                            "TEL",
                                            "Terrorist Exclusion List (INA section 212(a)(3)(B)(vi)(II))",
                                            ListSource.US_STATE_TEL)),
                            null,
                            now,
                            Set.of(RiskTopic.SANCTION),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "The TEL designees list is empty", ListSource.US_STATE_TEL);
        }
        return entities;
    }
}
