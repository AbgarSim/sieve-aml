package dev.sieve.ingest.tzbunge;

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
 * Fetches the sitting members of Tanzania's National Assembly (Bunge) as politically exposed
 * persons, from the members table of the Assembly's Polis portal.
 *
 * <p>The table ("Wabunge") lists every member on one page: the Assembly's member number, the name,
 * the constituency ("Jimbo", or the kind of seat for members without one), the party and the kind
 * of membership (constituency member, special seats, nominated, member from the Zanzibar House of
 * Representatives, Attorney General). The page publishes no date of birth, and the photos are left
 * out. Ids are {@code tz-bunge-} plus the member number. Tagged {@link RiskTopic#PEP}, so the
 * public site does not publish these records.
 *
 * @see <a href="https://polis.bunge.go.tz/members">Bunge Polis: Wabunge</a>
 */
public final class TzBungeProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://polis.bunge.go.tz/members";
    private static final Pattern ROW = Pattern.compile("<tr>(.*?)</tr>", Pattern.DOTALL);
    private static final Pattern CELL = Pattern.compile("<td[^>]*>(.*?)</td>", Pattern.DOTALL);
    private static final Pattern MEMBER =
            Pattern.compile("<a href=\"[^\"]*/members/(\\d+)\"[^>]*>(.*?)</a>", Pattern.DOTALL);
    private static final String ROLE = "Member of the National Assembly of Tanzania";

    /** Creates a provider that reads the Polis members table. */
    public TzBungeProvider() {
        super(ListSource.TZ_BUNGE, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the members page
     * @param httpClient the HTTP client to use
     */
    public TzBungeProvider(URI uri, HttpClient httpClient) {
        super(ListSource.TZ_BUNGE, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the members page.
     *
     * @param html the page
     * @return one entity per member row
     * @throws ListIngestionException if the page holds no member row
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        Instant now = Instant.now();
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher row = ROW.matcher(html);
        while (row.find()) {
            List<String> cells = new ArrayList<>();
            Matcher cell = CELL.matcher(row.group(1));
            while (cell.find()) {
                cells.add(cell.group(1));
            }
            if (cells.size() < 5) {
                continue;
            }
            Matcher member = MEMBER.matcher(cells.get(1));
            if (!member.find() || !seen.add(member.group(1))) {
                continue;
            }
            String name = clean(member.group(2));
            if (name.isEmpty()) {
                continue;
            }
            String constituency = clean(cells.get(2));
            String party = clean(cells.get(3));
            String kind = clean(cells.get(4));
            StringBuilder role = new StringBuilder(ROLE);
            if (!kind.isEmpty()) {
                role.append(" (").append(kind).append(')');
            }
            if (!constituency.isEmpty()
                    && !constituency.equals("None")
                    && !constituency.equalsIgnoreCase(kind)
                    && !kind.endsWith(constituency)) {
                role.append(" for ").append(constituency);
            }
            if (!party.isEmpty() && !party.equals("-")) {
                role.append("; party: ").append(party);
            }
            entities.add(
                    new SanctionedEntity(
                            "tz-bunge-" + member.group(1),
                            EntityType.INDIVIDUAL,
                            ListSource.TZ_BUNGE,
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
                            List.of("TZ"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(new SanctionsProgram("TZ-BUNGE", ROLE, ListSource.TZ_BUNGE)),
                            null,
                            now,
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Bunge members page had no members; the page changed", ListSource.TZ_BUNGE);
        }
        return entities;
    }

    private static String clean(String s) {
        return s.replaceAll("<[^>]+>", " ")
                .replace("&#039;", "'")
                .replace("&#39;", "'")
                .replace("&amp;", "&")
                .replace("&nbsp;", " ")
                .replaceAll("\\s+", " ")
                .strip();
    }
}
