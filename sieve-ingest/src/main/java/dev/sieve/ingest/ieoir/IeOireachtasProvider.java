package dev.sieve.ingest.ieoir;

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
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Fetches the members of the current Dáil and Seanad, the two houses of the Irish Oireachtas, from
 * the Oireachtas open data API, as politically exposed persons.
 *
 * <p>The provider reads {@code /v1/houses} to find the sitting Dáil and Seanad (no end date), then
 * {@code /v1/members} for each. Every member comes with name, party, constituency or panel, the
 * membership dates and the offices they hold (ministers and ministers of state among them). Members
 * who left during the current house are kept with the end date. Ids are {@code ie-mp-} plus the
 * Oireachtas person id. Tagged {@link RiskTopic#PEP}, so the public site does not publish these
 * records.
 *
 * @see <a href="https://api.oireachtas.ie/">Oireachtas open data API</a>
 */
public final class IeOireachtasProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://api.oireachtas.ie/v1/";
    private static final List<String> CHAMBERS = List.of("dail", "seanad");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private volatile List<JsonNode> members = List.of();

    /** Creates a provider that reads the Oireachtas open data API. */
    public IeOireachtasProvider() {
        super(ListSource.IE_OIREACHTAS, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the API base, ending in {@code /v1/}
     * @param httpClient the HTTP client to use
     */
    public IeOireachtasProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.IE_OIREACHTAS,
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
        Map<String, String> houses =
                currentHouses(get(client, sourceUri().resolve("houses?limit=200")));
        List<JsonNode> all = new ArrayList<>();
        URI first = null;
        for (String chamber : CHAMBERS) {
            String number = houses.get(chamber);
            if (number == null) {
                throw new IOException("Oireachtas API lists no sitting " + chamber);
            }
            URI uri =
                    sourceUri()
                            .resolve(
                                    "members?chamber="
                                            + chamber
                                            + "&house_no="
                                            + number
                                            + "&limit=1000");
            if (first == null) {
                first = uri;
            }
            get(client, uri).path("results").forEach(all::add);
        }
        log.info("Oireachtas members fetched [houses={}, members={}]", houses, all.size());
        members = all;
        return builder.uri(first).GET().build();
    }

    /**
     * Finds the sitting house number per chamber.
     *
     * @param root the {@code /v1/houses} answer
     * @return house number by chamber code ({@code dail}, {@code seanad})
     */
    static Map<String, String> currentHouses(JsonNode root) {
        Map<String, String> current = new LinkedHashMap<>();
        for (JsonNode r : root.path("results")) {
            JsonNode h = r.path("house");
            String code = text(h, "houseCode");
            String number = text(h, "houseNo");
            if (code == null || number == null || !CHAMBERS.contains(code)) {
                continue;
            }
            if (text(h.path("dateRange"), "end") != null) {
                continue;
            }
            String seen = current.get(code);
            if (seen == null || Integer.parseInt(number) > Integer.parseInt(seen)) {
                current.put(code, number);
            }
        }
        return current;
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
        if (r.statusCode() != 200) {
            throw new IOException(
                    "Oireachtas API failed [uri=" + uri + ", status=" + r.statusCode() + "]");
        }
        return MAPPER.readTree(r.body());
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<JsonNode> items = members;
        if (items.isEmpty()) {
            try {
                items = new ArrayList<>();
                MAPPER.readTree(body).path("results").forEach(items::add);
            } catch (IOException e) {
                throw new ListIngestionException(
                        "Failed to parse Oireachtas JSON: " + e.getMessage(),
                        ListSource.IE_OIREACHTAS,
                        e);
            }
        }
        return parse(items);
    }

    /**
     * Builds the entities from the members of both houses.
     *
     * @param items the {@code results} entries of the member answers
     * @return one entity per member
     */
    static List<SanctionedEntity> parse(List<JsonNode> items) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode item : items) {
            JsonNode m = item.path("member");
            String id = text(m, "pId");
            String full = text(m, "fullName");
            if (id == null || full == null || text(m, "dateOfDeath") != null || !seen.add(id)) {
                continue;
            }
            JsonNode ms = m.path("memberships").path(0).path("membership");
            String house = text(ms.path("house"), "showAs");
            StringBuilder role =
                    new StringBuilder("Member of the Oireachtas of Ireland")
                            .append(house == null ? "" : " (" + house + ")");
            String represents = text(ms.path("represents").path(0).path("represent"), "showAs");
            if (represents != null) {
                role.append(" for ").append(represents);
            }
            String party = text(ms.path("parties").path(0).path("party"), "showAs");
            if (party != null) {
                role.append("; party: ").append(party);
            }
            for (JsonNode o : ms.path("offices")) {
                JsonNode office = o.path("office");
                String name = text(office.path("officeName"), "showAs");
                if (name != null && text(office.path("dateRange"), "end") == null) {
                    role.append("; ").append(name);
                }
            }
            LocalDate start = date(text(ms.path("dateRange"), "start"));
            LocalDate end = date(text(ms.path("dateRange"), "end"));
            if (start != null) {
                role.append("; since ").append(start);
            }
            if (end != null) {
                role.append("; until ").append(end);
            }
            entities.add(
                    new SanctionedEntity(
                            "ie-mp-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.IE_OIREACHTAS,
                            new NameInfo(
                                    full,
                                    text(m, "firstName"),
                                    text(m, "lastName"),
                                    null,
                                    null,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of("IE"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "IE-OIREACHTAS",
                                            "Member of the Oireachtas of Ireland",
                                            ListSource.IE_OIREACHTAS)),
                            start == null ? null : start.atStartOfDay(ZoneOffset.UTC).toInstant(),
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Oireachtas API answered no members; the API changed",
                    ListSource.IE_OIREACHTAS);
        }
        return entities;
    }

    private static LocalDate date(String s) {
        if (s == null || s.length() < 10) {
            return null;
        }
        try {
            return LocalDate.parse(s.substring(0, 10));
        } catch (DateTimeException e) {
            return null;
        }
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
