package dev.sieve.ingest.aunt;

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
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the members of the Legislative Assembly of the Northern Territory from the Assembly's
 * members page, as politically exposed persons.
 *
 * <p>The page links every member of the current Assembly by name ("Hon Lia Finocchiaro", "Hon Robyn
 * Cahill OAM"); the page states that the members were elected at the latest general election. "Hon"
 * becomes the title, post-nominal honours are dropped and the last word is taken as the family
 * name. The page names no electorate, party or date of birth. Ids are {@code au-nt-mla-} plus the
 * slug of the member's page, in lower case. Tagged {@link RiskTopic#PEP}, so the public site does
 * not publish these records.
 *
 * @see <a href="https://parliament.nt.gov.au/members/by-name">Legislative Assembly of the Northern
 *     Territory, members</a>
 */
public final class AuNtAssemblyProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://parliament.nt.gov.au/members/by-name";
    private static final Pattern MEMBER =
            Pattern.compile("<a href=\"[^\"]*/members/by-name/([A-Za-z0-9-]+)\"[^>]*>(.*?)</a>");
    private static final Set<String> HONOURS = Set.of("AC", "AO", "AM", "OAM", "PSM", "APM", "MLA");

    /** Creates a provider that reads the Assembly's members page. */
    public AuNtAssemblyProvider() {
        super(ListSource.AU_NT_ASSEMBLY, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the members page
     * @param httpClient the HTTP client to use
     */
    public AuNtAssemblyProvider(URI uri, HttpClient httpClient) {
        super(ListSource.AU_NT_ASSEMBLY, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the members page.
     *
     * @param html the page
     * @return one entity per member
     * @throws ListIngestionException if the page links no member
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher m = MEMBER.matcher(html);
        while (m.find()) {
            String slug = m.group(1).toLowerCase(Locale.ROOT);
            List<String> words = new ArrayList<>(List.of(HtmlTables.text(m.group(2)).split(" ")));
            String title = null;
            if (!words.isEmpty() && words.get(0).equals("Hon")) {
                title = words.remove(0);
            }
            while (!words.isEmpty() && HONOURS.contains(words.get(words.size() - 1))) {
                words.remove(words.size() - 1);
            }
            if (words.isEmpty() || words.get(0).isEmpty() || !seen.add(slug)) {
                continue;
            }
            String full = String.join(" ", words);
            String family = words.size() > 1 ? words.get(words.size() - 1) : null;
            String given =
                    words.size() > 1 ? String.join(" ", words.subList(0, words.size() - 1)) : null;
            entities.add(
                    new SanctionedEntity(
                            "au-nt-mla-" + slug,
                            EntityType.INDIVIDUAL,
                            ListSource.AU_NT_ASSEMBLY,
                            new NameInfo(
                                    full,
                                    given,
                                    family,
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
                            "Member of the Legislative Assembly of the Northern Territory",
                            List.of(
                                    new SanctionsProgram(
                                            "AU-NT-LA",
                                            "Member of the Legislative Assembly of the Northern"
                                                    + " Territory",
                                            ListSource.AU_NT_ASSEMBLY)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Northern Territory Assembly members page had no members; the page changed",
                    ListSource.AU_NT_ASSEMBLY);
        }
        return entities;
    }
}
