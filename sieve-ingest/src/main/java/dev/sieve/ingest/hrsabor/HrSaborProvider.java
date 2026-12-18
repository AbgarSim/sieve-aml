package dev.sieve.ingest.hrsabor;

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
 * Fetches the members of the current term of the Croatian Parliament (Hrvatski sabor) from the
 * Parliament's English member list, as politically exposed persons.
 *
 * <p>The list is paged ({@code ?page=0}, {@code ?page=1}, ...); the provider reads the first page,
 * then every page it links to. Each row gives the name (family name, comma, given name), party,
 * constituency, mandate status and term. Ids are {@code hr-mp-} plus the member's page slug. Tagged
 * {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://www.sabor.hr/en/mps">Croatian Parliament members</a>
 */
public final class HrSaborProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.sabor.hr/en/mps";
    private static final int MAX_PAGES = 20;
    private static final Pattern PAGE = Pattern.compile("href=\"\\?page=(\\d+)\"");
    private static final Pattern ROW =
            Pattern.compile(
                    "<a href=\"/en/members-parliament/([a-z0-9-]+)\">([^<]+)</a></td>"
                            + "<td[^>]*>\\s*(?:<a [^>]*>([^<]*)</a>)?\\s*</td>"
                            + "<td[^>]*>\\s*(?:<a [^>]*>([^<]*)</a>)?\\s*</td>"
                            + "<td[^>]*>([^<]*)</td><td[^>]*>([^<]*)</td>");

    private volatile List<String> otherPages = List.of();

    /** Creates a provider that reads the Parliament's English member list. */
    public HrSaborProvider() {
        super(ListSource.HR_SABOR, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the member list
     * @param httpClient the HTTP client to use
     */
    public HrSaborProvider(URI uri, HttpClient httpClient) {
        super(ListSource.HR_SABOR, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        String first = get(client, sourceUri());
        int last = 0;
        Matcher m = PAGE.matcher(first);
        while (m.find()) {
            last = Math.max(last, Integer.parseInt(m.group(1)));
        }
        List<String> pages = new ArrayList<>();
        for (int p = 1; p <= Math.min(last, MAX_PAGES); p++) {
            pages.add(get(client, URI.create(sourceUri() + "?page=" + p)));
        }
        log.info("Sabor member pages fetched [pages={}]", pages.size() + 1);
        otherPages = pages;
        return builder.uri(sourceUri()).GET().build();
    }

    private static String get(HttpClient client, URI uri) throws IOException, InterruptedException {
        HttpResponse<byte[]> r =
                client.send(
                        HttpRequest.newBuilder(uri)
                                .timeout(Duration.ofSeconds(60))
                                .header("User-Agent", "sieve-aml/1.0")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (r.statusCode() != 200) {
            throw new IOException(
                    "Sabor member page failed [uri=" + uri + ", status=" + r.statusCode() + "]");
        }
        return new String(r.body(), StandardCharsets.UTF_8);
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<String> pages = new ArrayList<>();
        pages.add(new String(body, StandardCharsets.UTF_8));
        pages.addAll(otherPages);
        return parse(pages);
    }

    /**
     * Builds the entities from the member list pages.
     *
     * @param pages the pages' HTML
     * @return one entity per member
     */
    static List<SanctionedEntity> parse(List<String> pages) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (String page : pages) {
            Matcher m = ROW.matcher(page);
            while (m.find()) {
                String slug = m.group(1);
                String listed = clean(m.group(2));
                if (listed.isEmpty() || !seen.add(slug)) {
                    continue;
                }
                int comma = listed.indexOf(',');
                String family = comma < 0 ? null : listed.substring(0, comma).strip();
                String given = comma < 0 ? null : listed.substring(comma + 1).strip();
                String full = comma < 0 ? listed : given + " " + family;
                StringBuilder role = new StringBuilder("Member of the Croatian Parliament");
                String term = clean(m.group(6));
                if (!term.isEmpty()) {
                    role.append(" (").append(term).append(')');
                }
                String constituency = clean(m.group(4));
                if (!constituency.isEmpty()) {
                    role.append(" for the ").append(constituency);
                }
                String party = clean(m.group(3));
                if (!party.isEmpty()) {
                    role.append("; party: ").append(party);
                }
                String status = clean(m.group(5));
                if (!status.isEmpty()) {
                    role.append("; mandate: ").append(status);
                }
                entities.add(
                        new SanctionedEntity(
                                "hr-mp-" + slug,
                                EntityType.INDIVIDUAL,
                                ListSource.HR_SABOR,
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
                                List.of("HR"),
                                List.of(),
                                List.of(),
                                List.of(),
                                role.toString(),
                                List.of(
                                        new SanctionsProgram(
                                                "HR-SABOR",
                                                "Member of the Croatian Parliament",
                                                ListSource.HR_SABOR)),
                                null,
                                Instant.now(),
                                Set.of(RiskTopic.PEP),
                                List.of()));
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Sabor member list had no members; the page changed", ListSource.HR_SABOR);
        }
        return entities;
    }

    private static String clean(String s) {
        return s == null
                ? ""
                : s.replace("&amp;", "&").replace("&nbsp;", " ").replaceAll("\\s+", " ").strip();
    }
}
