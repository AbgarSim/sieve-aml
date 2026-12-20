package dev.sieve.ingest.pkna;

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
 * Fetches the members of the National Assembly of Pakistan from the Assembly's list of all members,
 * as politically exposed persons.
 *
 * <p>The page has three tables: members elected for general seats, grouped by province, with the
 * constituency number and name; members on the seats reserved for women; and members on the seats
 * reserved for non-Muslims. Each row gives the name, linked to the member's profile, and the party.
 * A leading Mr., Ms., Mrs., Dr. or Engr. goes to the title. Addresses, telephone numbers and photos
 * are not read. Ids are {@code pk-na-} plus the profile's {@code uid}. Tagged {@link
 * RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://www.na.gov.pk/en/all-members.php">National Assembly of Pakistan, all
 *     members</a>
 */
public final class PkNationalAssemblyProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.na.gov.pk/en/all-members.php";
    private static final Pattern PART =
            Pattern.compile("<h1>(.*?)</h1>|<tr>((?:(?!<tr).)*?)</tr>", Pattern.DOTALL);
    private static final Pattern PROVINCE =
            Pattern.compile("id=\"taged\">(.*?)</td>", Pattern.DOTALL);
    private static final Pattern CELL = Pattern.compile("<td[^>]*>(.*?)</td>", Pattern.DOTALL);
    private static final Pattern LINK =
            Pattern.compile("<a href=\"profile\\.php\\?uid=(\\d+)\">(.*?)</a>", Pattern.DOTALL);
    private static final Pattern TITLE =
            Pattern.compile("^((?:(?:Mr|Ms|Mrs|Miss|Dr|Engr)\\.?\\s+)+)(.+)$");
    private static final Pattern COUNT = Pattern.compile("\\s*\\(\\s*\\d+\\s*\\)\\s*$");

    /** Creates a provider that reads the list of all members. */
    public PkNationalAssemblyProvider() {
        super(ListSource.PK_NATIONAL_ASSEMBLY, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the list of all members
     * @param httpClient the HTTP client to use
     */
    public PkNationalAssemblyProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.PK_NATIONAL_ASSEMBLY,
                uri,
                "text/html",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the list of all members.
     *
     * @param html the page
     * @return one entity per member
     * @throws ListIngestionException if the page lists no member
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        String section = "";
        String province = "";
        Matcher part = PART.matcher(html);
        while (part.find()) {
            if (part.group(1) != null) {
                section = HtmlTables.text(part.group(1)).toLowerCase(Locale.ROOT);
                province = "";
                continue;
            }
            Matcher p = PROVINCE.matcher(part.group(2));
            if (p.find()) {
                province = COUNT.matcher(HtmlTables.text(p.group(1))).replaceAll("");
                continue;
            }
            List<String> cells = new ArrayList<>();
            Matcher cell = CELL.matcher(part.group(2));
            while (cell.find()) {
                cells.add(cell.group(1));
            }
            if (cells.size() < 3) {
                continue;
            }
            Matcher link = LINK.matcher(cells.get(1));
            if (!link.find() || !seen.add(link.group(1))) {
                continue;
            }
            String name = HtmlTables.text(link.group(2));
            String title = null;
            Matcher t = TITLE.matcher(name);
            if (t.matches()) {
                title = t.group(1).strip();
                name = t.group(2).strip();
            }
            if (name.isEmpty()) {
                continue;
            }
            String party = HtmlTables.text(cells.get(2));
            StringBuilder role = new StringBuilder("Member of the National Assembly of Pakistan");
            if (section.contains("women")) {
                role.append(", seat reserved for women");
            } else if (section.contains("non-muslim")) {
                role.append(", seat reserved for non-Muslims");
            } else {
                List<String> seat = HtmlTables.lines(cells.get(0));
                if (!seat.isEmpty()) {
                    role.append(" for ").append(seat.get(0));
                    if (seat.size() > 1) {
                        role.append(" (")
                                .append(String.join(" ", seat.subList(1, seat.size())))
                                .append(')');
                    }
                }
            }
            if (!province.isEmpty()) {
                role.append(", ").append(province);
            }
            if (!party.isEmpty()) {
                role.append("; ").append(party);
            }
            entities.add(
                    new SanctionedEntity(
                            "pk-na-" + link.group(1),
                            EntityType.INDIVIDUAL,
                            ListSource.PK_NATIONAL_ASSEMBLY,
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
                            List.of("PK"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "PK-NA",
                                            "Member of the National Assembly of Pakistan",
                                            ListSource.PK_NATIONAL_ASSEMBLY)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "National Assembly of Pakistan list had no members; the page changed",
                    ListSource.PK_NATIONAL_ASSEMBLY);
        }
        return entities;
    }
}
