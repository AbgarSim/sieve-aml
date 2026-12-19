package dev.sieve.ingest.mgassembly;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityImage;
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
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Fetches the deputies of Madagascar's National Assembly from the Assembly's open data API, as
 * politically exposed persons.
 *
 * <p>The API ({@code /opendata/api/deputes/}) answers every deputy of the current legislature on
 * one page, in French, with family name, given names, gender, district, region, party,
 * parliamentary group and role in it, photo and a status: {@code ACTIVE}, {@code NOMINATED}, {@code
 * RESIGNED} or {@code DECEASED}. Deceased deputies are left out; resigned deputies are loaded as
 * former deputies. The export is published under the Licence Ouverte / Open Licence 2.0. Ids are
 * {@code mg-an-} plus the Assembly's deputy id. Tagged {@link RiskTopic#PEP}, so the public site
 * does not publish these records.
 *
 * @see <a href="https://assemblee-nationale.mg/">Assemblée Nationale de Madagascar</a>
 */
public final class MgNationalAssemblyProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://assemblee-nationale.mg/opendata/api/deputes/";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Creates a provider that reads the National Assembly open data API. */
    public MgNationalAssemblyProvider() {
        super(ListSource.MG_NATIONAL_ASSEMBLY, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the deputies URL
     * @param httpClient the HTTP client to use
     */
    public MgNationalAssemblyProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.MG_NATIONAL_ASSEMBLY,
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
                    "Failed to parse National Assembly JSON: " + e.getMessage(),
                    ListSource.MG_NATIONAL_ASSEMBLY,
                    e);
        }
    }

    /**
     * Builds the entities from the deputies answer.
     *
     * @param root the answer, with the deputies under {@code data}
     * @return one entity per deputy who has not died
     */
    static List<SanctionedEntity> parse(JsonNode root) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode m : root.path("data")) {
            String id = text(m, "id");
            String family = text(m, "nom");
            String given = text(m, "prenom");
            String status = text(m, "status");
            if (id == null || family == null || "DECEASED".equals(status) || !seen.add(id)) {
                continue;
            }
            StringBuilder role =
                    new StringBuilder(
                            "RESIGNED".equals(status)
                                    ? "Former deputy of the National Assembly (Madagascar)"
                                    : "Deputy of the National Assembly (Madagascar)");
            if (status != null && !"ACTIVE".equals(status) && !"RESIGNED".equals(status)) {
                role.append("; status: ").append(status);
            }
            String district = text(m, "district");
            if (district != null) {
                role.append("; district: ").append(district);
                String region = text(m, "region");
                if (region != null) {
                    role.append(" (").append(region).append(")");
                }
            }
            String party = text(m, "parti_politique");
            if (party != null) {
                role.append("; party: ").append(party);
            }
            JsonNode group = m.path("groupe_parlementaire");
            String groupName = text(group, "nom");
            if (groupName != null) {
                role.append("; group: ").append(groupName);
                String function = text(group, "fonction");
                if (function != null && !"Membre".equals(function)) {
                    role.append(" (").append(function).append(")");
                }
            }
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "mg-an-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.MG_NATIONAL_ASSEMBLY,
                            new NameInfo(
                                    given == null ? family : given + " " + family,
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
                            List.of("MG"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "MG-NATIONAL-ASSEMBLY",
                                            "Deputy of the National Assembly of Madagascar",
                                            ListSource.MG_NATIONAL_ASSEMBLY)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            String gender = text(m, "genre");
            if ("Masculin".equalsIgnoreCase(gender)) {
                entity = entity.withGender(Gender.MALE);
            } else if ("Feminin".equalsIgnoreCase(gender) || "Féminin".equalsIgnoreCase(gender)) {
                entity = entity.withGender(Gender.FEMALE);
            }
            String photo = text(m, "photo_url");
            if (photo != null && photo.startsWith("https://")) {
                entity =
                        entity.withImages(
                                List.of(
                                        new EntityImage(
                                                photo,
                                                null,
                                                "https://assemblee-nationale.mg/",
                                                "Assemblée Nationale de Madagascar",
                                                null)));
            }
            entities.add(entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "National Assembly API answered no deputies; the API changed",
                    ListSource.MG_NATIONAL_ASSEMBLY);
        }
        return entities;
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
