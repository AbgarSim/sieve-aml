package dev.sieve.ingest.ciawl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import dev.sieve.ingest.StableIds;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the CIA's "World Leaders" directory: chiefs of state and cabinet members of foreign
 * governments, as politically exposed persons.
 *
 * <p>The directory is a static site. Its sitemap lists one page per country under {@code
 * /foreign-governments/<country>/}, and each page has a JSON twin ({@code
 * page-data/foreign-governments/<country>/page-data.json}) with the country and its lists of
 * officials (name with the family name in capitals, and title). The provider reads the sitemap and
 * then every country's JSON, four at a time. The family name is the run of upper-case words. Ids
 * are {@code cia-wl-} plus a hash of country and name. The country is recorded as the official's
 * nationality and in the remarks with the title. Tagged {@link RiskTopic#PEP}, so the public site
 * does not publish these records. A work of the U.S. Government.
 *
 * @see <a href="https://www.cia.gov/resources/world-leaders/">CIA: World Leaders</a>
 */
public final class CiaWorldLeadersProvider extends AbstractListProvider {

    private static final String BASE = "https://www.cia.gov/resources/world-leaders/";
    private static final int PARALLEL = 4;
    private static final int MAX_COUNTRIES = 400;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final Pattern COUNTRY_PAGE =
            Pattern.compile("/resources/world-leaders/foreign-governments/([a-z0-9-]+)/");
    private static final Pattern SITEMAP = Pattern.compile("<loc>([^<]+)</loc>");
    private static final Pattern UPPER_WORD = Pattern.compile("^[\\p{Lu}][\\p{Lu}'\\-.]*$");

    private final URI base;
    private volatile List<String> countryPages = List.of();

    /** Creates a provider that reads the CIA site. */
    public CiaWorldLeadersProvider() {
        super(
                ListSource.CIA_WORLD_LEADERS,
                URI.create(BASE).resolve("sitemap/sitemap-index.xml"),
                "*/*");
        this.base = URI.create(BASE);
    }

    /**
     * Creates a provider with a custom base URI and HTTP client (for testing).
     *
     * @param base the directory's base URI, ending in a slash
     * @param httpClient the HTTP client to use
     */
    public CiaWorldLeadersProvider(URI base, HttpClient httpClient) {
        super(
                ListSource.CIA_WORLD_LEADERS,
                base.resolve("sitemap/sitemap-index.xml"),
                "*/*",
                httpClient,
                Duration.ofSeconds(60));
        this.base = base;
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        Set<String> countries = new LinkedHashSet<>();
        String index = get(client, sourceUri());
        List<String> sitemaps = new ArrayList<>();
        Matcher loc = SITEMAP.matcher(index);
        while (loc.find()) {
            sitemaps.add(loc.group(1).strip());
        }
        for (String sitemap : sitemaps) {
            Matcher page = COUNTRY_PAGE.matcher(get(client, URI.create(sitemap)));
            while (page.find()) {
                countries.add(page.group(1));
            }
        }
        if (countries.isEmpty() || countries.size() > MAX_COUNTRIES) {
            throw new IOException(
                    "CIA World Leaders sitemap lists " + countries.size() + " countries");
        }
        Map<String, Future<String>> pending = new LinkedHashMap<>();
        Semaphore permits = new Semaphore(PARALLEL);
        List<String> fetched = new ArrayList<>();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (String slug : countries) {
                URI uri = base.resolve("page-data/foreign-governments/" + slug + "/page-data.json");
                pending.put(
                        slug,
                        pool.submit(
                                () -> {
                                    permits.acquire();
                                    try {
                                        return get(client, uri);
                                    } finally {
                                        permits.release();
                                    }
                                }));
            }
            for (Future<String> f : pending.values()) {
                fetched.add(f.get());
            }
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            throw cause instanceof IOException io ? io : new IOException(cause);
        }
        log.info("CIA World Leaders country pages fetched [countries={}]", fetched.size());
        countryPages = fetched;
        return builder.GET().build();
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
                    "CIA World Leaders page failed [uri="
                            + uri
                            + ", status="
                            + r.statusCode()
                            + "]");
        }
        return new String(r.body(), StandardCharsets.UTF_8);
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(countryPages);
    }

    /**
     * Builds the entities from the countries' JSON pages.
     *
     * @param pages the page-data documents, one per country
     * @return one entity per official and country
     */
    static List<SanctionedEntity> parse(List<String> pages) {
        StableIds ids = new StableIds("cia-wl-");
        Map<String, SanctionedEntity> byId = new LinkedHashMap<>();
        for (String json : pages) {
            JsonNode page;
            try {
                page = MAPPER.readTree(json).path("result").path("data").path("page");
            } catch (IOException e) {
                throw new ListIngestionException(
                        "Failed to parse CIA World Leaders page: " + e.getMessage(),
                        ListSource.CIA_WORLD_LEADERS,
                        e);
            }
            String country = text(page, "country");
            if (country == null) {
                continue;
            }
            for (String list : List.of("leaders", "leaders_2", "leaders_3")) {
                for (JsonNode leader : page.path(list)) {
                    String name = text(leader, "name");
                    String title = text(leader, "title");
                    if (name == null) {
                        continue;
                    }
                    String id = ids.next(country, name.replaceAll("\\s+", " "));
                    SanctionedEntity existing = byId.get(id);
                    if (existing != null) {
                        if (title != null && !existing.remarks().contains(title)) {
                            byId.put(id, withRole(existing, title));
                        }
                        continue;
                    }
                    byId.put(id, entity(id, name, title, country, text(leader, "honorific")));
                }
            }
        }
        if (byId.isEmpty()) {
            throw new ListIngestionException(
                    "CIA World Leaders pages hold no officials; the site changed",
                    ListSource.CIA_WORLD_LEADERS);
        }
        return new ArrayList<>(byId.values());
    }

    private static SanctionedEntity entity(
            String id, String name, String title, String country, String honorific) {
        String full = name.replaceAll("\\s+", " ").strip();
        StringJoiner given = new StringJoiner(" ");
        StringJoiner family = new StringJoiner(" ");
        boolean inFamily = false;
        for (String word : full.split(" ")) {
            if (!inFamily && UPPER_WORD.matcher(word).matches() && word.length() > 1) {
                inFamily = true;
            }
            (inFamily ? family : given).add(word);
        }
        String remark =
                (title == null ? "Official" : title)
                        + ", "
                        + country
                        + (honorific == null ? "" : " (" + honorific + ")");
        return new SanctionedEntity(
                id,
                EntityType.INDIVIDUAL,
                ListSource.CIA_WORLD_LEADERS,
                new NameInfo(
                        full,
                        given.length() == 0 ? null : given.toString(),
                        family.length() == 0 ? null : family.toString(),
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        ScriptType.LATIN),
                List.of(),
                List.of(),
                List.of(),
                List.of(country),
                List.of(),
                List.of(),
                List.of(),
                remark,
                List.of(
                        new SanctionsProgram(
                                "CIA-WL",
                                "Chiefs of state and cabinet members of foreign governments",
                                ListSource.CIA_WORLD_LEADERS)),
                null,
                Instant.now(),
                Set.of(RiskTopic.PEP),
                List.of());
    }

    private static SanctionedEntity withRole(SanctionedEntity e, String title) {
        return new SanctionedEntity(
                e.id(),
                e.entityType(),
                e.listSource(),
                e.primaryName(),
                e.aliases(),
                e.addresses(),
                e.identifiers(),
                e.nationalities(),
                e.citizenships(),
                e.datesOfBirth(),
                e.placesOfBirth(),
                e.remarks() + "\n" + title,
                e.programs(),
                e.listedDate(),
                e.lastUpdated(),
                e.topics(),
                e.relations());
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull()) {
            return null;
        }
        String s = v.asText().strip();
        return s.isEmpty() ? null : s;
    }
}
