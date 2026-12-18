package dev.sieve.ingest.bgparl;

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
 * Fetches the members of Bulgaria's National Assembly from the Assembly's member list API, as
 * politically exposed persons.
 *
 * <p>The provider reads the English list ({@code /api/v1/coll-list-ns/en}) for the Latin names,
 * parliamentary group and position, and the Bulgarian list ({@code /api/v1/coll-list-ns/bg}) for
 * the names in Cyrillic, which become aliases; if the Bulgarian list cannot be read, members are
 * kept without them. Ids are {@code bg-mp-} plus the Assembly's member id. Tagged {@link
 * RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://www.parliament.bg/en">National Assembly of the Republic of Bulgaria</a>
 */
public final class BgNationalAssemblyProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.parliament.bg/api/v1/coll-list-ns/en";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private volatile Map<String, String> cyrillic = Map.of();

    /** Creates a provider that reads the Assembly's member list API. */
    public BgNationalAssemblyProvider() {
        super(ListSource.BG_NATIONAL_ASSEMBLY, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the English member list, ending in {@code /en}
     * @param httpClient the HTTP client to use
     */
    public BgNationalAssemblyProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.BG_NATIONAL_ASSEMBLY,
                uri,
                "application/json",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws InterruptedException {
        URI bg = sourceUri().resolve("bg");
        try {
            HttpResponse<byte[]> r =
                    client.send(
                            HttpRequest.newBuilder(bg)
                                    .timeout(Duration.ofSeconds(60))
                                    .header("User-Agent", "sieve-aml/1.0")
                                    .header("Accept", "application/json")
                                    .GET()
                                    .build(),
                            HttpResponse.BodyHandlers.ofByteArray());
            if (r.statusCode() == 200) {
                cyrillic = names(MAPPER.readTree(r.body()));
            } else {
                log.warn("Bulgarian member list not read [status={}]", r.statusCode());
            }
        } catch (IOException e) {
            log.warn("Bulgarian member list not read [cause={}]", e.getMessage());
        }
        return builder.uri(sourceUri()).GET().build();
    }

    /**
     * Reads the member names from a member list, keyed by member id.
     *
     * @param root the member list answer
     * @return full name by member id
     */
    static Map<String, String> names(JsonNode root) {
        Map<String, String> out = new HashMap<>();
        for (JsonNode m : root.path("colListMP")) {
            String id = text(m, "A_ns_MP_id");
            String full = full(m);
            if (id != null && full != null) {
                out.put(id, full);
            }
        }
        return out;
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        try {
            return parse(MAPPER.readTree(body), cyrillic);
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse National Assembly JSON: " + e.getMessage(),
                    ListSource.BG_NATIONAL_ASSEMBLY,
                    e);
        }
    }

    /**
     * Builds the entities from the English member list.
     *
     * @param root the English member list answer
     * @param cyrillic names in Cyrillic by member id; may be empty
     * @return one entity per member
     */
    static List<SanctionedEntity> parse(JsonNode root, Map<String, String> cyrillic) {
        String assembly = text(root, "A_ns_CL_value");
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode m : root.path("colListMP")) {
            String id = text(m, "A_ns_MP_id");
            String full = full(m);
            if (id == null || full == null || !seen.add(id)) {
                continue;
            }
            List<NameInfo> aliases = new ArrayList<>();
            String local = cyrillic.get(id);
            if (local != null) {
                aliases.add(
                        new NameInfo(
                                local,
                                null,
                                null,
                                null,
                                null,
                                NameType.AKA,
                                NameStrength.STRONG,
                                ScriptType.CYRILLIC));
            }
            StringBuilder role = new StringBuilder("Member of the National Assembly of Bulgaria");
            if (assembly != null) {
                role.append(" (").append(assembly).append(')');
            }
            String group = text(m, "A_ns_CL_value");
            if (group != null) {
                role.append("; group: ").append(group);
            }
            String position = text(m, "A_ns_MP_PosL_value");
            if (position != null && !"Member".equalsIgnoreCase(position)) {
                role.append("; position: ").append(position);
            }
            entities.add(
                    new SanctionedEntity(
                            "bg-mp-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.BG_NATIONAL_ASSEMBLY,
                            new NameInfo(
                                    full,
                                    text(m, "A_ns_MPL_Name1"),
                                    text(m, "A_ns_MPL_Name3"),
                                    text(m, "A_ns_MPL_Name2"),
                                    null,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN),
                            aliases,
                            List.of(),
                            List.of(),
                            List.of("BG"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "BG-NATIONAL-ASSEMBLY",
                                            "Member of the National Assembly of Bulgaria",
                                            ListSource.BG_NATIONAL_ASSEMBLY)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "National Assembly API answered no members; the API changed",
                    ListSource.BG_NATIONAL_ASSEMBLY);
        }
        return entities;
    }

    private static String full(JsonNode m) {
        StringBuilder b = new StringBuilder();
        for (String f : List.of("A_ns_MPL_Name1", "A_ns_MPL_Name2", "A_ns_MPL_Name3")) {
            String part = text(m, f);
            if (part != null) {
                b.append(b.isEmpty() ? "" : " ").append(part);
            }
        }
        return b.isEmpty() ? null : b.toString();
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
