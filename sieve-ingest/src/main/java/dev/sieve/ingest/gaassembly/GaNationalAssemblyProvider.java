package dev.sieve.ingest.gaassembly;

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
import dev.sieve.ingest.HtmlTables;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the deputies of the National Assembly of Gabon from the WordPress REST API behind the
 * Assembly's website, as politically exposed persons.
 *
 * <p>The API ({@code /wp-json/wp/v2/depute}) answers pages of deputy posts with the name (family
 * name in capitals first), the page link, the legislature as a post class ({@code
 * legislatures-14eme-legislature}) and the photo's sizes. The provider asks for 100 posts a page
 * ({@code per_page=100}) and reads the pages after the first ({@code &page=2}, ...) until one is
 * short or the API answers that the page does not exist. The API gives photo and page links on
 * {@code http://www.assemblee-nationale.ga}, the host it answers on over HTTPS, so they are kept
 * with {@code https://}. Ids are {@code ga-an-} plus the post id. Tagged {@link RiskTopic#PEP}, so
 * the public site does not publish these records.
 *
 * @see <a href="https://www.assemblee-nationale.ga/">Assemblée Nationale du Gabon</a>
 */
public final class GaNationalAssemblyProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.assemblee-nationale.ga/wp-json/wp/v2/depute?per_page=100";
    private static final String HTTP_SITE = "http://www.assemblee-nationale.ga/";
    private static final String HTTPS_SITE = "https://www.assemblee-nationale.ga/";
    private static final Pattern PER_PAGE = Pattern.compile("[?&]per_page=(\\d+)");
    private static final int WORDPRESS_DEFAULT_PER_PAGE = 10;
    private static final int MAX_PAGES = 20;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private volatile List<byte[]> otherPages = List.of();

    /** Creates a provider that reads the National Assembly deputies API. */
    public GaNationalAssemblyProvider() {
        super(ListSource.GA_NATIONAL_ASSEMBLY, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the deputies URL; its {@code per_page} sets the page size the provider expects
     * @param httpClient the HTTP client to use
     */
    public GaNationalAssemblyProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.GA_NATIONAL_ASSEMBLY,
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
        Matcher m = PER_PAGE.matcher(sourceUri().toString());
        int perPage = m.find() ? Integer.parseInt(m.group(1)) : WORDPRESS_DEFAULT_PER_PAGE;
        byte[] page = get(client, sourceUri());
        List<byte[]> pages = new ArrayList<>();
        for (int p = 2; p <= MAX_PAGES && MAPPER.readTree(page).size() >= perPage; p++) {
            page = get(client, URI.create(sourceUri() + "&page=" + p));
            if (page == null) {
                break;
            }
            pages.add(page);
        }
        log.info("Gabon National Assembly pages fetched [pages={}]", pages.size() + 1);
        otherPages = pages;
        return builder.uri(sourceUri()).GET().build();
    }

    /** Returns the page, or {@code null} when WordPress answers that it is past the last page. */
    private static byte[] get(HttpClient client, URI uri) throws IOException, InterruptedException {
        HttpResponse<byte[]> r =
                client.send(
                        HttpRequest.newBuilder(uri)
                                .timeout(Duration.ofSeconds(60))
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
                    "Gabon National Assembly page failed [uri="
                            + uri
                            + ", status="
                            + r.statusCode()
                            + "]");
        }
        return r.body();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        try {
            List<JsonNode> pages = new ArrayList<>();
            pages.add(MAPPER.readTree(body));
            for (byte[] page : otherPages) {
                pages.add(MAPPER.readTree(page));
            }
            return parse(pages);
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Gabon National Assembly JSON: " + e.getMessage(),
                    ListSource.GA_NATIONAL_ASSEMBLY,
                    e);
        }
    }

    /**
     * Builds the entities from the deputy pages.
     *
     * @param pages the answers, each an array of deputy posts
     * @return one entity per deputy
     */
    static List<SanctionedEntity> parse(List<JsonNode> pages) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode page : pages) {
            for (JsonNode post : page) {
                String id = text(post, "id");
                String rendered = text(post.path("title"), "rendered");
                String name = rendered == null ? null : HtmlTables.text(rendered).strip();
                if (id == null || name == null || name.isEmpty() || !seen.add(id)) {
                    continue;
                }
                entities.add(toEntity(id, name, post));
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Gabon National Assembly API answered no deputies; the API changed",
                    ListSource.GA_NATIONAL_ASSEMBLY);
        }
        return entities;
    }

    private static SanctionedEntity toEntity(String id, String name, JsonNode post) {
        StringBuilder role = new StringBuilder("Deputy of the National Assembly of Gabon");
        for (JsonNode c : post.path("class_list")) {
            String cls = c.asText();
            if (cls.startsWith("legislatures-") && cls.length() > "legislatures-".length()) {
                role.append("; legislature: ").append(cls.substring("legislatures-".length()));
            }
        }
        SanctionedEntity entity =
                new SanctionedEntity(
                        "ga-an-" + id,
                        EntityType.INDIVIDUAL,
                        ListSource.GA_NATIONAL_ASSEMBLY,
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
                        List.of("GA"),
                        List.of(),
                        List.of(),
                        List.of(),
                        role.toString(),
                        List.of(
                                new SanctionsProgram(
                                        "GA-NATIONAL-ASSEMBLY",
                                        "Deputy of the National Assembly of Gabon",
                                        ListSource.GA_NATIONAL_ASSEMBLY)),
                        null,
                        Instant.now(),
                        Set.of(RiskTopic.PEP),
                        List.of());
        String photo = https(text(post.path("uagb_featured_image_src").path("full"), 0));
        if (photo != null) {
            entity =
                    entity.withImages(
                            List.of(
                                    new EntityImage(
                                            photo,
                                            null,
                                            https(text(post, "link")),
                                            "Assemblée Nationale du Gabon",
                                            null)));
        }
        return entity;
    }

    /** Returns the link on HTTPS when it is on the Assembly's site, or {@code null}. */
    private static String https(String url) {
        if (url == null) {
            return null;
        }
        if (url.startsWith(HTTPS_SITE)) {
            return url;
        }
        if (url.startsWith(HTTP_SITE)) {
            return HTTPS_SITE + url.substring(HTTP_SITE.length());
        }
        return null;
    }

    private static String text(JsonNode node, String field) {
        return value(node.get(field));
    }

    private static String text(JsonNode node, int index) {
        return node.isArray() ? value(node.get(index)) : null;
    }

    private static String value(JsonNode v) {
        if (v == null || v.isNull() || v.isContainerNode() || v.isBoolean()) {
            return null;
        }
        String s = v.asText().strip();
        return s.isEmpty() ? null : s;
    }
}
