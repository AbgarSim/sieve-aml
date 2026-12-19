package dev.sieve.ingest.mnkhural;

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
 * Fetches the members of Mongolia's parliament, the State Great Khural (Улсын Их Хурал), from the
 * parliament's members API, as politically exposed persons.
 *
 * <p>The API ({@code /api/parliament/members/}) answers {@code members}, one record per sitting
 * member with given name ({@code first_name}), patronymic ({@code last_name}), party, photo and
 * positions. Positions in the parliament itself (unit type {@code PARLIAMENT}) other than plain
 * membership, such as chair or vice-chair, are kept as the member's office, in Mongolian as
 * published; committee seats are not read. Names are in Cyrillic and kept as written, given name
 * first. Ids are {@code mn-mp-} plus the API's member id. Tagged {@link RiskTopic#PEP}, so the
 * public site does not publish these records.
 *
 * @see <a href="https://parliament.mn/">State Great Khural of Mongolia</a>
 */
public final class MnStateGreatKhuralProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://parliament.mn/api/parliament/members/";
    private static final String MEMBERSHIP = "Гишүүн";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Creates a provider that reads the parliament's members API. */
    public MnStateGreatKhuralProvider() {
        super(ListSource.MN_STATE_GREAT_KHURAL, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the members URL
     * @param httpClient the HTTP client to use
     */
    public MnStateGreatKhuralProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.MN_STATE_GREAT_KHURAL,
                uri,
                "application/json",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        try {
            return parse(MAPPER.readTree(body));
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse State Great Khural JSON: " + e.getMessage(),
                    ListSource.MN_STATE_GREAT_KHURAL,
                    e);
        }
    }

    /**
     * Builds the entities from the members answer.
     *
     * @param root the answer, with the members under {@code members}
     * @return one entity per member
     * @throws ListIngestionException if the answer holds no members
     */
    static List<SanctionedEntity> parse(JsonNode root) throws ListIngestionException {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode m : root.path("members")) {
            String id = text(m, "id");
            String given = text(m, "first_name");
            String patronymic = text(m, "last_name");
            if (id == null || given == null || !seen.add(id)) {
                continue;
            }
            String full = patronymic == null ? given : given + " " + patronymic;
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "mn-mp-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.MN_STATE_GREAT_KHURAL,
                            new NameInfo(
                                    full,
                                    given,
                                    patronymic,
                                    null,
                                    null,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.CYRILLIC),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of("MN"),
                            List.of(),
                            List.of(),
                            List.of(),
                            remarks(m),
                            List.of(
                                    new SanctionsProgram(
                                            "MN-KHURAL",
                                            "Member of the State Great Khural of Mongolia",
                                            ListSource.MN_STATE_GREAT_KHURAL)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            String image = text(m, "profile_image");
            if (image != null && image.startsWith("https://")) {
                entity =
                        entity.withImages(
                                List.of(
                                        new EntityImage(
                                                image,
                                                null,
                                                "https://parliament.mn/",
                                                "State Great Khural of Mongolia",
                                                null)));
            }
            entities.add(entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "State Great Khural API answered no members; the API changed",
                    ListSource.MN_STATE_GREAT_KHURAL);
        }
        return entities;
    }

    private static String remarks(JsonNode m) {
        StringBuilder role = new StringBuilder("Member of the State Great Khural of Mongolia");
        List<String> offices = new ArrayList<>();
        String since = null;
        for (JsonNode p : m.path("positions")) {
            if (!"PARLIAMENT".equals(text(p, "unit_type"))) {
                continue;
            }
            String name = text(p, "name");
            if (MEMBERSHIP.equals(name)) {
                since = text(p, "start_date");
            } else if (name != null && !offices.contains(name)) {
                offices.add(name);
            }
        }
        if (!offices.isEmpty()) {
            role.append("; office: ").append(String.join(", ", offices));
        }
        String party = text(m.path("party"), "name");
        if (party != null) {
            role.append("; party: ").append(party);
        }
        if (since != null) {
            role.append("; since ").append(since);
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
