package dev.sieve.ingest.ruduma;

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
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Fetches the deputies of the State Duma of the Russian Federation from the Duma's data file
 * ({@code data.json}, the file behind the Duma website's lists), as politically exposed persons.
 *
 * <p>The file's {@code persons} array holds the sitting deputies, deputies of earlier convocations
 * who now work in the Duma's staff, and staff members. A person is loaded when one of their faction
 * memberships is marked {@code actual} for the convocation named in {@code last_convocation}; on 20
 * December 2026 that was the ninth convocation with 450 deputies. Names are in Cyrillic as
 * published (family name, given name, patronymic). The remarks carry the Duma's own one-line
 * description of the deputy (how they were elected, or their office), the faction, the region and
 * the committee and commission posts (a trailing comma in the region is dropped). The photos are
 * served over plain HTTP and are not kept. Ids are {@code ru-duma-} plus the Duma's person id.
 * Tagged {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="http://duma.gov.ru/duma/deputies/">State Duma of the Federal Assembly of the
 *     Russian Federation, deputies</a>
 */
public final class RuStateDumaProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "http://duma.gov.ru/data.json";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Creates a provider that reads the Duma's data file. */
    public RuStateDumaProvider() {
        super(ListSource.RU_STATE_DUMA, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the data file
     * @param httpClient the HTTP client to use
     */
    public RuStateDumaProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.RU_STATE_DUMA,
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
                    "Failed to parse State Duma JSON: " + e.getMessage(),
                    ListSource.RU_STATE_DUMA,
                    e);
        }
    }

    /**
     * Builds the entities from the data file.
     *
     * @param root the data file
     * @return one entity per deputy of the current convocation
     */
    static List<SanctionedEntity> parse(JsonNode root) {
        JsonNode convocation = root.path("last_convocation");
        if (!convocation.canConvertToInt()) {
            throw new ListIngestionException(
                    "State Duma data file has no last_convocation; the file changed",
                    ListSource.RU_STATE_DUMA);
        }
        int current = convocation.asInt();
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode p : root.path("persons")) {
            String id = text(p, "id");
            String family = text(p, "last_name");
            String given = text(p, "first_name");
            JsonNode faction = currentFaction(p, current);
            if (id == null || family == null || given == null || faction == null) {
                continue;
            }
            if (!seen.add(id)) {
                continue;
            }
            String middle = text(p, "second_name");
            String full = text(p, "title");
            if (full == null) {
                full = family + " " + given + (middle == null ? "" : " " + middle);
            }
            StringBuilder role =
                    new StringBuilder("Deputy of the State Duma of Russia (convocation ")
                            .append(current)
                            .append(')');
            String lead = text(p, "lead");
            if (lead != null) {
                role.append("; ").append(lead);
            }
            String factionTitle = text(faction, "org_title");
            if (factionTitle != null) {
                role.append("; faction: ").append(factionTitle);
            }
            String region = text(faction, "regions_title");
            if (region != null && region.endsWith(",")) {
                region = region.substring(0, region.length() - 1).strip();
            }
            if (region != null && !region.isEmpty()) {
                role.append("; region: ").append(region);
            }
            List<String> posts = new ArrayList<>();
            for (JsonNode c : p.path("commission_positions")) {
                String org = text(c, "org_title");
                String position = text(c, "position_text");
                if (org != null) {
                    posts.add(position == null ? org : position + ", " + org);
                }
            }
            if (!posts.isEmpty()) {
                role.append("; posts: ").append(String.join("; ", posts));
            }
            entities.add(
                    new SanctionedEntity(
                            "ru-duma-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.RU_STATE_DUMA,
                            new NameInfo(
                                    full,
                                    given,
                                    family,
                                    middle,
                                    null,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.CYRILLIC),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of("RU"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "RU-STATE-DUMA",
                                            "Deputy of the State Duma of Russia",
                                            ListSource.RU_STATE_DUMA)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "State Duma data file had no deputies of the current convocation; the file"
                            + " changed",
                    ListSource.RU_STATE_DUMA);
        }
        return entities;
    }

    private static JsonNode currentFaction(JsonNode person, int convocation) {
        for (JsonNode f : person.path("fraction_positions")) {
            if (f.path("actual").asBoolean(false)
                    && f.path("convocation").asInt(-1) == convocation) {
                return f;
            }
        }
        return null;
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull() || v.isContainerNode()) {
            return null;
        }
        String s = v.asText().replace('\u00a0', ' ').strip().replaceAll("\\s+", " ");
        return s.isEmpty() ? null : s;
    }
}
