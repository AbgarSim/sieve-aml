package dev.sieve.ingest.auact;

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
 * Fetches the members of the Legislative Assembly for the Australian Capital Territory from the
 * Assembly's table of current members, as politically exposed persons.
 *
 * <p>Each row of the table gives the member's name (family name in bold) with any office below it
 * (Chief Minister, Minister, Whip), the electorate and the party. The contact column is not read.
 * The page publishes no date of birth. Ids are {@code au-act-mla-} plus the slug of the member's
 * page. Tagged {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://www.parliament.act.gov.au/members/current">ACT Legislative Assembly,
 *     current members</a>
 */
public final class AuActAssemblyProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.parliament.act.gov.au/members/current";
    private static final Pattern LINK =
            Pattern.compile(
                    "<a href=\"[^\"]*/members/current/([a-z0-9-]+)\"[^>]*>(.*?)</a>(.*)",
                    Pattern.DOTALL);
    private static final Pattern FAMILY =
            Pattern.compile("<(?:strong|b)>(.*?)</(?:strong|b)>", Pattern.DOTALL);

    /** Creates a provider that reads the Assembly's current members page. */
    public AuActAssemblyProvider() {
        super(ListSource.AU_ACT_ASSEMBLY, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the current members page
     * @param httpClient the HTTP client to use
     */
    public AuActAssemblyProvider(URI uri, HttpClient httpClient) {
        super(ListSource.AU_ACT_ASSEMBLY, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the current members page.
     *
     * @param html the page
     * @return one entity per member
     * @throws ListIngestionException if the page lists no member
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (List<List<String>> table : HtmlTables.tables(html)) {
            for (List<String> row : table) {
                if (row.size() < 3) {
                    continue;
                }
                Matcher link = LINK.matcher(row.get(0));
                if (!link.find() || !seen.add(link.group(1))) {
                    continue;
                }
                String full = HtmlTables.text(link.group(2));
                Matcher bold = FAMILY.matcher(link.group(2));
                String family = bold.find() ? HtmlTables.text(bold.group(1)) : null;
                String given =
                        family != null && full.endsWith(" " + family)
                                ? full.substring(0, full.length() - family.length()).strip()
                                : null;
                StringBuilder role = new StringBuilder("Member of the ACT Legislative Assembly");
                String electorate = HtmlTables.text(row.get(1));
                if (!electorate.isEmpty()) {
                    role.append(" for ").append(electorate);
                }
                String party = HtmlTables.text(row.get(2)).replace("⬤", "").strip();
                if (!party.isEmpty()) {
                    role.append("; party: ").append(party);
                }
                String office = HtmlTables.text(link.group(3));
                if (!office.isEmpty()) {
                    role.append("; ").append(office);
                }
                entities.add(
                        new SanctionedEntity(
                                "au-act-mla-" + link.group(1),
                                EntityType.INDIVIDUAL,
                                ListSource.AU_ACT_ASSEMBLY,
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
                                List.of("AU"),
                                List.of(),
                                List.of(),
                                List.of(),
                                role.toString(),
                                List.of(
                                        new SanctionsProgram(
                                                "AU-ACT-LA",
                                                "Member of the ACT Legislative Assembly",
                                                ListSource.AU_ACT_ASSEMBLY)),
                                null,
                                Instant.now(),
                                Set.of(RiskTopic.PEP),
                                List.of()));
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "ACT Legislative Assembly members page had no members; the page changed",
                    ListSource.AU_ACT_ASSEMBLY);
        }
        return entities;
    }
}
