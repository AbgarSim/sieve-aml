package dev.sieve.ingest.sgparl;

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
 * Fetches the Members of the Parliament of Singapore from the Parliament's list of current MPs, as
 * politically exposed persons.
 *
 * <p>Each entry of the list gives the MP's title and name, the link to the MP's page and the
 * constituency, or "Nominated Member of Parliament" or "Non-Constituency Member of Parliament".
 * Names are kept whole: the list does not mark the family name, and Chinese, Malay and Indian names
 * order it differently. Photos are not read and the list publishes no date of birth. Ids are {@code
 * sg-mp-} plus the slug of the MP's page. Tagged {@link RiskTopic#PEP}, so the public site does not
 * publish these records.
 *
 * @see <a href="https://www.parliament.gov.sg/mps/list-of-current-mps">Parliament of Singapore,
 *     list of current MPs</a>
 */
public final class SgParliamentProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.parliament.gov.sg/mps/list-of-current-mps";
    private static final Pattern ITEM =
            Pattern.compile("<div class=\"row list-of-mps-wrap\">(.*?)</li>", Pattern.DOTALL);
    private static final Pattern LINK =
            Pattern.compile(
                    "<a href=\"[^\"]*/mp/details/([a-z0-9-]+)\"[^>]*>(.*?)</a>", Pattern.DOTALL);
    private static final Pattern NAME =
            Pattern.compile("<div class=\"name mp-last-name\">(.*?)</div>", Pattern.DOTALL);
    private static final Pattern CONSTITUENCY =
            Pattern.compile(
                    "<div class=\"[^\"]*\\bconstituency\\b[^\"]*\">(.*?)</div>", Pattern.DOTALL);
    private static final Pattern COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);

    /** Creates a provider that reads the list of current MPs. */
    public SgParliamentProvider() {
        super(ListSource.SG_PARLIAMENT, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the list of current MPs
     * @param httpClient the HTTP client to use
     */
    public SgParliamentProvider(URI uri, HttpClient httpClient) {
        super(ListSource.SG_PARLIAMENT, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the list of current MPs.
     *
     * @param html the page
     * @return one entity per MP
     * @throws ListIngestionException if the page lists no MP
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher item = ITEM.matcher(COMMENT.matcher(html).replaceAll(""));
        while (item.find()) {
            Matcher link = LINK.matcher(item.group(1));
            if (!link.find() || !seen.add(link.group(1))) {
                continue;
            }
            String shown = HtmlTables.text(link.group(2));
            Matcher n = NAME.matcher(item.group(1));
            String name = n.find() ? HtmlTables.text(n.group(1)) : shown;
            if (name.isEmpty()) {
                continue;
            }
            String title =
                    shown.endsWith(" " + name)
                            ? shown.substring(0, shown.length() - name.length()).strip()
                            : null;
            Matcher c = CONSTITUENCY.matcher(item.group(1));
            String constituency = c.find() ? HtmlTables.text(c.group(1)) : "";
            String role;
            if (constituency.endsWith("Member of Parliament")) {
                role = constituency + " of Singapore";
            } else if (constituency.isEmpty()) {
                role = "Member of the Parliament of Singapore";
            } else {
                role = "Member of the Parliament of Singapore for " + constituency;
            }
            entities.add(
                    new SanctionedEntity(
                            "sg-mp-" + link.group(1),
                            EntityType.INDIVIDUAL,
                            ListSource.SG_PARLIAMENT,
                            new NameInfo(
                                    name,
                                    null,
                                    null,
                                    null,
                                    title == null || title.isEmpty() ? null : title,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of("SG"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role,
                            List.of(
                                    new SanctionsProgram(
                                            "SG-PARLIAMENT",
                                            "Member of the Parliament of Singapore",
                                            ListSource.SG_PARLIAMENT)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Singapore list of current MPs had no members; the page changed",
                    ListSource.SG_PARLIAMENT);
        }
        return entities;
    }
}
