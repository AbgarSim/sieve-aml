package dev.sieve.ingest.euparl;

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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Fetches the current Members of the European Parliament from the Parliament's open data API, as
 * politically exposed persons.
 *
 * <p>The endpoint {@code /api/v2/meps/show-current} answers JSON-LD pages ({@code offset}, {@code
 * limit}) with each member's id, name as the Parliament writes it ("Elio DI RUPO"), given and
 * family name, country of representation and political group. The provider pages through all of
 * them. Ids are {@code eu-mep-} plus the member id. Tagged {@link RiskTopic#PEP}, so the public
 * site does not publish these records.
 *
 * @see <a href="https://data.europarl.europa.eu/en/developer-corner/opendata-api">European
 *     Parliament open data API</a>
 */
public final class EuParliamentProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://data.europarl.europa.eu/api/v2/meps/show-current";
    private static final int PAGE_SIZE = 200;
    private static final int MAX_PAGES = 20;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private volatile List<JsonNode> members = List.of();

    /** Creates a provider that reads the European Parliament open data API. */
    public EuParliamentProvider() {
        super(ListSource.EU_PARLIAMENT, URI.create(DEFAULT_URL), "application/ld+json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the current-members endpoint
     * @param httpClient the HTTP client to use
     */
    public EuParliamentProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.EU_PARLIAMENT,
                uri,
                "application/ld+json",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        List<JsonNode> all = new ArrayList<>();
        for (int page = 0; page < MAX_PAGES; page++) {
            JsonNode data = get(client, page(page * PAGE_SIZE)).path("data");
            if (!data.isArray() || data.isEmpty()) {
                break;
            }
            data.forEach(all::add);
            if (data.size() < PAGE_SIZE) {
                break;
            }
        }
        log.info("European Parliament members fetched [members={}]", all.size());
        members = all;
        return builder.uri(page(0)).GET().build();
    }

    private URI page(int offset) {
        return URI.create(
                sourceUri()
                        + "?format=application%2Fld%2Bjson&offset="
                        + offset
                        + "&limit="
                        + PAGE_SIZE);
    }

    private static JsonNode get(HttpClient client, URI uri)
            throws IOException, InterruptedException {
        HttpResponse<byte[]> r =
                client.send(
                        HttpRequest.newBuilder(uri)
                                .timeout(Duration.ofSeconds(60))
                                .header("User-Agent", "sieve-aml/1.0")
                                .header("Accept", "application/ld+json")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (r.statusCode() != 200) {
            throw new IOException(
                    "European Parliament API failed [uri="
                            + uri
                            + ", status="
                            + r.statusCode()
                            + "]");
        }
        return MAPPER.readTree(r.body());
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<JsonNode> items = members;
        if (items.isEmpty()) {
            try {
                items = new ArrayList<>();
                MAPPER.readTree(body).path("data").forEach(items::add);
            } catch (IOException e) {
                throw new ListIngestionException(
                        "Failed to parse European Parliament JSON: " + e.getMessage(),
                        ListSource.EU_PARLIAMENT,
                        e);
            }
        }
        return parse(items);
    }

    /**
     * Builds the entities from the API items.
     *
     * @param items the items of every page
     * @return one entity per member
     */
    static List<SanctionedEntity> parse(List<JsonNode> items) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode m : items) {
            String id = text(m, "identifier");
            if (id == null || !seen.add(id)) {
                continue;
            }
            String given = text(m, "givenName");
            String family = text(m, "familyName");
            String label = text(m, "label");
            String primary = given != null && family != null ? given + " " + family : label;
            if (primary == null) {
                continue;
            }
            List<NameInfo> aliases = new ArrayList<>();
            if (label != null && !label.equalsIgnoreCase(primary)) {
                aliases.add(name(label, given, family, NameType.AKA));
            }
            String country = text(m, "api:country-of-representation");
            String group = text(m, "api:political-group");
            StringBuilder role = new StringBuilder("Member of the European Parliament");
            if (country != null) {
                role.append(" for ").append(country);
            }
            if (group != null) {
                role.append("; political group: ").append(group);
            }
            entities.add(
                    new SanctionedEntity(
                            "eu-mep-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.EU_PARLIAMENT,
                            name(primary, given, family, NameType.PRIMARY),
                            aliases,
                            List.of(),
                            List.of(),
                            country == null ? List.of() : List.of(country),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "EU-PARLIAMENT",
                                            "Member of the European Parliament",
                                            ListSource.EU_PARLIAMENT)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "European Parliament API answered no members; the API changed",
                    ListSource.EU_PARLIAMENT);
        }
        return entities;
    }

    private static NameInfo name(String full, String given, String family, NameType type) {
        return new NameInfo(
                full, given, family, null, null, type, NameStrength.STRONG, ScriptType.LATIN);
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
