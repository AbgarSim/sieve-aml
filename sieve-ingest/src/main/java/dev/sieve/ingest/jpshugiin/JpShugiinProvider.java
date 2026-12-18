package dev.sieve.ingest.jpshugiin;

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
 * Fetches the members of Japan's House of Representatives from the House's English member list, as
 * politically exposed persons.
 *
 * <p>The list is split into one page per initial ({@code mem_a.htm}, {@code mem_b.htm}, ...); the
 * provider reads the first page, then every page it links to. Each row gives the name (family name
 * in capitals first), party and electoral district or bloc. Ids are {@code jp-hr-} plus the
 * member's English profile page id. Tagged {@link RiskTopic#PEP}, so the public site does not
 * publish these records.
 *
 * @see <a href="https://www.shugiin.go.jp/internet/index.nsf/html/index_e.htm">House of
 *     Representatives, Japan</a>
 */
public final class JpShugiinProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.shugiin.go.jp/internet/itdb_english.nsf/html/statics/member/mem_a.htm";
    private static final Pattern PAGE = Pattern.compile("href=\"(mem_[a-z]\\.htm)\"");
    private static final Pattern ROW =
            Pattern.compile(
                    "<tr><td><a href='[^']*/member/(\\w+)\\.htm'>([^<]+)(?:</a>)?</td>"
                            + "<td>([^<]*)</td><td>([^<]*)</td></tr>");

    private volatile List<String> otherPages = List.of();

    /** Creates a provider that reads the House's English member list. */
    public JpShugiinProvider() {
        super(ListSource.JP_SHUGIIN, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the first page of the member list
     * @param httpClient the HTTP client to use
     */
    public JpShugiinProvider(URI uri, HttpClient httpClient) {
        super(ListSource.JP_SHUGIIN, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        String first = get(client, sourceUri());
        Set<String> names = new LinkedHashSet<>();
        Matcher m = PAGE.matcher(first);
        while (m.find()) {
            names.add(m.group(1));
        }
        names.remove(sourceUri().getPath().substring(sourceUri().getPath().lastIndexOf('/') + 1));
        List<String> pages = new ArrayList<>();
        for (String name : names) {
            pages.add(get(client, sourceUri().resolve(name)));
        }
        log.info("House of Representatives pages fetched [pages={}]", pages.size() + 1);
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
                    "Member list page failed [uri=" + uri + ", status=" + r.statusCode() + "]");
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
                String id = m.group(1);
                String name = clean(m.group(2));
                if (name.isEmpty() || name.startsWith("●") || !seen.add(id)) {
                    continue;
                }
                StringBuilder role =
                        new StringBuilder("Member of the House of Representatives of Japan");
                String district = clean(m.group(4));
                if (!district.isEmpty()) {
                    role.append(" for ").append(district);
                }
                String party = clean(m.group(3));
                if (!party.isEmpty()) {
                    role.append("; party: ").append(party);
                }
                entities.add(
                        new SanctionedEntity(
                                "jp-hr-" + id,
                                EntityType.INDIVIDUAL,
                                ListSource.JP_SHUGIIN,
                                name(name),
                                List.of(),
                                List.of(),
                                List.of(),
                                List.of("JP"),
                                List.of(),
                                List.of(),
                                List.of(),
                                role.toString(),
                                List.of(
                                        new SanctionsProgram(
                                                "JP-SHUGIIN",
                                                "Member of the House of Representatives of Japan",
                                                ListSource.JP_SHUGIIN)),
                                null,
                                Instant.now(),
                                Set.of(RiskTopic.PEP),
                                List.of()));
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "House of Representatives member list had no members; the page changed",
                    ListSource.JP_SHUGIIN);
        }
        return entities;
    }

    /** "ASO Taro": the leading words in capitals are the family name. */
    private static NameInfo name(String full) {
        String[] words = full.split(" ");
        int split = 0;
        while (split < words.length - 1
                && words[split].equals(words[split].toUpperCase(java.util.Locale.ROOT))
                && words[split].chars().anyMatch(Character::isLetter)) {
            split++;
        }
        String family = split == 0 ? null : String.join(" ", List.of(words).subList(0, split));
        String given =
                split == 0 ? null : String.join(" ", List.of(words).subList(split, words.length));
        return new NameInfo(
                full,
                given,
                family,
                null,
                null,
                NameType.PRIMARY,
                NameStrength.STRONG,
                ScriptType.LATIN);
    }

    private static String clean(String s) {
        return s.replace("&amp;", "&").replace("&nbsp;", " ").replaceAll("\\s+", " ").strip();
    }
}
