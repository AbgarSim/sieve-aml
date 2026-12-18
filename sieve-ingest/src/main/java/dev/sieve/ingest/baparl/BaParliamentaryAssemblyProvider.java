package dev.sieve.ingest.baparl;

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
 * Fetches the members of the House of Representatives of the Parliamentary Assembly of Bosnia and
 * Herzegovina from the Assembly's representative list, as politically exposed persons.
 *
 * <p>The English list is paged, ten members a page ({@code ?page=2&lang=en}, ...); the provider
 * reads the first page, then every page up to the last one it links to. Each row gives the name as
 * "Family, Given", the caucus, the party or coalition the member was elected for, and the election
 * and electoral unit ("General elections 2026. - FBiH / Election Unit 5"). Detail pages are not
 * read. Ids are {@code ba-mp-} plus the member's id on the site. Tagged {@link RiskTopic#PEP}, so
 * the public site does not publish these records.
 *
 * @see <a href="https://www.parlament.ba/representative/list?lang=en">Representatives of the House
 *     of Representatives of the Parliamentary Assembly of BiH</a>
 */
public final class BaParliamentaryAssemblyProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.parlament.ba/representative/List?lang=en";
    private static final String ROLE =
            "Member of the House of Representatives of the Parliamentary Assembly of Bosnia and"
                    + " Herzegovina";
    private static final int MAX_PAGES = 20;
    private static final Pattern PAGE =
            Pattern.compile("/representative/List\\?page=(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern ROW = Pattern.compile("<tr[^>]*>(.*?)</tr>", Pattern.DOTALL);
    private static final Pattern CELL = Pattern.compile("<td[^>]*>(.*?)</td>", Pattern.DOTALL);
    private static final Pattern ID =
            Pattern.compile("href=\"/representative/detail/(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern ELECTION = Pattern.compile("^.*?\\d{4}\\.?\\s*-\\s*");

    private volatile List<String> otherPages = List.of();

    /** Creates a provider that reads the Assembly's representative list. */
    public BaParliamentaryAssemblyProvider() {
        super(ListSource.BA_PARLIAMENT, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the representative list
     * @param httpClient the HTTP client to use
     */
    public BaParliamentaryAssemblyProvider(URI uri, HttpClient httpClient) {
        super(ListSource.BA_PARLIAMENT, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        String first = get(client, sourceUri());
        int last = 1;
        Matcher m = PAGE.matcher(first);
        while (m.find()) {
            last = Math.max(last, Integer.parseInt(m.group(1)));
        }
        List<String> pages = new ArrayList<>();
        for (int p = 2; p <= Math.min(last, MAX_PAGES); p++) {
            pages.add(
                    get(
                            client,
                            sourceUri().resolve("/representative/List?page=" + p + "&lang=en")));
        }
        log.info(
                "Bosnia and Herzegovina representative pages fetched [pages={}]", pages.size() + 1);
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
                    "Bosnia and Herzegovina representative page failed [uri="
                            + uri
                            + ", status="
                            + r.statusCode()
                            + "]");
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
     * Builds the entities from the representative list pages.
     *
     * @param pages the pages' HTML
     * @return one entity per named member
     */
    static List<SanctionedEntity> parse(List<String> pages) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (String page : pages) {
            Matcher row = ROW.matcher(page);
            while (row.find()) {
                Matcher idMatch = ID.matcher(row.group(1));
                if (!idMatch.find()) {
                    continue;
                }
                String id = idMatch.group(1);
                List<String> cells = new ArrayList<>();
                Matcher c = CELL.matcher(row.group(1));
                while (c.find()) {
                    cells.add(text(c.group(1)));
                }
                if (cells.size() < 2 || cells.get(1).isEmpty() || !seen.add(id)) {
                    continue;
                }
                String[] name = splitName(cells.get(1));
                String caucus = cells.size() > 2 ? cells.get(2) : "";
                String party = cells.size() > 3 ? cells.get(3) : "";
                String unit =
                        cells.size() > 4 ? ELECTION.matcher(cells.get(4)).replaceFirst("") : "";
                StringBuilder remarks = new StringBuilder(ROLE);
                if (!caucus.isEmpty()) {
                    remarks.append("; caucus: ").append(caucus);
                }
                if (!party.isEmpty()) {
                    remarks.append("; party: ").append(party);
                }
                if (!unit.isEmpty()) {
                    remarks.append("; constituency: ").append(unit);
                }
                entities.add(
                        new SanctionedEntity(
                                "ba-mp-" + id,
                                EntityType.INDIVIDUAL,
                                ListSource.BA_PARLIAMENT,
                                new NameInfo(
                                        name[0],
                                        name[1],
                                        name[2],
                                        null,
                                        null,
                                        NameType.PRIMARY,
                                        NameStrength.STRONG,
                                        ScriptType.LATIN),
                                List.of(),
                                List.of(),
                                List.of(),
                                List.of("BA"),
                                List.of(),
                                List.of(),
                                List.of(),
                                remarks.toString(),
                                List.of(
                                        new SanctionsProgram(
                                                "BA-HOUSE-OF-REPRESENTATIVES",
                                                ROLE,
                                                ListSource.BA_PARLIAMENT)),
                                null,
                                Instant.now(),
                                Set.of(RiskTopic.PEP),
                                List.of()));
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Bosnia and Herzegovina representative list had no members; the page changed",
                    ListSource.BA_PARLIAMENT);
        }
        return entities;
    }

    /**
     * Splits a "Family, Given" name.
     *
     * @param listed the name as on the page
     * @return full name, given name (or null), family name (or null)
     */
    static String[] splitName(String listed) {
        String[] parts = listed.split("\\s*,\\s*");
        if (parts.length == 2 && !parts[0].isEmpty() && !parts[1].isEmpty()) {
            return new String[] {parts[1] + " " + parts[0], parts[1], parts[0]};
        }
        return new String[] {listed.replace(",", " ").replaceAll("\\s+", " ").strip(), null, null};
    }

    private static String text(String html) {
        return html.replaceAll("<[^>]+>", " ")
                .replace("&amp;", "&")
                .replace("&#39;", "'")
                .replace("&quot;", "\"")
                .replace("&nbsp;", " ")
                .replaceAll("\\s+", " ")
                .strip();
    }
}
