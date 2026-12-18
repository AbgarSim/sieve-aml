package dev.sieve.ingest.seriksdag;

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
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Fetches the serving members of the Swedish Riksdag from the Riksdag's open data service, as
 * politically exposed persons.
 *
 * <p>The person list ({@code personlista}) answers everyone serving in the Riksdag today, deputies
 * standing in for ministers and the Speaker's deputies included, with name in use, family name,
 * year of birth, gender, party and constituency. The service gives the year of birth only, so it
 * goes into the remarks rather than the date of birth. Ids are {@code se-mp-} plus the Riksdag's
 * person id ({@code intressent_id}). Tagged {@link RiskTopic#PEP}, so the public site does not
 * publish these records.
 *
 * @see <a href="https://data.riksdagen.se/">Riksdagens öppna data</a>
 */
public final class SeRiksdagProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://data.riksdagen.se/personlista/?utformat=json";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Creates a provider that reads the Riksdag person list. */
    public SeRiksdagProvider() {
        super(ListSource.SE_RIKSDAG, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the person list
     * @param httpClient the HTTP client to use
     */
    public SeRiksdagProvider(URI uri, HttpClient httpClient) {
        super(ListSource.SE_RIKSDAG, uri, "application/json", httpClient, Duration.ofSeconds(90));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        try {
            return parse(MAPPER.readTree(body));
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Riksdag JSON: " + e.getMessage(), ListSource.SE_RIKSDAG, e);
        }
    }

    /**
     * Builds the entities from the person list.
     *
     * @param root the parsed list
     * @return one entity per serving member
     */
    static List<SanctionedEntity> parse(JsonNode root) {
        JsonNode people = root.path("personlista").path("person");
        if (people.isObject()) {
            people = MAPPER.createArrayNode().add(people);
        }
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode p : people) {
            String id = text(p, "intressent_id");
            String given = text(p, "tilltalsnamn");
            String family = text(p, "efternamn");
            String status = text(p, "status");
            if (id == null || given == null || family == null || !seen.add(id)) {
                continue;
            }
            if (status != null && !status.toLowerCase().contains("tjänstgörande")) {
                continue;
            }
            StringBuilder role = new StringBuilder("Member of the Riksdag of Sweden");
            if (status != null) {
                role.append(" (").append(status).append(')');
            }
            String constituency = text(p, "valkrets");
            if (constituency != null) {
                role.append(" for ").append(constituency);
            }
            String party = text(p, "parti");
            if (party != null) {
                role.append("; party: ").append(party);
            }
            String year = text(p, "fodd_ar");
            if (year != null && year.matches("\\d{4}")) {
                role.append("; born ").append(year);
            }
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "se-mp-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.SE_RIKSDAG,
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
                            List.of("SE"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "SE-RIKSDAG",
                                            "Member of the Riksdag of Sweden",
                                            ListSource.SE_RIKSDAG)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            String sex = text(p, "kon");
            entities.add(
                    "man".equals(sex)
                            ? entity.withGender(Gender.MALE)
                            : "kvinna".equals(sex) ? entity.withGender(Gender.FEMALE) : entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Riksdag person list answered no serving members; the service changed",
                    ListSource.SE_RIKSDAG);
        }
        return entities;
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
