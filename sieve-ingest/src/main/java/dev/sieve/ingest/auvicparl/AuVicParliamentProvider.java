package dev.sieve.ingest.auvicparl;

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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Fetches the current members of the Parliament of Victoria (Australia), both the Legislative
 * Assembly and the Legislative Council, from the member search API behind the Parliament's website,
 * as politically exposed persons.
 *
 * <p>The API ({@code /api/search/members?member-status=current}) answers a page of members with
 * name, house, electorate or region, party, ministry and other positions, and photo, plus the
 * number of members found ({@code totalMatching}) and the page size. The provider reads the first
 * page, then the pages after it ({@code &page=2}, ...) until it has them all. Ids are {@code
 * au-vic-} plus the Parliament's member uuid. Tagged {@link RiskTopic#PEP}, so the public site does
 * not publish these records.
 *
 * @see <a href="https://www.parliament.vic.gov.au/members/">Parliament of Victoria: members</a>
 */
public final class AuVicParliamentProvider extends AbstractListProvider {

    private static final String SITE = "https://www.parliament.vic.gov.au";
    private static final String DEFAULT_URL =
            SITE + "/api/search/members?member-status=current&pageSize=100&sortType=2";
    private static final int MAX_PAGES = 10;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private volatile List<byte[]> otherPages = List.of();

    /** Creates a provider that reads the Parliament of Victoria member search API. */
    public AuVicParliamentProvider() {
        super(ListSource.AU_VIC_PARLIAMENT, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the member search URL
     * @param httpClient the HTTP client to use
     */
    public AuVicParliamentProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.AU_VIC_PARLIAMENT,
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
        JsonNode result = MAPPER.readTree(get(client, sourceUri())).path("result");
        int total = result.path("totalMatching").asInt(0);
        int size = Math.max(1, result.path("pageSize").asInt(result.path("hits").size()));
        int last = Math.min((total + size - 1) / size, MAX_PAGES);
        List<byte[]> pages = new ArrayList<>();
        for (int p = 2; p <= last; p++) {
            pages.add(get(client, URI.create(sourceUri() + "&page=" + p)));
        }
        log.info("Parliament of Victoria member pages fetched [pages={}]", pages.size() + 1);
        otherPages = pages;
        return builder.uri(sourceUri()).GET().build();
    }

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
        if (r.statusCode() != 200) {
            throw new IOException(
                    "Parliament of Victoria member page failed [uri="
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
                    "Failed to parse Parliament of Victoria JSON: " + e.getMessage(),
                    ListSource.AU_VIC_PARLIAMENT,
                    e);
        }
    }

    /**
     * Builds the entities from the member search pages.
     *
     * @param pages the answers, each with its members under {@code result.hits}
     * @return one entity per member
     */
    static List<SanctionedEntity> parse(List<JsonNode> pages) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode page : pages) {
            for (JsonNode m : page.path("result").path("hits")) {
                String id = text(m, "id");
                String name = text(m, "title");
                if (id == null || name == null || !seen.add(id)) {
                    continue;
                }
                entities.add(toEntity(id, name, m));
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Parliament of Victoria API answered no members; the API changed",
                    ListSource.AU_VIC_PARLIAMENT);
        }
        return entities;
    }

    private static SanctionedEntity toEntity(String id, String name, JsonNode m) {
        String house = membership(m, "House");
        StringBuilder role =
                new StringBuilder("Member of the ")
                        .append(house != null ? house : "Parliament")
                        .append(" (Victoria, Australia)");
        String seat = membership(m, "Member for");
        if (seat != null) {
            role.append(" for ").append(seat);
        }
        String party = membership(m, "Party");
        if (party != null) {
            role.append("; party: ").append(party);
        }
        String ministry = membership(m, "Ministry");
        if (ministry != null) {
            role.append("; ").append(ministry);
        }
        String position = membership(m, "Position");
        if (position != null) {
            role.append("; ").append(position);
        }
        SanctionedEntity entity =
                new SanctionedEntity(
                        "au-vic-" + id,
                        EntityType.INDIVIDUAL,
                        ListSource.AU_VIC_PARLIAMENT,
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
                        List.of("AU"),
                        List.of(),
                        List.of(),
                        List.of(),
                        role.toString(),
                        List.of(
                                new SanctionsProgram(
                                        "AU-VIC-PARLIAMENT",
                                        "Member of the Parliament of Victoria",
                                        ListSource.AU_VIC_PARLIAMENT)),
                        null,
                        Instant.now(),
                        Set.of(RiskTopic.PEP),
                        List.of());
        String photo = text(m.path("image"), "src");
        String path = text(m, "url");
        if (photo != null && photo.startsWith("/")) {
            entity =
                    entity.withImages(
                            List.of(
                                    new EntityImage(
                                            SITE + photo,
                                            null,
                                            path != null && path.startsWith("/")
                                                    ? SITE + path
                                                    : null,
                                            "Parliament of Victoria",
                                            null)));
        }
        return entity;
    }

    private static String membership(JsonNode m, String title) {
        for (JsonNode ms : m.path("memberships")) {
            if (title.equals(text(ms, "title"))) {
                List<String> details = new ArrayList<>();
                for (JsonNode d : ms.path("details")) {
                    String s = d.isTextual() ? d.asText().strip() : "";
                    if (!s.isEmpty()) {
                        details.add(s);
                    }
                }
                return details.isEmpty() ? null : String.join("; ", details);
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
