package dev.sieve.ingest.auwa;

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
import java.net.URLDecoder;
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
 * Fetches the members of both houses of the Parliament of Western Australia from the Parliament's
 * list of current members, as politically exposed persons.
 *
 * <p>Each row of the list gives the member's name with titles and the family name in capitals, MLA
 * (Legislative Assembly) or MLC (Legislative Council), any ministry or other office, the party and
 * the electorate or region. The link to the member's page carries the name as "family, given
 * (preferred)", from which the family name's spelling and, when it differs, the given name in full
 * come. The photo and contact columns are not read. Ids are {@code au-wa-mp-} plus that link name
 * in lower case. Tagged {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://www.parliament.wa.gov.au/parliament/memblist.nsf/WAllMembers">Parliament of
 *     Western Australia, current members</a>
 */
public final class AuWaParliamentProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.parliament.wa.gov.au/parliament/memblist.nsf/WAllMembers";
    private static final Pattern LINK =
            Pattern.compile(
                    "<a href=\"[^\"]*WAllMembersFlat2/([^\"?]+)\\?opendocument\"[^>]*>(.*?)</a>(.*)",
                    Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern KEY =
            Pattern.compile("([^,]+),\\s*([^(]*?)\\s*(?:\\(([^)]*)\\))?");
    private static final Set<String> TITLES =
            Set.of("Hon", "Dr", "Mr", "Mrs", "Ms", "Miss", "Prof", "Professor");

    /** Creates a provider that reads the Parliament's list of current members. */
    public AuWaParliamentProvider() {
        super(ListSource.AU_WA_PARLIAMENT, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the list of current members
     * @param httpClient the HTTP client to use
     */
    public AuWaParliamentProvider(URI uri, HttpClient httpClient) {
        super(ListSource.AU_WA_PARLIAMENT, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the list of current members.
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
                Matcher link = LINK.matcher(row.get(1));
                if (!link.find()) {
                    continue;
                }
                String key = URLDecoder.decode(link.group(1), StandardCharsets.UTF_8).strip();
                String id = key.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-");
                id = id.replaceAll("^-+|-+$", "");
                if (id.isEmpty() || !seen.add(id)) {
                    continue;
                }
                Matcher k = KEY.matcher(key);
                String keyFamily = k.matches() ? k.group(1).strip() : null;
                String keyGiven = k.matches() ? k.group(2).strip() : null;
                List<String> words =
                        new ArrayList<>(List.of(HtmlTables.text(link.group(2)).split(" ")));
                List<String> titles = new ArrayList<>();
                while (words.size() > 1 && TITLES.contains(words.get(0))) {
                    titles.add(words.remove(0));
                }
                List<String> given = new ArrayList<>();
                List<String> caps = new ArrayList<>();
                for (String w : words) {
                    if (w.length() > 1 && w.equals(w.toUpperCase(Locale.ROOT))) {
                        caps.add(w);
                    } else if (caps.isEmpty()) {
                        given.add(w);
                    }
                }
                String family =
                        keyFamily != null && keyFamily.equalsIgnoreCase(String.join(" ", caps))
                                ? keyFamily
                                : String.join(" ", caps);
                String givenName = String.join(" ", given);
                String full = (givenName + " " + family).strip();
                List<NameInfo> aliases = new ArrayList<>();
                if (keyGiven != null
                        && !keyGiven.isEmpty()
                        && !keyGiven.equals(givenName)
                        && keyFamily != null) {
                    aliases.add(
                            new NameInfo(
                                    keyGiven + " " + keyFamily,
                                    keyGiven,
                                    keyFamily,
                                    null,
                                    null,
                                    NameType.AKA,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN));
                }
                List<String> lines = HtmlTables.lines(link.group(3));
                boolean council = !lines.isEmpty() && lines.get(0).startsWith("MLC");
                String house =
                        council
                                ? "Member of the Western Australian Legislative Council"
                                : "Member of the Western Australian Legislative Assembly";
                StringBuilder role = new StringBuilder(house);
                String electorate = HtmlTables.text(row.get(2));
                if (!electorate.isEmpty()) {
                    role.append(council ? " for the " : " for ").append(electorate);
                    if (council) {
                        role.append(" region");
                    }
                }
                String party = null;
                List<String> offices = new ArrayList<>();
                for (String line : lines.subList(Math.min(1, lines.size()), lines.size())) {
                    if (line.startsWith("Party:")) {
                        party = line.substring(6).strip();
                    } else {
                        offices.add(line);
                    }
                }
                if (party != null && !party.isEmpty()) {
                    role.append("; party: ").append(party);
                }
                for (String office : offices) {
                    role.append("; ").append(office);
                }
                entities.add(
                        new SanctionedEntity(
                                "au-wa-mp-" + id,
                                EntityType.INDIVIDUAL,
                                ListSource.AU_WA_PARLIAMENT,
                                new NameInfo(
                                        full,
                                        givenName.isEmpty() ? null : givenName,
                                        family.isEmpty() ? null : family,
                                        null,
                                        titles.isEmpty() ? null : String.join(" ", titles),
                                        NameType.PRIMARY,
                                        NameStrength.STRONG,
                                        ScriptType.LATIN),
                                aliases,
                                List.of(),
                                List.of(),
                                List.of("AU"),
                                List.of(),
                                List.of(),
                                List.of(),
                                role.toString(),
                                List.of(
                                        new SanctionsProgram(
                                                council ? "AU-WA-LC" : "AU-WA-LA",
                                                house,
                                                ListSource.AU_WA_PARLIAMENT)),
                                null,
                                Instant.now(),
                                Set.of(RiskTopic.PEP),
                                List.of()));
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Western Australian Parliament member list had no members; the page changed",
                    ListSource.AU_WA_PARLIAMENT);
        }
        return entities;
    }
}
