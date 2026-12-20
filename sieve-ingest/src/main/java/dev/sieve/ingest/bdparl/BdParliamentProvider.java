package dev.sieve.ingest.bdparl;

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
 * Fetches the members of the Parliament of Bangladesh (Jatiya Sangsad) from the Parliament's list
 * of members, as politically exposed persons.
 *
 * <p>The list, asked for with a page size above the number of seats so that one page holds every
 * member, gives each member's name, party and seat: the seat number and the constituency, such as
 * {@code 1 Panchagarh-1}, or a seat reserved for women, such as {@code 301 Women Seat-1}. A leading
 * Barrister, Advocate, Dr., Engr. or Prof. goes to the title. Photos are not read and the list
 * publishes no date of birth. Ids are {@code bd-mp-} plus the seat number. Tagged {@link
 * RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://www.parliament.gov.bd/members/list-of-members">Parliament of Bangladesh,
 *     list of members</a>
 */
public final class BdParliamentProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.parliament.gov.bd/members/list-of-members?limit=350&page=1";
    private static final Pattern NAME = Pattern.compile("<h2[^>]*>(.*?)</h2>", Pattern.DOTALL);
    private static final Pattern SEAT = Pattern.compile("^(\\d+)\\s+(.+)$");
    private static final Pattern TITLE =
            Pattern.compile("^((?:(?:Barrister|Advocate|Adv\\.|Dr\\.|Engr\\.|Prof\\.)\\s+)+)(.+)$");

    /** Creates a provider that reads the list of members. */
    public BdParliamentProvider() {
        super(ListSource.BD_PARLIAMENT, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the list of members
     * @param httpClient the HTTP client to use
     */
    public BdParliamentProvider(URI uri, HttpClient httpClient) {
        super(ListSource.BD_PARLIAMENT, uri, "text/html", httpClient, Duration.ofSeconds(90));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the list of members.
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
                if (row.size() < 5) {
                    continue;
                }
                Matcher n = NAME.matcher(row.get(2));
                Matcher seat = SEAT.matcher(HtmlTables.text(row.get(4)));
                if (!n.find() || !seat.matches() || !seen.add(seat.group(1))) {
                    continue;
                }
                String name = HtmlTables.text(n.group(1));
                String title = null;
                Matcher t = TITLE.matcher(name);
                if (t.matches()) {
                    title = t.group(1).strip();
                    name = t.group(2).strip();
                }
                if (name.isEmpty()) {
                    continue;
                }
                String constituency = seat.group(2);
                String party = HtmlTables.text(row.get(3));
                String role =
                        constituency.startsWith("Women Seat")
                                ? "Member of the Parliament of Bangladesh, seat "
                                        + seat.group(1)
                                        + " reserved for women ("
                                        + constituency
                                        + ")"
                                : "Member of the Parliament of Bangladesh for "
                                        + constituency
                                        + " (seat "
                                        + seat.group(1)
                                        + ")";
                if (!party.isEmpty()) {
                    role = role + "; " + party;
                }
                entities.add(
                        new SanctionedEntity(
                                "bd-mp-" + seat.group(1),
                                EntityType.INDIVIDUAL,
                                ListSource.BD_PARLIAMENT,
                                new NameInfo(
                                        name,
                                        null,
                                        null,
                                        null,
                                        title,
                                        NameType.PRIMARY,
                                        NameStrength.STRONG,
                                        ScriptType.LATIN),
                                List.of(),
                                List.of(),
                                List.of(),
                                List.of("BD"),
                                List.of(),
                                List.of(),
                                List.of(),
                                role,
                                List.of(
                                        new SanctionsProgram(
                                                "BD-JS",
                                                "Member of the Parliament of Bangladesh (Jatiya"
                                                        + " Sangsad)",
                                                ListSource.BD_PARLIAMENT)),
                                null,
                                Instant.now(),
                                Set.of(RiskTopic.PEP),
                                List.of()));
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Bangladesh Parliament list had no members; the page changed",
                    ListSource.BD_PARLIAMENT);
        }
        return entities;
    }
}
