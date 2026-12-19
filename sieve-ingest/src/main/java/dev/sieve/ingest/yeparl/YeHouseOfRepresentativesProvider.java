package dev.sieve.ingest.yeparl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityImage;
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
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the members of Yemen's House of Representatives (مجلس النواب) from the member posts on
 * the House's website, as politically exposed persons.
 *
 * <p>The site is a WordPress site; each member has a post in category 468 whose body is a table
 * with the member's name, political bloc, electoral constituency, governorate, committee and role
 * in it, and a photo. The provider reads the posts through the WordPress REST API, 100 a page
 * ({@code &page=2}, {@code &page=3}, ... until a page comes back short or the API answers that the
 * page is past the end). Posts in the category that have no member table, such as news items, are
 * skipped. The name in the table is the primary name; a different post title (often a shorter form)
 * is kept as an alias. Ids are {@code ye-mp-} plus the WordPress post id. Tagged {@link
 * RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://parliament-ye.com/">House of Representatives of Yemen</a>
 */
public final class YeHouseOfRepresentativesProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://parliament-ye.com/index.php/wp-json/wp/v2/posts?categories=468&per_page=100";
    private static final int PAGE_SIZE = 100;
    private static final int MAX_PAGES = 20;
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern ROW =
            Pattern.compile("<tr>\\s*<td>(.*?)</td>\\s*<td>(.*?)</td>\\s*</tr>", Pattern.DOTALL);
    private static final Pattern IMAGE = Pattern.compile("<img[^>]*\\ssrc=\"(https://[^\"]+)\"");
    private static final Pattern ENTITY = Pattern.compile("&#(\\d+);");
    private static final String NAME = "إسم العضو";

    private volatile List<JsonNode> otherPages = List.of();

    /** Creates a provider that reads the House's member posts. */
    public YeHouseOfRepresentativesProvider() {
        super(ListSource.YE_HOUSE_OF_REPRESENTATIVES, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the first page of member posts
     * @param httpClient the HTTP client to use
     */
    public YeHouseOfRepresentativesProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.YE_HOUSE_OF_REPRESENTATIVES,
                uri,
                "application/json",
                httpClient,
                Duration.ofSeconds(90));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        List<JsonNode> pages = new ArrayList<>();
        JsonNode first = get(client, sourceUri());
        int size = first == null ? 0 : first.size();
        for (int p = 2; size >= PAGE_SIZE && p <= MAX_PAGES; p++) {
            JsonNode page = get(client, URI.create(sourceUri() + "&page=" + p));
            if (page == null || !page.isArray()) {
                break;
            }
            pages.add(page);
            size = page.size();
        }
        log.info("Yemen House of Representatives pages fetched [pages={}]", pages.size() + 1);
        otherPages = pages;
        return builder.uri(sourceUri()).GET().build();
    }

    private static JsonNode get(HttpClient client, URI uri)
            throws IOException, InterruptedException {
        HttpResponse<byte[]> r =
                client.send(
                        HttpRequest.newBuilder(uri)
                                .timeout(Duration.ofSeconds(90))
                                .header("User-Agent", "sieve-aml/1.0")
                                .header("Accept", "application/json")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (r.statusCode() == 400) {
            return null;
        }
        if (r.statusCode() != 200) {
            throw new IOException(
                    "Yemen member posts failed [uri=" + uri + ", status=" + r.statusCode() + "]");
        }
        return MAPPER.readTree(r.body());
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<JsonNode> pages = new ArrayList<>();
        try {
            pages.add(MAPPER.readTree(body));
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Yemen House of Representatives JSON: " + e.getMessage(),
                    ListSource.YE_HOUSE_OF_REPRESENTATIVES,
                    e);
        }
        pages.addAll(otherPages);
        return parse(pages);
    }

    /**
     * Builds the entities from the pages of member posts.
     *
     * @param pages the API answers, each an array of posts
     * @return one entity per member post
     */
    static List<SanctionedEntity> parse(List<JsonNode> pages) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode page : pages) {
            for (JsonNode post : page) {
                String id = post.path("id").asText("");
                String content = post.path("content").path("rendered").asText("");
                Map<String, String> fields = fields(content);
                String name = fields.get(NAME);
                if (id.isEmpty() || name == null || name.isEmpty() || !seen.add(id)) {
                    continue;
                }
                entities.add(entity(id, name, post, fields, content));
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Yemen House of Representatives answered no member posts; the site changed",
                    ListSource.YE_HOUSE_OF_REPRESENTATIVES);
        }
        return entities;
    }

    private static SanctionedEntity entity(
            String id, String name, JsonNode post, Map<String, String> fields, String content) {
        List<NameInfo> aliases = new ArrayList<>();
        String title = clean(post.path("title").path("rendered").asText(""));
        if (!title.isEmpty() && !title.equals(name)) {
            aliases.add(
                    new NameInfo(
                            title,
                            null,
                            null,
                            null,
                            null,
                            NameType.AKA,
                            NameStrength.STRONG,
                            ScriptType.ARABIC));
        }
        StringBuilder role = new StringBuilder("Member of the House of Representatives of Yemen");
        append(role, "constituency", fields.get("الدائرة الإنتخابية"));
        append(role, "governorate", fields.get("المحافظة"));
        append(role, "political bloc", fields.get("الكتلة السياسية"));
        String committee = fields.get("اللجنة المشارك فيها");
        String committeeRole = fields.get("الصفة في اللجنة");
        if (committee != null
                && !committee.isEmpty()
                && committeeRole != null
                && !committeeRole.isEmpty()) {
            committee = committee + " (" + committeeRole + ")";
        }
        append(role, "committee", committee);
        SanctionedEntity entity =
                new SanctionedEntity(
                        "ye-mp-" + id,
                        EntityType.INDIVIDUAL,
                        ListSource.YE_HOUSE_OF_REPRESENTATIVES,
                        new NameInfo(
                                name,
                                null,
                                null,
                                null,
                                null,
                                NameType.PRIMARY,
                                NameStrength.STRONG,
                                ScriptType.ARABIC),
                        aliases,
                        List.of(),
                        List.of(),
                        List.of("YE"),
                        List.of(),
                        List.of(),
                        List.of(),
                        role.toString(),
                        List.of(
                                new SanctionsProgram(
                                        "YE-HOUSE-OF-REPRESENTATIVES",
                                        "Member of the House of Representatives of Yemen",
                                        ListSource.YE_HOUSE_OF_REPRESENTATIVES)),
                        null,
                        Instant.now(),
                        Set.of(RiskTopic.PEP),
                        List.of());
        Matcher image = IMAGE.matcher(content);
        if (image.find()) {
            String link = post.path("link").asText("");
            entity =
                    entity.withImages(
                            List.of(
                                    new EntityImage(
                                            image.group(1),
                                            null,
                                            link.startsWith("https://") ? link : null,
                                            "House of Representatives of Yemen",
                                            null)));
        }
        return entity;
    }

    private static void append(StringBuilder role, String label, String value) {
        if (value != null && !value.isEmpty()) {
            role.append("; ").append(label).append(": ").append(value);
        }
    }

    private static Map<String, String> fields(String content) {
        Map<String, String> fields = new LinkedHashMap<>();
        Matcher row = ROW.matcher(content);
        while (row.find()) {
            String label = clean(row.group(1));
            if (label.endsWith(":")) {
                label = label.substring(0, label.length() - 1).strip();
            }
            fields.putIfAbsent(label, clean(row.group(2)));
        }
        return fields;
    }

    /** Removes tags, decodes the entities WordPress writes, drops tatweel and folds spaces. */
    static String clean(String html) {
        String s = html.replaceAll("<[^>]+>", " ");
        Matcher m = ENTITY.matcher(s);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            int cp = Integer.parseInt(m.group(1));
            m.appendReplacement(
                    out,
                    Matcher.quoteReplacement(
                            Character.isValidCodePoint(cp) ? Character.toString(cp) : " "));
        }
        m.appendTail(out);
        return out.toString()
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("\u0640", "")
                .replace('\u00a0', ' ')
                .replaceAll("\\s+", " ")
                .strip();
    }
}
