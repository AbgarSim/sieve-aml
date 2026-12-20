package dev.sieve.ingest.cdassembly;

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
 * Fetches the deputies of the National Assembly of the Democratic Republic of the Congo from the
 * WordPress REST API behind the Assembly's website, as politically exposed persons.
 *
 * <p>The API ({@code /wp-json/wp/v2/deputes}) answers pages of deputy posts: the name, the page
 * link, the photo (in the SEO block, when the post has one) and the classes of the post, which
 * carry the slugs of its legislature, mandate, function (deputy or substitute), constituency,
 * province and parliamentary group role. The provider asks for 100 posts a page ({@code
 * per_page=100}) and reads the pages after the first ({@code &page=2}, ...) until one is short or
 * the API answers that the page does not exist. Constituencies and provinces are given as the
 * site's slugs ({@code kikwit-ville}, {@code kwilu}). Ids are {@code cd-an-} plus the post id.
 * Tagged {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://assembleenationale.cd/">Assemblée Nationale (RDC)</a>
 */
public final class CdNationalAssemblyProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://assembleenationale.cd/wp-json/wp/v2/deputes?per_page=100";
    private static final Pattern PER_PAGE = Pattern.compile("[?&]per_page=(\\d+)");
    private static final int WORDPRESS_DEFAULT_PER_PAGE = 10;
    private static final int MAX_PAGES = 20;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private volatile List<byte[]> otherPages = List.of();

    /** Creates a provider that reads the National Assembly deputies API. */
    public CdNationalAssemblyProvider() {
        super(ListSource.CD_NATIONAL_ASSEMBLY, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the deputies URL; its {@code per_page} sets the page size the provider expects
     * @param httpClient the HTTP client to use
     */
    public CdNationalAssemblyProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.CD_NATIONAL_ASSEMBLY,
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
        log.info("National Assembly deputy pages fetched [pages={}]", pages.size() + 1);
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
                    "National Assembly deputy page failed [uri="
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
                    "Failed to parse National Assembly JSON: " + e.getMessage(),
                    ListSource.CD_NATIONAL_ASSEMBLY,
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
                    "National Assembly API answered no deputies; the API changed",
                    ListSource.CD_NATIONAL_ASSEMBLY);
        }
        return entities;
    }

    private static SanctionedEntity toEntity(String id, String name, JsonNode post) {
        List<String> classes = new ArrayList<>();
        for (JsonNode c : post.path("class_list")) {
            classes.add(c.asText());
        }
        boolean substitute = classes.contains("fonctions-suppleant");
        StringBuilder role =
                new StringBuilder(
                        substitute
                                ? "Substitute deputy (suppléant) of the National Assembly (DR"
                                        + " Congo)"
                                : "Deputy of the National Assembly (DR Congo)");
        String legislature = slug(classes, "legislature-");
        if (legislature != null) {
            role.append("; legislature ").append(legislature);
        }
        String mandate = slug(classes, "mandats-");
        if (mandate != null) {
            role.append("; mandate: ").append(mandate);
        }
        String constituency = slug(classes, "circonscriptions-");
        String province = slug(classes, "provinces-");
        if (constituency != null) {
            role.append("; constituency: ").append(constituency);
            if (province != null) {
                role.append(" (").append(province).append(")");
            }
        } else if (province != null) {
            role.append("; province: ").append(province);
        }
        String group = slug(classes, "role-groupe-parlementaire-");
        if (group != null && !"membre".equals(group)) {
            role.append("; parliamentary group: ").append(group);
        }
        SanctionedEntity entity =
                new SanctionedEntity(
                        "cd-an-" + id,
                        EntityType.INDIVIDUAL,
                        ListSource.CD_NATIONAL_ASSEMBLY,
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
                        List.of("CD"),
                        List.of(),
                        List.of(),
                        List.of(),
                        role.toString(),
                        List.of(
                                new SanctionsProgram(
                                        "CD-NATIONAL-ASSEMBLY",
                                        "Deputy of the National Assembly of the DR Congo",
                                        ListSource.CD_NATIONAL_ASSEMBLY)),
                        null,
                        Instant.now(),
                        Set.of(RiskTopic.PEP),
                        List.of());
        String photo = null;
        if (post.path("featured_media").asInt(0) != 0) {
            for (JsonNode image : post.path("yoast_head_json").path("og_image")) {
                photo = text(image, "url");
                break;
            }
        }
        if (photo != null && photo.startsWith("https://")) {
            entity =
                    entity.withImages(
                            List.of(
                                    new EntityImage(
                                            photo,
                                            null,
                                            text(post, "link"),
                                            "Assemblée Nationale",
                                            null)));
        }
        return entity;
    }

    private static String slug(List<String> classes, String prefix) {
        for (String c : classes) {
            if (c.startsWith(prefix) && c.length() > prefix.length()) {
                return c.substring(prefix.length());
            }
        }
        return null;
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull() || v.isContainerNode()) {
            return null;
        }
        String s = v.asText().strip().replaceAll("\\s+", " ");
        return s.isEmpty() ? null : s;
    }
}
