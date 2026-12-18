package dev.sieve.ingest.eeriigikogu;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Fetches the members of Estonia's parliament, the Riigikogu, from the Riigikogu's open data API,
 * as politically exposed persons.
 *
 * <p>The API ({@code /api/plenary-members?lang=EN}) lists the sitting members with date of birth,
 * gender, plenary role and faction memberships. The current faction is the one whose membership
 * belongs to the current composition and has no end date. Contact fields are not read. Ids are
 * {@code ee-mp-} plus the Riigikogu's person uuid. Tagged {@link RiskTopic#PEP}, so the public site
 * does not publish these records.
 *
 * @see <a href="https://api.riigikogu.ee/swagger-ui.html">Riigikogu open data API</a>
 */
public final class EeRiigikoguProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://api.riigikogu.ee/api/plenary-members?lang=EN";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Creates a provider that reads the Riigikogu open data API. */
    public EeRiigikoguProvider() {
        super(ListSource.EE_RIIGIKOGU, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the plenary members URL
     * @param httpClient the HTTP client to use
     */
    public EeRiigikoguProvider(URI uri, HttpClient httpClient) {
        super(ListSource.EE_RIIGIKOGU, uri, "application/json", httpClient, Duration.ofSeconds(90));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        try {
            return parse(MAPPER.readTree(body));
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Riigikogu JSON: " + e.getMessage(),
                    ListSource.EE_RIIGIKOGU,
                    e);
        }
    }

    /**
     * Builds the entities from the plenary members answer.
     *
     * @param root the answer, an array of members
     * @return one entity per member
     */
    static List<SanctionedEntity> parse(JsonNode root) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode m : root) {
            String id = text(m, "uuid");
            String first = text(m, "firstName");
            String last = text(m, "lastName");
            String full = text(m, "fullName");
            if (full == null && first != null && last != null) {
                full = first + " " + last;
            }
            if (id == null || full == null || !seen.add(id)) {
                continue;
            }
            JsonNode plenary = m.path("plenaryMembership");
            String title = text(plenary.path("jobTitle"), "value");
            StringBuilder role =
                    new StringBuilder(title != null ? title : "Member of the Riigikogu")
                            .append(" (Estonia)");
            String faction = faction(m, plenary.path("membershipNumber").asInt(-1));
            if (faction != null) {
                role.append("; faction: ").append(faction);
            }
            String since = text(plenary, "startDate");
            if (since != null) {
                role.append("; since ").append(since);
            }
            LocalDate born = date(text(m, "dateOfBirth"));
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "ee-mp-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.EE_RIIGIKOGU,
                            new NameInfo(
                                    full,
                                    first,
                                    last,
                                    null,
                                    null,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of("EE"),
                            List.of(),
                            born == null ? List.of() : List.of(born),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "EE-RIIGIKOGU",
                                            "Member of the Riigikogu of Estonia",
                                            ListSource.EE_RIIGIKOGU)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            JsonNode g = m.path("gender");
            String sex = g.isObject() ? text(g, "code") : text(m, "gender");
            entities.add(
                    "MALE".equalsIgnoreCase(sex)
                            ? entity.withGender(Gender.MALE)
                            : "FEMALE".equalsIgnoreCase(sex)
                                    ? entity.withGender(Gender.FEMALE)
                                    : entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Riigikogu API answered no members; the API changed", ListSource.EE_RIIGIKOGU);
        }
        return entities;
    }

    private static String faction(JsonNode m, int composition) {
        for (JsonNode f : m.path("factions")) {
            JsonNode ms = f.path("membership");
            if (ms.path("membershipNumber").asInt(-2) == composition
                    && (ms.get("endDate") == null || ms.get("endDate").isNull())) {
                return text(f, "name");
            }
        }
        return null;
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
        String s = v.asText().strip();
        return s.isEmpty() ? null : s;
    }
}
