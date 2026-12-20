package dev.sieve.ingest.snassembly;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.NullNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Gender;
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
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fetches the deputies of Senegal's National Assembly from the Vie publique Sénégal portal, as
 * politically exposed persons.
 *
 * <p>The portal's deputies page is a Nuxt application; its prerendered data file ({@code
 * _payload.json}) holds the answer of the portal's assembly API for the active deputies ({@code
 * limit=200}, one page; 166 deputies on 20 December 2026). The file is a flat array in which
 * objects and arrays refer to other entries by index, and is unflattened before reading. Each
 * deputy has given and family names (in capitals), gender, date and place of birth, the electoral
 * list they were elected on (with its constituency for departmental and diaspora seats, and its
 * party or coalition) and their parliamentary group. Photos are given as ids on a host the file
 * does not name and are not kept. Ids are {@code sn-an-} plus the portal's deputy id. Tagged {@link
 * RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://www.vie-publique.sn/assemblee-nationale/deputes">Vie publique Sénégal,
 *     Assemblée nationale, les députés</a>
 */
public final class SnNationalAssemblyProvider extends AbstractListProvider {

    private static final Logger log = LoggerFactory.getLogger(SnNationalAssemblyProvider.class);
    private static final String DEFAULT_URL =
            "https://www.vie-publique.sn/assemblee-nationale/deputes/_payload.json";
    private static final String DEPUTIES_KEY = "cms-assembly/deputies";
    private static final Set<String> WRAPPERS =
            Set.of(
                    "ShallowReactive",
                    "Reactive",
                    "Ref",
                    "ShallowRef",
                    "EmptyRef",
                    "EmptyShallowRef");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Creates a provider that reads the portal's deputies data file. */
    public SnNationalAssemblyProvider() {
        super(ListSource.SN_NATIONAL_ASSEMBLY, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the deputies data file
     * @param httpClient the HTTP client to use
     */
    public SnNationalAssemblyProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.SN_NATIONAL_ASSEMBLY,
                uri,
                "application/json",
                httpClient,
                Duration.ofSeconds(90));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        try {
            return parse(MAPPER.readTree(body));
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Senegal National Assembly JSON: " + e.getMessage(),
                    ListSource.SN_NATIONAL_ASSEMBLY,
                    e);
        }
    }

    /**
     * Builds the entities from the data file.
     *
     * @param payload the data file, a flat array
     * @return one entity per deputy
     */
    static List<SanctionedEntity> parse(JsonNode payload) {
        JsonNode answer = deputies(unflatten(payload));
        JsonNode items = answer.path("items");
        int total = answer.path("pagination").path("total").asInt(-1);
        if (total > items.size()) {
            log.warn(
                    "Senegal deputies file holds part of the list [items={}, total={}]",
                    items.size(),
                    total);
        }
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode d : items) {
            String id = text(d, "id");
            String given = text(d, "first_name");
            String family = text(d, "last_name");
            if (id == null || given == null || family == null || !seen.add(id)) {
                continue;
            }
            StringBuilder role = new StringBuilder("Member of the National Assembly of Senegal");
            JsonNode list = d.path("electoral_list");
            String listName = text(list, "name");
            if (listName != null) {
                role.append("; elected on the list: ").append(listName);
            }
            String constituency = text(list.path("constituency"), "name");
            if (constituency != null) {
                role.append("; constituency: ").append(constituency);
            }
            String party = text(list.path("coalition"), "name");
            if (party != null) {
                role.append("; party or coalition: ").append(party);
            }
            String group = text(d.path("group"), "name");
            if (group != null) {
                role.append("; parliamentary group: ").append(group);
            }
            LocalDate born = date(text(d, "birthdate"));
            String place = text(d, "birthplace");
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "sn-an-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.SN_NATIONAL_ASSEMBLY,
                            new NameInfo(
                                    given + " " + family,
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
                            List.of("SN"),
                            List.of(),
                            born == null ? List.of() : List.of(born),
                            place == null ? List.of() : List.of(place),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "SN-NATIONAL-ASSEMBLY",
                                            "Member of the National Assembly of Senegal",
                                            ListSource.SN_NATIONAL_ASSEMBLY)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            String gender = text(d, "gender");
            if ("M".equals(gender)) {
                entity = entity.withGender(Gender.MALE);
            } else if ("F".equals(gender)) {
                entity = entity.withGender(Gender.FEMALE);
            }
            entities.add(entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Senegal deputies file had no deputies; the file changed",
                    ListSource.SN_NATIONAL_ASSEMBLY);
        }
        return entities;
    }

    private static JsonNode deputies(JsonNode root) {
        for (Map.Entry<String, JsonNode> f : root.path("data").properties()) {
            if (f.getKey().startsWith(DEPUTIES_KEY)) {
                return f.getValue();
            }
        }
        throw new ListIngestionException(
                "Senegal deputies file has no deputies answer; the file changed",
                ListSource.SN_NATIONAL_ASSEMBLY);
    }

    /**
     * Rebuilds the tree from a Nuxt payload, a flat array whose first entry is the root and whose
     * objects and arrays hold indexes of other entries; a negative index stands for a missing value
     * and {@code ["ShallowReactive", i]} and similar wrappers stand for entry {@code i}.
     *
     * @param payload the flat array
     * @return the root of the tree
     */
    static JsonNode unflatten(JsonNode payload) {
        if (!payload.isArray() || payload.isEmpty()) {
            throw new ListIngestionException(
                    "Senegal deputies file is not a Nuxt payload; the file changed",
                    ListSource.SN_NATIONAL_ASSEMBLY);
        }
        return resolve(payload, 0, new HashMap<>(), 0);
    }

    private static JsonNode resolve(
            JsonNode payload, int index, Map<Integer, JsonNode> done, int depth) {
        if (index < 0 || index >= payload.size() || depth > 64) {
            return NullNode.getInstance();
        }
        JsonNode cached = done.get(index);
        if (cached != null) {
            return cached;
        }
        JsonNode v = payload.get(index);
        JsonNode result;
        if (v.isArray()) {
            if (!v.isEmpty() && v.get(0).isTextual()) {
                result =
                        WRAPPERS.contains(v.get(0).asText()) && v.size() > 1
                                ? resolve(payload, v.get(1).asInt(-1), done, depth + 1)
                                : NullNode.getInstance();
            } else {
                ArrayNode a = JsonNodeFactory.instance.arrayNode();
                for (JsonNode i : v) {
                    a.add(resolve(payload, i.asInt(-1), done, depth + 1));
                }
                result = a;
            }
        } else if (v.isObject()) {
            ObjectNode o = JsonNodeFactory.instance.objectNode();
            for (Map.Entry<String, JsonNode> f : v.properties()) {
                o.set(f.getKey(), resolve(payload, f.getValue().asInt(-1), done, depth + 1));
            }
            result = o;
        } else {
            result = v;
        }
        done.put(index, result);
        return result;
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
        if (v == null || v.isNull() || v.isContainerNode()) {
            return null;
        }
        String s = v.asText().strip().replaceAll("\\s+", " ");
        return s.isEmpty() ? null : s;
    }
}
