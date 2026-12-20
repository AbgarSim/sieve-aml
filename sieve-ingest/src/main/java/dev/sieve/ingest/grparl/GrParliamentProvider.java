package dev.sieve.ingest.grparl;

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
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the sitting members of the Hellenic Parliament from the Parliament's English list of MP
 * CVs, as politically exposed persons.
 *
 * <p>The list is paged ({@code ?pageNo=1}, {@code ?pageNo=2}, ...) ten members a page; the provider
 * reads the first page, then every page up to the last one it links to. Each row gives the party,
 * the name (family name, father's name, given name and any name in common use) and the
 * constituency. The list publishes no date of birth. Ids are {@code gr-mp-} plus the Parliament's
 * MP id. Tagged {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://www.hellenicparliament.gr/en/Vouleftes/Viografika-Stoicheia/">Hellenic
 *     Parliament, MPs' CVs</a>
 */
public final class GrParliamentProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.hellenicparliament.gr/en/Vouleftes/Viografika-Stoicheia/";
    private static final int MAX_PAGES = 60;
    private static final Pattern PAGE = Pattern.compile("\\?pageNo=(\\d+)\"");
    private static final Pattern ROW =
            Pattern.compile("<tr class=\"(?:odd|even)\">(.*?)</tr>", Pattern.DOTALL);
    private static final Pattern PARTY = Pattern.compile("_lnkParty\" title=\"([^\"]*)\"");
    private static final Pattern MEMBER =
            Pattern.compile(
                    "\\?MPId=([0-9a-fA-F-]+)\">([^<]+)</a></td>\\s*<td>([^<]*)</td>",
                    Pattern.DOTALL);

    private volatile List<String> otherPages = List.of();

    /** Creates a provider that reads the Parliament's English list of MP CVs. */
    public GrParliamentProvider() {
        super(ListSource.GR_PARLIAMENT, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the first page of the list
     * @param httpClient the HTTP client to use
     */
    public GrParliamentProvider(URI uri, HttpClient httpClient) {
        super(ListSource.GR_PARLIAMENT, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        String first = get(client, sourceUri());
        int last = lastPage(first);
        List<String> pages = new ArrayList<>();
        for (int p = 2; p <= Math.min(last, MAX_PAGES); p++) {
            pages.add(get(client, URI.create(sourceUri() + "?pageNo=" + p)));
        }
        log.info("Hellenic Parliament MP pages fetched [pages={}]", pages.size() + 1);
        otherPages = pages;
        return builder.uri(sourceUri()).GET().build();
    }

    /**
     * Returns the highest page number a page links to.
     *
     * @param html a page of the list
     * @return the last page number, or 1 if the page links no other page
     */
    static int lastPage(String html) {
        int last = 1;
        Matcher m = PAGE.matcher(html);
        while (m.find()) {
            last = Math.max(last, Integer.parseInt(m.group(1)));
        }
        return last;
    }

    private static String get(HttpClient client, URI uri) throws IOException, InterruptedException {
        HttpResponse<byte[]> r =
                client.send(
                        HttpRequest.newBuilder(uri)
                                .timeout(Duration.ofSeconds(60))
                                .header("Accept", "text/html")
                                .header("User-Agent", "sieve-aml/1.0")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (r.statusCode() != 200) {
            throw new IOException(
                    "Hellenic Parliament MP page failed [uri="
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
     * Builds the entities from the pages of the list.
     *
     * @param pages the pages' HTML
     * @return one entity per MP
     */
    static List<SanctionedEntity> parse(List<String> pages) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (String page : pages) {
            Matcher row = ROW.matcher(page);
            while (row.find()) {
                Matcher m = MEMBER.matcher(row.group(1));
                if (!m.find()) {
                    continue;
                }
                String id = m.group(1).toLowerCase(Locale.ROOT);
                String listed = clean(m.group(2));
                if (listed.isEmpty() || !seen.add(id)) {
                    continue;
                }
                String[] words = listed.split(" ");
                String family = null;
                String father = null;
                String given = null;
                String full = listed;
                if (words.length >= 3) {
                    family = words[0];
                    father = words[1];
                    given = String.join(" ", List.of(words).subList(2, words.length));
                    full = given + " " + family;
                }
                StringBuilder role = new StringBuilder("Member of the Hellenic Parliament");
                String constituency = clean(m.group(3));
                if (!constituency.isEmpty()) {
                    role.append(" for ").append(constituency);
                }
                Matcher party = PARTY.matcher(row.group(1));
                if (party.find() && !clean(party.group(1)).isEmpty()) {
                    role.append("; party: ").append(clean(party.group(1)));
                }
                entities.add(
                        new SanctionedEntity(
                                "gr-mp-" + id,
                                EntityType.INDIVIDUAL,
                                ListSource.GR_PARLIAMENT,
                                new NameInfo(
                                        full,
                                        given,
                                        family,
                                        father,
                                        null,
                                        NameType.PRIMARY,
                                        NameStrength.STRONG,
                                        ScriptType.LATIN),
                                List.of(),
                                List.of(),
                                List.of(),
                                List.of("GR"),
                                List.of(),
                                List.of(),
                                List.of(),
                                role.toString(),
                                List.of(
                                        new SanctionsProgram(
                                                "GR-PARLIAMENT",
                                                "Member of the Hellenic Parliament",
                                                ListSource.GR_PARLIAMENT)),
                                null,
                                Instant.now(),
                                Set.of(RiskTopic.PEP),
                                List.of()));
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Hellenic Parliament MP list had no members; the page changed",
                    ListSource.GR_PARLIAMENT);
        }
        return entities;
    }

    private static String clean(String s) {
        return s.replace("&nbsp;", " ")
                .replace("&#39;", "'")
                .replace("&quot;", "\"")
                .replace("&amp;", "&")
                .replaceAll("\\s+", " ")
                .strip();
    }
}
