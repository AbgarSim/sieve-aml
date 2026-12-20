package dev.sieve.ingest.casenate;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityLink;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.LinkKind;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.DebarmentNames;
import dev.sieve.ingest.HtmlTables;
import dev.sieve.ingest.HttpClientFactory;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the sitting members of the Senate of Canada from the Senate's list of current senators,
 * as politically exposed persons.
 *
 * <p>The senators page loads its "List" view from {@code
 * /umbraco/surface/SenatorsAjax/GetSenators?displayFor=senatorslist}, an HTML table with one row
 * per senator: name (family name first) with a link to the senator's page, affiliation code,
 * province or territory, date of nomination, date of retirement and the Prime Minister on whose
 * advice the senator was appointed, plus a filter that names each affiliation code and marks each
 * senator's gender. Ids are {@code ca-sen-} plus the slug of the senator's page. Tagged {@link
 * RiskTopic#PEP}, so the public site does not publish these records.
 *
 * <p>The site refuses GitHub's cloud runners, so this list is fetched by the Blocked sources
 * workflow on the project's own runner.
 *
 * @see <a href="https://sencanada.ca/en/senators/">Senate of Canada: Senators</a>
 */
public final class CaSenateProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://sencanada.ca/umbraco/surface/SenatorsAjax/GetSenators?displayFor=senatorslist&Lang=en";
    private static final String SITE = "https://sencanada.ca";

    private static final Pattern AFFILIATION =
            Pattern.compile("<option value=\"aff-(.+?)-\">([^<]*)</option>");
    private static final Pattern ROW =
            Pattern.compile("<tr\\b[^>]*>(.*?)</tr>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern CELL =
            Pattern.compile("<td\\b([^>]*)>(.*?)</td>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern LINK = Pattern.compile("href=\"(/en/senators/([^/\"]+)/?)\"");
    private static final Pattern GENDER = Pattern.compile("data-search=\"gender-(\\w+)\"");
    private static final SanctionsProgram PROGRAM =
            new SanctionsProgram(
                    "CA-SENATE", "Member of the Senate of Canada", ListSource.CA_SENATE);

    /** Creates a provider that reads the Senate's list of current senators. */
    public CaSenateProvider() {
        this(URI.create(DEFAULT_URL), null);
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the list of senators
     * @param httpClient the HTTP client to use, or {@code null} for the default
     */
    public CaSenateProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.CA_SENATE,
                uri,
                "text/html",
                httpClient == null
                        ? HttpClientFactory.createTrustAllClient(Duration.ofSeconds(30))
                        : httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        String html = new String(body, StandardCharsets.UTF_8);
        Map<String, String> affiliations = new HashMap<>();
        Matcher a = AFFILIATION.matcher(html);
        while (a.find()) {
            affiliations.put(a.group(1), HtmlTables.text(a.group(2)));
        }
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher row = ROW.matcher(html);
        while (row.find()) {
            List<String[]> cells = new ArrayList<>();
            Matcher c = CELL.matcher(row.group(1));
            while (c.find()) {
                cells.add(new String[] {c.group(1), c.group(2)});
            }
            if (cells.size() < 6) {
                continue;
            }
            Matcher link = LINK.matcher(cells.get(0)[1]);
            String listed = HtmlTables.text(cells.get(0)[1]);
            if (!link.find() || listed.isEmpty() || !seen.add(link.group(2))) {
                continue;
            }
            Matcher gender = GENDER.matcher(cells.get(3)[0]);
            entities.add(
                    entity(
                            link.group(2),
                            listed,
                            SITE + link.group(1),
                            role(cells, affiliations),
                            gender.find() ? gender.group(1) : null));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Senate list has no senators; the page changed", ListSource.CA_SENATE);
        }
        return entities;
    }

    private static String role(List<String[]> cells, Map<String, String> affiliations) {
        StringBuilder role = new StringBuilder("Senator (Canada)");
        String code = HtmlTables.text(cells.get(1)[1]);
        if (!code.isEmpty()) {
            String name = affiliations.get(code);
            role.append("; affiliation: ")
                    .append(name == null || name.equals(code) ? code : name + " (" + code + ")");
        }
        String province = HtmlTables.text(cells.get(2)[1]);
        if (!province.isEmpty()) {
            role.append("; province or territory: ").append(province);
        }
        String nominated = HtmlTables.text(cells.get(3)[1]);
        String advice = HtmlTables.text(cells.get(5)[1]);
        if (!nominated.isEmpty()) {
            role.append("; appointed ").append(nominated);
            if (!advice.isEmpty()) {
                role.append(" on the advice of ").append(advice);
            }
        }
        String retirement = HtmlTables.text(cells.get(4)[1]);
        if (!retirement.isEmpty()) {
            role.append("; retirement date ").append(retirement);
        }
        return role.toString();
    }

    private static SanctionedEntity entity(
            String slug, String listed, String page, String role, String gender) {
        int comma = listed.indexOf(',');
        String family = comma > 0 ? listed.substring(0, comma).strip() : null;
        String given = comma > 0 ? listed.substring(comma + 1).strip() : null;
        String full = family != null && !given.isEmpty() ? given + " " + family : listed;
        SanctionedEntity entity =
                new SanctionedEntity(
                                "ca-sen-" + slug,
                                EntityType.INDIVIDUAL,
                                ListSource.CA_SENATE,
                                new NameInfo(
                                        full,
                                        given == null || given.isEmpty() ? null : given,
                                        family,
                                        null,
                                        null,
                                        NameType.PRIMARY,
                                        NameStrength.STRONG,
                                        DebarmentNames.script(full)),
                                List.of(),
                                List.of(),
                                List.of(),
                                List.of("CA"),
                                List.of(),
                                List.of(),
                                List.of(),
                                role,
                                List.of(PROGRAM),
                                null,
                                Instant.now(),
                                Set.of(RiskTopic.PEP),
                                List.of())
                        .withLinks(List.of(new EntityLink(page, full, LinkKind.SOURCE_PAGE, null)));
        if ("man".equals(gender)) {
            return entity.withGender(Gender.MALE);
        }
        if ("woman".equals(gender)) {
            return entity.withGender(Gender.FEMALE);
        }
        return entity;
    }
}
