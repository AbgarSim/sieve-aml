package dev.sieve.ingest.hncongreso;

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
 * Fetches the deputies of Honduras's National Congress, with their alternates, from the Congress's
 * deputies API, as politically exposed persons.
 *
 * <p>The API ({@code /api/matizzo/diputados}) answers {@code data.diputados}, one record per deputy
 * or alternate (suplente) of the sitting Congress, with display name, department, party and role;
 * members of the board (president, vice-presidents, secretaries) carry their office as the role.
 * Records the API marks inactive are skipped. The national identity number, email and photo link
 * (which is built from the identity number) are not read. Names are kept as written, given names
 * first. Ids are {@code hn-dip-} plus the API's {@code userId}. Tagged {@link RiskTopic#PEP}, so
 * the public site does not publish these records.
 *
 * @see <a href="https://congresonacional.hn/">Congreso Nacional de Honduras</a>
 */
public final class HnCongresoProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://congresonacional.hn/api/matizzo/diputados";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Creates a provider that reads the Congress's deputies API. */
    public HnCongresoProvider() {
        super(ListSource.HN_CONGRESO, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the deputies URL
     * @param httpClient the HTTP client to use
     */
    public HnCongresoProvider(URI uri, HttpClient httpClient) {
        super(ListSource.HN_CONGRESO, uri, "application/json", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        try {
            return parse(MAPPER.readTree(body));
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Honduras Congress JSON: " + e.getMessage(),
                    ListSource.HN_CONGRESO,
                    e);
        }
    }

    /**
     * Builds the entities from the deputies answer.
     *
     * @param root the answer, with the deputies under {@code data.diputados}
     * @return one entity per active deputy or alternate
     * @throws ListIngestionException if the answer holds no deputies
     */
    static List<SanctionedEntity> parse(JsonNode root) throws ListIngestionException {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode m : root.path("data").path("diputados")) {
            String id = text(m, "userId");
            String name = text(m, "displayName");
            if (name == null && text(m, "name") != null && text(m, "lastname") != null) {
                name = text(m, "name") + " " + text(m, "lastname");
            }
            if (id == null
                    || name == null
                    || !m.path("isActive").asBoolean(true)
                    || !seen.add(id)) {
                continue;
            }
            entities.add(
                    new SanctionedEntity(
                            "hn-dip-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.HN_CONGRESO,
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
                            List.of("HN"),
                            List.of(),
                            List.of(),
                            List.of(),
                            remarks(m),
                            List.of(
                                    new SanctionsProgram(
                                            "HN-CONGRESO",
                                            "Member of the National Congress of Honduras",
                                            ListSource.HN_CONGRESO)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Honduras Congress API answered no deputies; the API changed",
                    ListSource.HN_CONGRESO);
        }
        return entities;
    }

    private static String remarks(JsonNode m) {
        String code = text(m, "role");
        String office = text(m, "roleCompleto");
        StringBuilder role =
                new StringBuilder("SU".equalsIgnoreCase(code) ? "Alternate deputy" : "Deputy")
                        .append(", National Congress of Honduras");
        if (office != null && !"SU".equalsIgnoreCase(code) && !"D".equalsIgnoreCase(code)) {
            role.append("; board: ").append(office);
        }
        String department = text(m, "departamento");
        if (department != null) {
            role.append("; department: ").append(department);
        }
        String party = text(m.path("party"), "name");
        if (party != null) {
            role.append("; party: ").append(party);
        }
        return role.toString();
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull() || v.isContainerNode()) {
            return null;
        }
        String s = v.asText().replaceAll("\\s+", " ").strip();
        return s.isEmpty() ? null : s;
    }
}
