package dev.sieve.ingest.zmassembly;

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
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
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
 * Fetches the members of the National Assembly of Zambia as politically exposed persons, from the
 * Assembly's paged list of members of parliament.
 *
 * <p>The list shows 50 members a page, each a link to the member's page with the member's name;
 * this provider reads page after page until one has no member. A member the paging shows twice is
 * read once. The list carries no constituency, party or date of birth. Ids are {@code zm-na-} plus
 * the node number of the member's page. Tagged {@link RiskTopic#PEP}, so the public site does not
 * publish these records.
 *
 * @see <a href="https://www.parliament.gov.zm/members-of-parliament">National Assembly of Zambia:
 *     Members List</a>
 */
public final class ZmNationalAssemblyProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.parliament.gov.zm/members-of-parliament";
    private static final int MAX_PAGES = 20;
    private static final Pattern MEMBER =
            Pattern.compile(
                    "views-field-title\">\\s*<span class=\"field-content\">"
                            + "<a href=\"/node/(\\d+)\">([^<]*)</a>");
    private static final String ROLE = "Member of the National Assembly of Zambia";

    private volatile List<String> laterPages = List.of();

    /** Creates a provider that reads the Assembly's list of members. */
    public ZmNationalAssemblyProvider() {
        super(ListSource.ZM_NATIONAL_ASSEMBLY, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the first page of the list; {@code ?page=N} is added for the others
     * @param httpClient the HTTP client to use
     */
    public ZmNationalAssemblyProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.ZM_NATIONAL_ASSEMBLY,
                uri,
                "text/html",
                httpClient,
                Duration.ofSeconds(60));
    }

    /** The other pages are fetched before the first, so a retry starts the whole download again. */
    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        List<String> pages = new ArrayList<>();
        for (int page = 1; page < MAX_PAGES; page++) {
            HttpRequest request =
                    HttpRequest.newBuilder()
                            .uri(URI.create(sourceUri() + "?page=" + page))
                            .timeout(Duration.ofSeconds(60))
                            .header("Accept", "text/html")
                            .header("User-Agent", "sieve-aml/1.0")
                            .GET()
                            .build();
            HttpResponse<byte[]> response =
                    client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                throw new IOException(
                        "Zambia members page "
                                + page
                                + " download failed [status="
                                + response.statusCode()
                                + "]");
            }
            String html = new String(response.body(), StandardCharsets.UTF_8);
            if (!MEMBER.matcher(html).find()) {
                break;
            }
            pages.add(html);
        }
        laterPages = pages;
        return builder.GET().build();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<String> pages = new ArrayList<>();
        pages.add(new String(body, StandardCharsets.UTF_8));
        pages.addAll(laterPages);
        return parse(pages);
    }

    /**
     * Builds the entities from the pages of the list.
     *
     * @param pages the pages, in order
     * @return one entity per member
     * @throws ListIngestionException if no page holds a member
     */
    static List<SanctionedEntity> parse(List<String> pages) throws ListIngestionException {
        Instant now = Instant.now();
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (String html : pages) {
            Matcher m = MEMBER.matcher(html);
            while (m.find()) {
                String name = clean(m.group(2));
                if (name.isEmpty() || !seen.add(m.group(1))) {
                    continue;
                }
                entities.add(
                        new SanctionedEntity(
                                "zm-na-" + m.group(1),
                                EntityType.INDIVIDUAL,
                                ListSource.ZM_NATIONAL_ASSEMBLY,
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
                                List.of("ZM"),
                                List.of(),
                                List.of(),
                                List.of(),
                                ROLE,
                                List.of(
                                        new SanctionsProgram(
                                                "ZM-NATIONAL-ASSEMBLY",
                                                ROLE,
                                                ListSource.ZM_NATIONAL_ASSEMBLY)),
                                null,
                                now,
                                Set.of(RiskTopic.PEP),
                                List.of()));
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Zambia members list had no members; the page changed",
                    ListSource.ZM_NATIONAL_ASSEMBLY);
        }
        return entities;
    }

    private static String clean(String s) {
        return s.replace("&#039;", "'")
                .replace("&#39;", "'")
                .replace("&amp;", "&")
                .replace("&nbsp;", " ")
                .replaceAll("\\s+", " ")
                .strip();
    }
}
