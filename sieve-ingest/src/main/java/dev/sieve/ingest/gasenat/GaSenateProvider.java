package dev.sieve.ingest.gasenat;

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
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the senators of Gabon from the WordPress REST API behind the Senate's website, as
 * politically exposed persons.
 *
 * <p>The API ({@code /wp-json/wp/v2/senateur}) answers pages of senator posts: the name (family
 * name in capitals first), the page link, the legislature as a post class ({@code
 * legislature-sixieme-legislature} for the Senate elected in 2025, {@code
 * legislature-senat-de-la-transition} for the transition Senate before it) and an HTML profile with
 * the senator's office in the Senate, date and place of birth, province, department, party and
 * parliamentary group, and a photo. The provider asks for 100 posts a page ({@code per_page=100})
 * and reads the pages after the first ({@code &page=2}, ...) until one is short or the API answers
 * that the page does not exist. Values given as "Néant" (none) are left out. Ids are {@code
 * ga-sen-} plus the post id. Tagged {@link RiskTopic#PEP}, so the public site does not publish
 * these records.
 *
 * @see <a href="https://senat.ga/">Sénat de la République Gabonaise</a>
 */
public final class GaSenateProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://senat.ga/wp-json/wp/v2/senateur?per_page=100";
    private static final Pattern PER_PAGE = Pattern.compile("[?&]per_page=(\\d+)");
    private static final int WORDPRESS_DEFAULT_PER_PAGE = 10;
    private static final int MAX_PAGES = 20;
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern OFFICE = Pattern.compile("<h2>(.*?)</h2>", Pattern.DOTALL);
    private static final Pattern FIELD =
            Pattern.compile("<b>\\s*([^<:]+?)\\s*:\\s*</b>(.*?)</li>", Pattern.DOTALL);
    private static final Pattern IMAGE = Pattern.compile("<img\\b[^>]*?\\bsrc=\"([^\"]+)\"");
    private static final Pattern PLAIN_SENATOR =
            Pattern.compile("S[ée]nat(eur|rice) de la Transition", Pattern.CASE_INSENSITIVE);

    private volatile List<byte[]> otherPages = List.of();

    /** Creates a provider that reads the Senate's senators API. */
    public GaSenateProvider() {
        super(ListSource.GA_SENATE, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the senators URL; its {@code per_page} sets the page size the provider expects
     * @param httpClient the HTTP client to use
     */
    public GaSenateProvider(URI uri, HttpClient httpClient) {
        super(ListSource.GA_SENATE, uri, "application/json", httpClient, Duration.ofSeconds(90));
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
        log.info("Gabon Senate pages fetched [pages={}]", pages.size() + 1);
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
                    "Gabon Senate page failed [uri=" + uri + ", status=" + r.statusCode() + "]");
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
                    "Failed to parse Gabon Senate JSON: " + e.getMessage(),
                    ListSource.GA_SENATE,
                    e);
        }
    }

    /**
     * Builds the entities from the senator pages.
     *
     * @param pages the answers, each an array of senator posts
     * @return one entity per senator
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
                    "Gabon Senate API answered no senators; the API changed", ListSource.GA_SENATE);
        }
        return entities;
    }

    private static SanctionedEntity toEntity(String id, String name, JsonNode post) {
        String content = text(post.path("content"), "rendered");
        String profile = content == null ? "" : content;
        StringBuilder role = new StringBuilder("Senator of Gabon");
        for (JsonNode c : post.path("class_list")) {
            String cls = c.asText();
            if (cls.startsWith("legislature-") && cls.length() > "legislature-".length()) {
                role.append("; legislature: ").append(cls.substring("legislature-".length()));
            }
        }
        Matcher office = OFFICE.matcher(profile);
        if (office.find()) {
            String o = HtmlTables.text(office.group(1)).strip();
            if (!o.isEmpty() && !PLAIN_SENATOR.matcher(o).matches()) {
                role.append("; office: ").append(o);
            }
        }
        String born = null;
        String birthplace = null;
        String province = null;
        String department = null;
        String party = null;
        String group = null;
        Matcher f = FIELD.matcher(profile);
        while (f.find()) {
            String value = HtmlTables.text(f.group(2)).strip();
            if (value.isEmpty() || value.equalsIgnoreCase("Néant")) {
                continue;
            }
            switch (f.group(1).strip()) {
                case "Né le", "Née le" -> born = value;
                case "Lieu de naissance" -> birthplace = value;
                case "Province" -> province = value;
                case "Département" -> department = value;
                case "Partie politique", "Parti politique" -> party = value;
                case "Groupe parlementaire" -> group = value;
                default -> {
                    // profession, seat and substitute are not read
                }
            }
        }
        if (department != null) {
            role.append("; department: ").append(department);
        }
        if (province != null) {
            role.append("; province: ").append(province);
        }
        if (party != null) {
            role.append("; party: ").append(party);
        }
        if (group != null) {
            role.append("; parliamentary group: ").append(group);
        }
        SanctionedEntity entity =
                new SanctionedEntity(
                        "ga-sen-" + id,
                        EntityType.INDIVIDUAL,
                        ListSource.GA_SENATE,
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
                        date(born),
                        birthplace == null ? List.of() : List.of(birthplace),
                        role.toString(),
                        List.of(
                                new SanctionsProgram(
                                        "GA-SENATE", "Senator of Gabon", ListSource.GA_SENATE)),
                        null,
                        Instant.now(),
                        Set.of(RiskTopic.PEP),
                        List.of());
        Matcher img = IMAGE.matcher(profile);
        if (img.find() && img.group(1).startsWith("https://")) {
            entity =
                    entity.withImages(
                            List.of(
                                    new EntityImage(
                                            img.group(1),
                                            null,
                                            text(post, "link"),
                                            "Sénat de la République Gabonaise",
                                            null)));
        }
        return entity;
    }

    private static List<LocalDate> date(String value) {
        if (value == null) {
            return List.of();
        }
        try {
            return List.of(LocalDate.parse(value));
        } catch (DateTimeParseException e) {
            return List.of();
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull() || v.isContainerNode()) {
            return null;
        }
        String s = v.asText().strip();
        return s.isEmpty() ? null : s;
    }
}
