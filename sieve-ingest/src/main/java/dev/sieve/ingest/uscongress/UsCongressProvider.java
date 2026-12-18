package dev.sieve.ingest.uscongress;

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
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Fetches the current members of the US Congress, Senate and House of Representatives, from the
 * public-domain {@code congress-legislators} data set, as politically exposed persons.
 *
 * <p>The {@code unitedstates/congress-legislators} project publishes {@code
 * legislators-current.json}: one object per sitting member with the Bioguide id, name parts,
 * birthday, gender and every term (chamber, state, district, party, start and end). The provider
 * reads the file in one request and describes each member by the latest term. Ids are {@code
 * us-congress-} plus the Bioguide id. The data is dedicated to the public domain (CC0). Tagged
 * {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://github.com/unitedstates/congress-legislators">congress-legislators</a>
 */
public final class UsCongressProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://unitedstates.github.io/congress-legislators/legislators-current.json";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Creates a provider that reads the congress-legislators current file. */
    public UsCongressProvider() {
        super(ListSource.US_CONGRESS, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the current-legislators JSON file
     * @param httpClient the HTTP client to use
     */
    public UsCongressProvider(URI uri, HttpClient httpClient) {
        super(ListSource.US_CONGRESS, uri, "application/json", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        try {
            return parse(MAPPER.readTree(body));
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse the congress-legislators JSON: " + e.getMessage(),
                    ListSource.US_CONGRESS,
                    e);
        }
    }

    /**
     * Builds the entities from the current-legislators array.
     *
     * @param root the JSON array
     * @return one entity per member
     */
    static List<SanctionedEntity> parse(JsonNode root) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode m : root) {
            String bioguide = text(m.path("id"), "bioguide");
            if (bioguide == null || !seen.add(bioguide)) {
                continue;
            }
            SanctionedEntity e = entity(bioguide, m);
            if (e != null) {
                entities.add(e);
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "congress-legislators file held no members; the format changed",
                    ListSource.US_CONGRESS);
        }
        return entities;
    }

    private static SanctionedEntity entity(String bioguide, JsonNode m) {
        JsonNode n = m.path("name");
        String first = text(n, "first");
        String last = text(n, "last");
        String full = text(n, "official_full");
        if (full == null && first != null && last != null) {
            full = first + " " + last;
        }
        if (full == null) {
            return null;
        }
        List<NameInfo> aliases = new ArrayList<>();
        String nickname = text(n, "nickname");
        if (nickname != null && last != null) {
            aliases.add(name(nickname + " " + last, nickname, last, NameType.AKA));
        }
        String middle = text(n, "middle");
        if (middle != null && first != null && last != null) {
            String withMiddle = first + " " + middle + " " + last;
            if (!withMiddle.equalsIgnoreCase(full)) {
                aliases.add(name(withMiddle, first, last, NameType.AKA));
            }
        }

        JsonNode terms = m.path("terms");
        JsonNode term = terms.isArray() && !terms.isEmpty() ? terms.get(terms.size() - 1) : null;
        boolean senate = term != null && "sen".equals(text(term, "type"));
        String state = term == null ? null : text(term, "state");
        StringBuilder role =
                new StringBuilder(
                        senate ? "US Senator" : "Member of the US House of Representatives");
        if (state != null) {
            role.append(senate ? " for " : ", ").append(state);
            String district = text(term, "district");
            if (!senate && district != null) {
                role.append(" district ").append("0".equals(district) ? "at-large" : district);
            }
        }
        String party = term == null ? null : text(term, "party");
        if (party != null) {
            role.append("; party: ").append(party);
        }
        LocalDate start = term == null ? null : date(text(term, "start"));
        if (start != null) {
            role.append("; term from ").append(start);
            LocalDate end = date(text(term, "end"));
            if (end != null) {
                role.append(" to ").append(end);
            }
        }
        LocalDate born = date(text(m.path("bio"), "birthday"));
        SanctionedEntity entity =
                new SanctionedEntity(
                        "us-congress-" + bioguide,
                        EntityType.INDIVIDUAL,
                        ListSource.US_CONGRESS,
                        name(full, first, last, NameType.PRIMARY),
                        aliases,
                        List.of(),
                        List.of(),
                        List.of("US"),
                        List.of(),
                        born == null ? List.of() : List.of(born),
                        List.of(),
                        role.toString(),
                        List.of(
                                new SanctionsProgram(
                                        senate ? "US-SENATE" : "US-HOUSE",
                                        senate
                                                ? "United States Senate"
                                                : "United States House of Representatives",
                                        ListSource.US_CONGRESS)),
                        start == null ? null : start.atStartOfDay(ZoneOffset.UTC).toInstant(),
                        Instant.now(),
                        Set.of(RiskTopic.PEP),
                        List.of());
        String gender = text(m.path("bio"), "gender");
        if ("M".equals(gender)) {
            return entity.withGender(Gender.MALE);
        }
        if ("F".equals(gender)) {
            return entity.withGender(Gender.FEMALE);
        }
        return entity;
    }

    private static NameInfo name(String full, String given, String family, NameType type) {
        return new NameInfo(
                full, given, family, null, null, type, NameStrength.STRONG, ScriptType.LATIN);
    }

    private static LocalDate date(String value) {
        if (value == null || value.length() < 10) {
            return null;
        }
        try {
            return LocalDate.parse(value.substring(0, 10));
        } catch (DateTimeException e) {
            return null;
        }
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
