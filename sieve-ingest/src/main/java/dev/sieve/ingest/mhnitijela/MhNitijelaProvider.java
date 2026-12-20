package dev.sieve.ingest.mhnitijela;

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
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the members of the Nitijela, the parliament of the Republic of the Marshall Islands, from
 * the Nitijela's page of members, as politically exposed persons.
 *
 * <p>Each member is a heading such as "2. Speaker of the Nitijela - Honorable Brenson S. Wase",
 * with the office (President, Speaker, minister or Senator) before the dash, followed by a panel
 * that gives the constituency and, for some members, the date of birth. The styles "Honorable" and
 * "Her Excellency" go to the title. Other personal details in the panels are not read. Ids are
 * {@code mh-nitijela-} plus the name in lower case with hyphens. Tagged {@link RiskTopic#PEP}, so
 * the public site does not publish these records.
 *
 * @see <a href="https://www.rmiparliament.org/cms/members.html">Nitijela of the Republic of the
 *     Marshall Islands, members</a>
 */
public final class MhNitijelaProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.rmiparliament.org/cms/members.html";
    private static final Pattern HEADING =
            Pattern.compile(
                    "<h3 data-rlta-element=\"heading\">\\s*\\d+\\.\\s*(.*?)</h3>", Pattern.DOTALL);
    private static final Pattern STYLE =
            Pattern.compile(
                    "^((?:(?:Her|His) Excellency\\s+)?(?:(?:Honorable|Hon\\.?|Dr\\.?)\\s+)*)(.+)$");
    private static final Pattern CONSTITUENCY =
            Pattern.compile("CONSTITUENCY:\\s*(.+?)\\s*$", Pattern.MULTILINE);
    private static final Pattern BIRTH =
            Pattern.compile("Date of Birth:\\s*([A-Z][a-z]+ \\d{1,2}, \\d{4})");
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("MMMM d, uuuu", Locale.ENGLISH);

    /** Creates a provider that reads the page of members. */
    public MhNitijelaProvider() {
        super(ListSource.MH_NITIJELA, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the page of members
     * @param httpClient the HTTP client to use
     */
    public MhNitijelaProvider(URI uri, HttpClient httpClient) {
        super(ListSource.MH_NITIJELA, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the page of members.
     *
     * @param html the page
     * @return one entity per member
     * @throws ListIngestionException if the page lists no member
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher heading = HEADING.matcher(html);
        List<int[]> spans = new ArrayList<>();
        while (heading.find()) {
            spans.add(new int[] {heading.start(1), heading.end(1), heading.end()});
        }
        for (int i = 0; i < spans.size(); i++) {
            int[] span = spans.get(i);
            String text = HtmlTables.text(html.substring(span[0], span[1]));
            text = text.replace("|icon", "").strip();
            int dash = text.indexOf(" - ");
            if (dash < 0) {
                continue;
            }
            String office = text.substring(0, dash).strip();
            String name = text.substring(dash + 3).strip();
            String title = null;
            Matcher s = STYLE.matcher(name);
            if (s.matches() && !s.group(1).isBlank()) {
                title = s.group(1).strip();
                name = s.group(2).strip();
            }
            String id =
                    "mh-nitijela-"
                            + name.toLowerCase(Locale.ROOT)
                                    .replaceAll("[^a-z0-9]+", "-")
                                    .replaceAll("^-|-$", "");
            if (name.isEmpty() || !seen.add(id)) {
                continue;
            }
            int end = i + 1 < spans.size() ? spans.get(i + 1)[0] : html.length();
            String panel = String.join("\n", HtmlTables.lines(html.substring(span[2], end)));
            Matcher c = CONSTITUENCY.matcher(panel);
            String constituency = c.find() ? c.group(1).strip() : "";
            List<LocalDate> born = new ArrayList<>();
            Matcher b = BIRTH.matcher(panel.replaceAll("\\s+", " "));
            if (b.find()) {
                try {
                    born.add(LocalDate.parse(b.group(1), DATE));
                } catch (DateTimeParseException e) {
                    // a date the page mistyped is left out
                }
            }
            String role =
                    office.equals("Senator")
                            ? "Senator in the Nitijela of the Marshall Islands"
                            : office + ", member of the Nitijela of the Marshall Islands";
            if (!constituency.isEmpty()) {
                role = role + " for " + constituency;
            }
            entities.add(
                    new SanctionedEntity(
                            id,
                            EntityType.INDIVIDUAL,
                            ListSource.MH_NITIJELA,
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
                            List.of("MH"),
                            List.of(),
                            born,
                            List.of(),
                            role,
                            List.of(
                                    new SanctionsProgram(
                                            "MH-NITIJELA",
                                            "Member of the Nitijela of the Marshall Islands",
                                            ListSource.MH_NITIJELA)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Nitijela list of members had no members; the page changed",
                    ListSource.MH_NITIJELA);
        }
        return entities;
    }
}
