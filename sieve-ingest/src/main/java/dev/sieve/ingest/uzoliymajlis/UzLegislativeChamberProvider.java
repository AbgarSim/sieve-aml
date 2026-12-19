package dev.sieve.ingest.uzoliymajlis;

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
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Fetches the deputies of the Legislative Chamber (Qonunchilik palatasi) of Uzbekistan's Oliy
 * Majlis from the Chamber's website API, as politically exposed persons.
 *
 * <p>The API ({@code /api/v1/structure/deputy/list/}) lists the sitting deputies in Uzbek (Latin
 * script) with first name, patronymic, family name, photo, committee, party faction, electoral
 * district for deputies elected in one, and the post they hold ({@code work_place}). Assistants'
 * telephone numbers are not read. Ids are {@code uz-lc-} plus the Chamber's deputy id. Tagged
 * {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://parliament.gov.uz/">Legislative Chamber of the Oliy Majlis</a>
 */
public final class UzLegislativeChamberProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://parliament.gov.uz/api/v1/structure/deputy/list/";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Creates a provider that reads the Legislative Chamber deputies API. */
    public UzLegislativeChamberProvider() {
        super(ListSource.UZ_LEGISLATIVE_CHAMBER, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the deputies URL
     * @param httpClient the HTTP client to use
     */
    public UzLegislativeChamberProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.UZ_LEGISLATIVE_CHAMBER,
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
                    "Failed to parse Legislative Chamber JSON: " + e.getMessage(),
                    ListSource.UZ_LEGISLATIVE_CHAMBER,
                    e);
        }
    }

    /**
     * Builds the entities from the deputies answer.
     *
     * @param root the answer, an array of deputies
     * @return one entity per deputy
     */
    static List<SanctionedEntity> parse(JsonNode root) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode m : root) {
            String id = text(m, "id");
            String first = text(m, "first_name");
            String last = text(m, "last_name");
            if (id == null || first == null || last == null || !seen.add(id)) {
                continue;
            }
            String patronymic = text(m, "middle_name");
            StringBuilder role =
                    new StringBuilder(
                            "Deputy of the Legislative Chamber of the Oliy Majlis (Uzbekistan)");
            String post = text(m, "work_place");
            if (post != null) {
                role.append("; ").append(post);
            }
            String faction = text(m.path("fraction"), "title");
            if (faction != null) {
                role.append("; faction: ").append(faction);
            }
            String committee = text(m.path("committee"), "title");
            if (committee != null) {
                role.append("; committee: ").append(committee);
            }
            String district = text(m.path("okrug"), "title");
            if (district != null) {
                role.append("; district: ").append(district);
            }
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "uz-lc-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.UZ_LEGISLATIVE_CHAMBER,
                            new NameInfo(
                                    patronymic == null
                                            ? first + " " + last
                                            : first + " " + patronymic + " " + last,
                                    first,
                                    last,
                                    patronymic,
                                    null,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of("UZ"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "UZ-LEGISLATIVE-CHAMBER",
                                            "Deputy of the Legislative Chamber of Uzbekistan",
                                            ListSource.UZ_LEGISLATIVE_CHAMBER)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            String photo = text(m, "image");
            if (photo != null && photo.startsWith("https://")) {
                entity =
                        entity.withImages(
                                List.of(
                                        new EntityImage(
                                                photo,
                                                null,
                                                "https://parliament.gov.uz/",
                                                "Oliy Majlis Qonunchilik palatasi",
                                                null)));
            }
            entities.add(entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Legislative Chamber API answered no deputies; the API changed",
                    ListSource.UZ_LEGISLATIVE_CHAMBER);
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
