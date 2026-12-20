package dev.sieve.ingest.vuparl;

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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the members of the Parliament of Vanuatu, current and former, from the Parliament's page
 * of legislatures, as politically exposed persons.
 *
 * <p>The page has one section per legislature since 1980 ("1st Legislature" to the current one),
 * each with its start and end year, a "Current" or "Old" label and the list of its members as links
 * to member pages ({@code /members/<number>}). A member who sat in several legislatures has the
 * same number in each, so each number becomes one entity whose remarks list the legislatures and
 * say whether the member sits in the current one. The style "Hon." is removed from the name. Ids
 * are {@code vu-mp-} plus the member number. Tagged {@link RiskTopic#PEP}, so the public site does
 * not publish these records.
 *
 * @see <a href="https://parliament.gov.vu/legislatures">Parliament of Vanuatu, legislatures</a>
 */
public final class VuParliamentProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://parliament.gov.vu/legislatures";
    private static final Pattern ARTICLE =
            Pattern.compile(
                    "<article id=\"legislature-\\d+\"[^>]*>(.*?)</article>", Pattern.DOTALL);
    private static final Pattern LABEL = Pattern.compile("<p\\b[^>]*>(.*?)</p>", Pattern.DOTALL);
    private static final Pattern TITLE = Pattern.compile("<h2\\b[^>]*>(.*?)</h2>", Pattern.DOTALL);
    private static final Pattern YEAR = Pattern.compile("<dd\\b[^>]*>(.*?)</dd>", Pattern.DOTALL);
    private static final Pattern MEMBER =
            Pattern.compile("<a href=\"/members/(\\d+)\"[^>]*>(.*?)</a>", Pattern.DOTALL);
    private static final Pattern STYLE = Pattern.compile("^(?:Hon\\.?|Honourable)\\s+");

    /** Creates a provider that reads the Parliament's page of legislatures. */
    public VuParliamentProvider() {
        super(ListSource.VU_PARLIAMENT, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the page of legislatures
     * @param httpClient the HTTP client to use
     */
    public VuParliamentProvider(URI uri, HttpClient httpClient) {
        super(ListSource.VU_PARLIAMENT, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the legislature sections of the page.
     *
     * @param html the page
     * @return one entity per member number, in order of first appearance
     * @throws ListIngestionException if the page lists no members
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        Map<String, String> names = new LinkedHashMap<>();
        Map<String, List<String>> terms = new LinkedHashMap<>();
        Map<String, Boolean> current = new LinkedHashMap<>();
        Matcher article = ARTICLE.matcher(html);
        while (article.find()) {
            String body = article.group(1);
            Matcher label = LABEL.matcher(body);
            boolean isCurrent = label.find() && HtmlTables.text(label.group(1)).equals("Current");
            Matcher title = TITLE.matcher(body);
            String term = title.find() ? HtmlTables.text(title.group(1)) : "";
            Matcher year = YEAR.matcher(body);
            String from = year.find() ? HtmlTables.text(year.group(1)) : "";
            String to = year.find() ? HtmlTables.text(year.group(1)) : "";
            if (!from.isEmpty()) {
                term = term + " (" + from + (to.isEmpty() ? "" : "–" + to) + ")";
            }
            Matcher m = MEMBER.matcher(body);
            while (m.find()) {
                String name = STYLE.matcher(HtmlTables.text(m.group(2))).replaceAll("").strip();
                if (name.isEmpty()) {
                    continue;
                }
                names.putIfAbsent(m.group(1), name);
                terms.computeIfAbsent(m.group(1), k -> new ArrayList<>()).add(term);
                current.merge(m.group(1), isCurrent, Boolean::logicalOr);
            }
        }
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Map.Entry<String, String> e : names.entrySet()) {
            String id = e.getKey();
            String remarks =
                    "Member of the Parliament of Vanuatu; "
                            + String.join(", ", terms.get(id))
                            + (current.get(id) ? "; current member" : "; former member");
            entities.add(
                    new SanctionedEntity(
                            "vu-mp-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.VU_PARLIAMENT,
                            new NameInfo(
                                    e.getValue(),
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
                            List.of("VU"),
                            List.of(),
                            List.of(),
                            List.of(),
                            remarks,
                            List.of(
                                    new SanctionsProgram(
                                            "VU-PARLIAMENT",
                                            "Member of the Parliament of Vanuatu",
                                            ListSource.VU_PARLIAMENT)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Vanuatu Parliament page listed no members; the page changed",
                    ListSource.VU_PARLIAMENT);
        }
        return entities;
    }
}
