package dev.sieve.ingest.fieduskunta;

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
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Fetches the sitting members of Finland's parliament, the Eduskunta, from the seating table of the
 * Eduskunta's open data API, as politically exposed persons.
 *
 * <p>The {@code SeatingOfParliament} table has one row per seat in the plenary hall: the member's
 * person id, seat number, family and given name, party code and whether the member is a minister.
 * The API serves at most 100 rows a page, so the provider reads page 0, then the next pages until
 * one has no rows. The table publishes no date of birth or constituency. Ids are {@code fi-mp-}
 * plus the person id. Tagged {@link RiskTopic#PEP}, so the public site does not publish these
 * records.
 *
 * @see <a href="https://avoindata.eduskunta.fi/">Eduskunta open data</a>
 */
public final class FiEduskuntaProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://avoindata.eduskunta.fi/api/v1/tables/SeatingOfParliament/rows?perPage=100&page=0";
    private static final int MAX_PAGES = 10;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private volatile List<JsonNode> otherPages = List.of();

    /** Creates a provider that reads the Eduskunta's seating table. */
    public FiEduskuntaProvider() {
        super(ListSource.FI_EDUSKUNTA, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the first page of the seating table, ending in {@code page=0}
     * @param httpClient the HTTP client to use
     */
    public FiEduskuntaProvider(URI uri, HttpClient httpClient) {
        super(ListSource.FI_EDUSKUNTA, uri, "application/json", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        List<JsonNode> pages = new ArrayList<>();
        for (int p = 1; p < MAX_PAGES; p++) {
            URI uri = URI.create(sourceUri().toString().replaceFirst("page=\\d+$", "page=" + p));
            HttpResponse<byte[]> r =
                    client.send(
                            HttpRequest.newBuilder(uri)
                                    .timeout(Duration.ofSeconds(60))
                                    .header("Accept", "application/json")
                                    .header("User-Agent", "sieve-aml/1.0")
                                    .GET()
                                    .build(),
                            HttpResponse.BodyHandlers.ofByteArray());
            if (r.statusCode() != 200) {
                throw new IOException(
                        "Eduskunta seating page failed [uri="
                                + uri
                                + ", status="
                                + r.statusCode()
                                + "]");
            }
            JsonNode page = MAPPER.readTree(r.body());
            if (page.path("rowData").isEmpty()) {
                break;
            }
            pages.add(page);
        }
        log.info("Eduskunta seating pages fetched [pages={}]", pages.size() + 1);
        otherPages = pages;
        return builder.uri(sourceUri()).GET().build();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<JsonNode> pages = new ArrayList<>();
        try {
            pages.add(MAPPER.readTree(body));
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Eduskunta seating JSON: " + e.getMessage(),
                    ListSource.FI_EDUSKUNTA,
                    e);
        }
        pages.addAll(otherPages);
        return parse(pages);
    }

    /**
     * Builds the entities from the pages of the seating table.
     *
     * @param pages the pages, each with {@code columnNames} and {@code rowData}
     * @return one entity per member
     */
    static List<SanctionedEntity> parse(List<JsonNode> pages) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode page : pages) {
            Map<String, Integer> col = new HashMap<>();
            JsonNode names = page.path("columnNames");
            for (int i = 0; i < names.size(); i++) {
                col.put(names.get(i).asText(), i);
            }
            for (JsonNode row : page.path("rowData")) {
                String id = cell(row, col, "hetekaId");
                String family = cell(row, col, "lastname");
                String given = cell(row, col, "firstname");
                if (id == null || (family == null && given == null) || !seen.add(id)) {
                    continue;
                }
                String full =
                        given == null ? family : family == null ? given : given + " " + family;
                StringBuilder role = new StringBuilder("Member of the Parliament of Finland");
                if ("t".equals(cell(row, col, "minister"))) {
                    role.append("; minister");
                }
                String party = cell(row, col, "party");
                if (party != null) {
                    role.append("; party code: ").append(party);
                }
                String seat = cell(row, col, "seatNumber");
                if (seat != null) {
                    role.append("; seat ").append(seat);
                }
                entities.add(
                        new SanctionedEntity(
                                "fi-mp-" + id,
                                EntityType.INDIVIDUAL,
                                ListSource.FI_EDUSKUNTA,
                                new NameInfo(
                                        full,
                                        given,
                                        family,
                                        null,
                                        null,
                                        NameType.PRIMARY,
                                        NameStrength.STRONG,
                                        ScriptType.LATIN),
                                List.of(),
                                List.of(),
                                List.of(),
                                List.of("FI"),
                                List.of(),
                                List.of(),
                                List.of(),
                                role.toString(),
                                List.of(
                                        new SanctionsProgram(
                                                "FI-EDUSKUNTA",
                                                "Member of the Parliament of Finland",
                                                ListSource.FI_EDUSKUNTA)),
                                null,
                                Instant.now(),
                                Set.of(RiskTopic.PEP),
                                List.of()));
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Eduskunta seating table had no members; the API changed",
                    ListSource.FI_EDUSKUNTA);
        }
        return entities;
    }

    private static String cell(JsonNode row, Map<String, Integer> col, String name) {
        Integer i = col.get(name);
        if (i == null) {
            return null;
        }
        JsonNode v = row.get(i);
        if (v == null || v.isNull()) {
            return null;
        }
        String s = v.asText().replaceAll("\\s+", " ").strip();
        return s.isEmpty() ? null : s;
    }
}
