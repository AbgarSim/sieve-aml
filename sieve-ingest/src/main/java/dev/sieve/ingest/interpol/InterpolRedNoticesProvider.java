package dev.sieve.ingest.interpol;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityImage;
import dev.sieve.core.model.EntityLink;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.LinkKind;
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
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;

/**
 * Fetches the public extracts of INTERPOL Red Notices from INTERPOL's notices API.
 *
 * <p>The API answers at most {@link #MAX_RESULTS} notices for one query, whatever its paging says,
 * so the full set is read as many narrower queries (see {@link RedNoticeQueries}): by nationality,
 * then sex, then single year of age where a query still has too many; and a second pass by sex and
 * age, which also reaches notices without a nationality. Notices are kept once, by INTERPOL's
 * notice id. Only the list fields are read (name, forename, date of birth, nationalities); the
 * per-notice pages with charges and issuing country are not fetched.
 *
 * <p>The API refuses GitHub's cloud runners, so this list is fetched by the Blocked sources
 * workflow on the project's own runner.
 *
 * @see <a href="https://www.interpol.int/How-we-work/Notices/View-Red-Notices">View Red Notices</a>
 */
public final class InterpolRedNoticesProvider extends AbstractListProvider {

    /** The most notices the API returns for one query. */
    static final int MAX_RESULTS = 160;

    private static final String DEFAULT_URL = "https://ws-public.interpol.int/notices/v1/red";
    private static final String NOTICE_PAGE =
            "https://www.interpol.int/How-we-work/Notices/View-Red-Notices#";
    private static final Duration PAUSE = Duration.ofMillis(200);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final DateTimeFormatter BIRTH_DATE = DateTimeFormatter.ofPattern("yyyy/MM/dd");

    /** Notices read by every query after the first, gathered while the request is built. */
    private volatile List<JsonNode> gathered = List.of();

    /** Creates a provider that reads INTERPOL's public API. */
    public InterpolRedNoticesProvider() {
        super(ListSource.INTERPOL_RED, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom API URI and HTTP client (for testing).
     *
     * @param apiUri the red notices endpoint, without query parameters
     * @param httpClient the HTTP client to use for requests
     */
    public InterpolRedNoticesProvider(URI apiUri, HttpClient httpClient) {
        super(
                ListSource.INTERPOL_RED,
                apiUri,
                "application/json",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        RedNoticeQueries queries =
                new RedNoticeQueries(
                        query -> {
                            Thread.sleep(PAUSE.toMillis());
                            HttpRequest request =
                                    HttpRequest.newBuilder()
                                            .uri(queryUri(query))
                                            .timeout(Duration.ofSeconds(60))
                                            .header("Accept", "application/json")
                                            .header("User-Agent", "sieve-aml/1.0")
                                            .GET()
                                            .build();
                            HttpResponse<byte[]> response =
                                    client.send(request, HttpResponse.BodyHandlers.ofByteArray());
                            if (response.statusCode() == 404) {
                                return MAPPER.createObjectNode();
                            }
                            if (response.statusCode() != 200) {
                                throw new IOException(
                                        "INTERPOL query "
                                                + query
                                                + " failed [status="
                                                + response.statusCode()
                                                + "]");
                            }
                            return MAPPER.readTree(response.body());
                        },
                        Locale.getISOCountries());
        gathered = queries.run();
        log.info(
                "INTERPOL red notices gathered [queries={}, notices={}, total={}]",
                queries.queriesRun(),
                gathered.size(),
                queries.reportedTotal());
        return builder.uri(queryUri(Map.of())).GET().build();
    }

    private URI queryUri(Map<String, String> query) {
        StringJoiner params = new StringJoiner("&", "?", "");
        query.forEach((k, v) -> params.add(k + "=" + v));
        params.add("resultPerPage=" + MAX_RESULTS);
        return URI.create(sourceUri() + params.toString());
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        List<JsonNode> notices = new ArrayList<>(gathered);
        try {
            MAPPER.readTree(responseBody).path("_embedded").path("notices").forEach(notices::add);
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse INTERPOL red notices JSON: " + e.getMessage(),
                    ListSource.INTERPOL_RED,
                    e);
        }
        return parse(notices);
    }

    /**
     * Turns notices from the list API into wanted people, once per notice id.
     *
     * @param notices the notices as the API lists them
     * @return the people, without duplicates
     */
    static List<SanctionedEntity> parse(List<JsonNode> notices) {
        List<SanctionedEntity> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (JsonNode notice : notices) {
            SanctionedEntity entity = parseNotice(notice);
            if (entity != null && seen.add(entity.id())) {
                result.add(entity);
            }
        }
        return result;
    }

    private static SanctionedEntity parseNotice(JsonNode notice) {
        String entityId = text(notice, "entity_id");
        String family = text(notice, "name");
        String given = text(notice, "forename");
        if (entityId == null || (family == null && given == null)) {
            return null;
        }
        String full = given == null ? family : family == null ? given : given + " " + family;
        NameInfo primary =
                new NameInfo(
                        full,
                        given,
                        family,
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        ScriptType.LATIN);

        List<LocalDate> datesOfBirth = new ArrayList<>();
        String dob = text(notice, "date_of_birth");
        if (dob != null) {
            try {
                datesOfBirth.add(LocalDate.parse(dob, BIRTH_DATE));
            } catch (DateTimeParseException e) {
                // Some notices give only a year ("1980"); no full date is kept for them
            }
        }
        List<String> nationalities = new ArrayList<>();
        for (JsonNode code : notice.path("nationalities")) {
            String value = code.asText("").strip();
            if (!value.isEmpty()) {
                nationalities.add(value);
            }
        }

        String slug = entityId.replace('/', '-');
        List<EntityImage> images = new ArrayList<>();
        String thumbnail = text(notice.path("_links").path("thumbnail"), "href");
        if (thumbnail != null) {
            images.add(new EntityImage(thumbnail, thumbnail, NOTICE_PAGE + slug, "INTERPOL", null));
        }
        return new SanctionedEntity(
                        "interpol-red-" + slug,
                        EntityType.INDIVIDUAL,
                        ListSource.INTERPOL_RED,
                        primary,
                        List.of(),
                        List.of(),
                        List.of(),
                        nationalities,
                        List.of(),
                        datesOfBirth,
                        List.of(),
                        "INTERPOL Red Notice " + entityId,
                        List.of(
                                new SanctionsProgram(
                                        "INTERPOL-RN", "Red Notice", ListSource.INTERPOL_RED)),
                        null,
                        null,
                        Set.of(RiskTopic.WANTED),
                        List.of())
                .withImages(images)
                .withLinks(
                        List.of(
                                new EntityLink(
                                        NOTICE_PAGE + slug,
                                        "INTERPOL Red Notice",
                                        LinkKind.SOURCE_PAGE,
                                        null)));
    }

    static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || value.isContainerNode()) {
            return null;
        }
        String s = value.asText().strip();
        return s.isEmpty() ? null : s;
    }

    /** Keeps the insertion order of query parameters. */
    static Map<String, String> query(String... keyValues) {
        Map<String, String> query = new LinkedHashMap<>();
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            query.put(keyValues[i], keyValues[i + 1]);
        }
        return query;
    }
}
