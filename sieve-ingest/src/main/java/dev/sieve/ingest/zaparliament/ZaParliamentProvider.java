package dev.sieve.ingest.zaparliament;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import dev.sieve.ingest.HttpClientFactory;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Fetches the sitting members of South Africa's Parliament, the National Assembly and the National
 * Council of Provinces, from the People's Assembly Popolo JSON export, as politically exposed
 * persons.
 *
 * <p>People's Assembly, run by the Parliamentary Monitoring Group, publishes every person it tracks
 * with their memberships of Parliament, provincial legislatures, committees and parties in one
 * Popolo file (about 70 MB). The provider reads the organisations and persons arrays as a stream,
 * keeps the people with a membership of either house that has started and not ended, and adds their
 * party, province (for NCOP delegates), office in the house, other names, date of birth and gender.
 * Contact details, interests registers and identity numbers in the file are not read. Ids are
 * {@code za-mp-} plus the People's Assembly person number. Tagged {@link RiskTopic#PEP}, so the
 * public site does not publish these records.
 *
 * @see <a href="https://www.pa.org.za/">People's Assembly</a>
 */
public final class ZaParliamentProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://pa.org.za/media_root/popolo_json/pombola.json";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String NATIONAL_ASSEMBLY = "National Assembly";
    private static final String NCOP = "National Council of Provinces";
    private static final Set<String> PLAIN_ROLES = Set.of("Member", "Delegate", "Member-elect");

    /** Creates a provider that reads the People's Assembly Popolo export. */
    public ZaParliamentProvider() {
        this(
                URI.create(DEFAULT_URL),
                HttpClientFactory.createTrustAllClient(Duration.ofSeconds(30)));
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the export URL
     * @param httpClient the HTTP client to use
     */
    public ZaParliamentProvider(URI uri, HttpClient httpClient) {
        super(ListSource.ZA_PARLIAMENT, uri, "application/json", httpClient, Duration.ofMinutes(5));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(body, LocalDate.now(ZoneOffset.UTC));
    }

    /**
     * Builds the entities from the export.
     *
     * @param body the Popolo JSON export
     * @param today the day against which memberships count as current
     * @return one entity per sitting member of either house
     * @throws ListIngestionException if the export cannot be read or holds no sitting member
     */
    static List<SanctionedEntity> parse(byte[] body, LocalDate today)
            throws ListIngestionException {
        Map<String, JsonNode> organisations = new HashMap<>();
        List<JsonNode> persons = new ArrayList<>();
        try (JsonParser p = MAPPER.getFactory().createParser(body)) {
            if (p.nextToken() != JsonToken.START_OBJECT) {
                throw new ListIngestionException(
                        "People's Assembly export is not a JSON object", ListSource.ZA_PARLIAMENT);
            }
            while (p.nextToken() == JsonToken.FIELD_NAME) {
                String field = p.currentName();
                JsonToken value = p.nextToken();
                if (value == JsonToken.START_ARRAY && "organizations".equals(field)) {
                    while (p.nextToken() == JsonToken.START_OBJECT) {
                        JsonNode o = MAPPER.readTree(p);
                        String id = text(o, "id");
                        if (id != null) {
                            organisations.put(id, o);
                        }
                    }
                } else if (value == JsonToken.START_ARRAY && "persons".equals(field)) {
                    while (p.nextToken() == JsonToken.START_OBJECT) {
                        JsonNode person = MAPPER.readTree(p);
                        if (mayBeSitting(person, organisations, today)) {
                            persons.add(trim(person));
                        }
                    }
                } else {
                    p.skipChildren();
                }
            }
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse People's Assembly JSON: " + e.getMessage(),
                    ListSource.ZA_PARLIAMENT,
                    e);
        }
        List<SanctionedEntity> entities = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (JsonNode person : persons) {
            SanctionedEntity entity = entity(person, organisations, today);
            if (entity != null && seen.add(entity.id())) {
                entities.add(entity);
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "People's Assembly export had no sitting members; the export changed",
                    ListSource.ZA_PARLIAMENT);
        }
        return entities;
    }

    private static SanctionedEntity entity(
            JsonNode person, Map<String, JsonNode> organisations, LocalDate today) {
        String personId = text(person, "id");
        String fullName = text(person, "name");
        if (personId == null || fullName == null || text(person, "death_date") != null) {
            return null;
        }
        Map<String, Seat> seats = new LinkedHashMap<>();
        Set<String> parties = new LinkedHashSet<>();
        for (JsonNode m : person.path("memberships")) {
            if (!current(m, today)) {
                continue;
            }
            JsonNode org = organisations.get(text(m, "organization_id"));
            if (org == null) {
                continue;
            }
            String orgName = text(org, "name");
            String classification = text(org, "classification");
            if ("Party".equals(classification) && orgName != null) {
                parties.add(orgName);
            } else if ("Parliament".equals(classification)
                    && (NATIONAL_ASSEMBLY.equals(orgName) || NCOP.equals(orgName))) {
                Seat seat = seats.computeIfAbsent(orgName, k -> new Seat());
                String role = text(m, "role");
                if (role != null && !PLAIN_ROLES.contains(role)) {
                    seat.offices.add(role);
                }
                String area = text(m.path("area"), "name");
                if (area != null && seat.province == null) {
                    seat.province = area;
                }
                LocalDate start = date(text(m, "start_date"));
                if (start != null && (seat.since == null || start.isBefore(seat.since))) {
                    seat.since = start;
                }
            }
        }
        if (seats.isEmpty()) {
            return null;
        }
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, Seat> e : seats.entrySet()) {
            Seat seat = e.getValue();
            StringBuilder s =
                    new StringBuilder(
                            NATIONAL_ASSEMBLY.equals(e.getKey())
                                    ? "Member of the National Assembly of South Africa"
                                    : "Delegate to the National Council of Provinces of South"
                                            + " Africa");
            if (seat.province != null) {
                s.append(" for ").append(seat.province);
            }
            if (!seat.offices.isEmpty()) {
                s.append(" (").append(String.join(", ", seat.offices)).append(')');
            }
            if (seat.since != null) {
                s.append(" since ").append(seat.since);
            }
            parts.add(s.toString());
        }
        if (!parties.isEmpty()) {
            parts.add("party: " + String.join(", ", parties));
        }
        String given = text(person, "given_name");
        String family = text(person, "family_name");
        List<NameInfo> aliases = new ArrayList<>();
        Set<String> names = new LinkedHashSet<>();
        names.add(fullName);
        for (JsonNode other : person.path("other_names")) {
            String alias = text(other, "name");
            if (alias != null && names.add(alias)) {
                aliases.add(
                        new NameInfo(
                                alias,
                                null,
                                null,
                                null,
                                null,
                                NameType.AKA,
                                NameStrength.STRONG,
                                ScriptType.LATIN));
            }
        }
        LocalDate born = date(text(person, "birth_date"));
        boolean na = seats.containsKey(NATIONAL_ASSEMBLY);
        SanctionedEntity entity =
                new SanctionedEntity(
                        "za-mp-" + personId.substring(personId.indexOf(':') + 1),
                        EntityType.INDIVIDUAL,
                        ListSource.ZA_PARLIAMENT,
                        new NameInfo(
                                fullName,
                                given,
                                family,
                                null,
                                text(person, "honorific_prefix"),
                                NameType.PRIMARY,
                                NameStrength.STRONG,
                                ScriptType.LATIN),
                        aliases,
                        List.of(),
                        List.of(),
                        List.of("ZA"),
                        List.of(),
                        born == null ? List.of() : List.of(born),
                        List.of(),
                        String.join("; ", parts),
                        List.of(
                                new SanctionsProgram(
                                        na ? "ZA-NA" : "ZA-NCOP",
                                        na
                                                ? "Member of the National Assembly of South Africa"
                                                : "Delegate to the National Council of Provinces"
                                                        + " of South Africa",
                                        ListSource.ZA_PARLIAMENT)),
                        null,
                        Instant.now(),
                        Set.of(RiskTopic.PEP),
                        List.of());
        String gender = text(person, "gender");
        if ("male".equalsIgnoreCase(gender)) {
            return entity.withGender(Gender.MALE);
        }
        if ("female".equalsIgnoreCase(gender)) {
            return entity.withGender(Gender.FEMALE);
        }
        return entity;
    }

    /**
     * Whether a person may hold a seat: a current membership of a house, or, when the export put
     * the organisations after the persons, any current membership.
     */
    private static boolean mayBeSitting(
            JsonNode person, Map<String, JsonNode> organisations, LocalDate today) {
        if (person.hasNonNull("death_date")) {
            return false;
        }
        for (JsonNode m : person.path("memberships")) {
            if (!current(m, today)) {
                continue;
            }
            if (organisations.isEmpty()) {
                return true;
            }
            JsonNode org = organisations.get(text(m, "organization_id"));
            if (org != null && "Parliament".equals(text(org, "classification"))) {
                return true;
            }
        }
        return false;
    }

    private static boolean current(JsonNode membership, LocalDate today) {
        LocalDate start = date(text(membership, "start_date"));
        LocalDate end = date(text(membership, "end_date"));
        if (text(membership, "end_date") != null && end == null) {
            return false;
        }
        return (start == null || !start.isAfter(today)) && (end == null || !end.isBefore(today));
    }

    private static JsonNode trim(JsonNode person) {
        if (person instanceof ObjectNode o) {
            o.retain(
                    "id",
                    "name",
                    "given_name",
                    "family_name",
                    "honorific_prefix",
                    "other_names",
                    "birth_date",
                    "death_date",
                    "gender",
                    "memberships");
        }
        return person;
    }

    private static LocalDate date(String s) {
        if (s == null || s.length() != 10) {
            return null;
        }
        try {
            return LocalDate.parse(s);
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

    /** What the person holds in one house. */
    private static final class Seat {
        private final Set<String> offices = new LinkedHashSet<>();
        private String province;
        private LocalDate since;
    }
}
