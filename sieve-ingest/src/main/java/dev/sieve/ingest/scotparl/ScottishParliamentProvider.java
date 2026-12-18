package dev.sieve.ingest.scotparl;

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
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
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

/**
 * Fetches the current Members of the Scottish Parliament (MSPs) from the Parliament's open data
 * API, as politically exposed persons.
 *
 * <p>The main request is {@code /api/members}, which lists every person who has sat in the
 * Parliament with an {@code IsCurrent} flag; only current members are kept. Before it, the provider
 * reads {@code /api/memberparties} and {@code /api/parties} for each member's current party, and
 * {@code /api/MemberElectionConstituencyStatuses} and {@code /api/constituencies} for the
 * constituency of members elected for one (regional list members get no constituency). The current
 * membership is the one with no end date. The date of birth is kept only when the API does not mark
 * it as protected; photos, notes and sex or gender fields are not read. Ids are {@code scot-msp-}
 * plus the Parliament's person id. Tagged {@link RiskTopic#PEP}, so the public site does not
 * publish these records.
 *
 * @see <a href="https://data.parliament.scot/api/">Scottish Parliament open data API</a>
 */
public final class ScottishParliamentProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://data.parliament.scot/api/members";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private volatile Lookups lookups;

    /** Creates a provider that reads the Scottish Parliament open data API. */
    public ScottishParliamentProvider() {
        super(ListSource.GB_SCOTTISH_PARLIAMENT, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the members URL; the other endpoints are resolved next to it
     * @param httpClient the HTTP client to use
     */
    public ScottishParliamentProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.GB_SCOTTISH_PARLIAMENT,
                uri,
                "application/json",
                httpClient,
                Duration.ofSeconds(90));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        lookups =
                new Lookups(
                        get(client, sourceUri().resolve("memberparties")),
                        get(client, sourceUri().resolve("parties")),
                        get(client, sourceUri().resolve("MemberElectionConstituencyStatuses")),
                        get(client, sourceUri().resolve("constituencies")));
        log.info("Scottish Parliament party and constituency data fetched");
        return builder.uri(sourceUri()).GET().build();
    }

    private static JsonNode get(HttpClient client, URI uri)
            throws IOException, InterruptedException {
        HttpResponse<byte[]> r =
                client.send(
                        HttpRequest.newBuilder(uri)
                                .timeout(Duration.ofSeconds(90))
                                .header("User-Agent", "sieve-aml/1.0")
                                .header("Accept", "application/json")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (r.statusCode() != 200) {
            throw new IOException(
                    "Scottish Parliament API request failed [uri="
                            + uri
                            + ", status="
                            + r.statusCode()
                            + "]");
        }
        return MAPPER.readTree(r.body());
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        Lookups l = lookups;
        if (l == null) {
            throw new ListIngestionException(
                    "Scottish Parliament party and constituency data were not fetched",
                    ListSource.GB_SCOTTISH_PARLIAMENT);
        }
        try {
            return parse(
                    MAPPER.readTree(body),
                    l.memberParties(),
                    l.parties(),
                    l.constituencyStatuses(),
                    l.constituencies());
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Scottish Parliament JSON: " + e.getMessage(),
                    ListSource.GB_SCOTTISH_PARLIAMENT,
                    e);
        }
    }

    /**
     * Builds the entities from the API answers.
     *
     * @param members the {@code /api/members} answer
     * @param memberParties the {@code /api/memberparties} answer
     * @param parties the {@code /api/parties} answer
     * @param constituencyStatuses the {@code /api/MemberElectionConstituencyStatuses} answer
     * @param constituencies the {@code /api/constituencies} answer
     * @return one entity per current member
     * @throws ListIngestionException if no current member is found
     */
    static List<SanctionedEntity> parse(
            JsonNode members,
            JsonNode memberParties,
            JsonNode parties,
            JsonNode constituencyStatuses,
            JsonNode constituencies)
            throws ListIngestionException {
        Map<String, String> partyNames = names(parties, "PreferredName", "ActualName");
        Map<String, String> constituencyNames = names(constituencies, "Name", "Name");
        Map<String, String> partyOf = current(memberParties, "PartyID", partyNames);
        Map<String, String> constituencyOf =
                current(constituencyStatuses, "ConstituencyID", constituencyNames);
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode m : members) {
            String id = text(m, "PersonID");
            String listed = text(m, "ParliamentaryName");
            if (id == null
                    || listed == null
                    || !m.path("IsCurrent").asBoolean(false)
                    || !seen.add(id)) {
                continue;
            }
            int comma = listed.indexOf(',');
            String family = comma < 0 ? null : nonEmpty(listed.substring(0, comma));
            String given = text(m, "PreferredName");
            if (given == null && comma >= 0) {
                given = nonEmpty(listed.substring(comma + 1));
            }
            String full = family != null && given != null ? given + " " + family : listed;
            StringBuilder role = new StringBuilder("Member of the Scottish Parliament");
            String party = partyOf.get(id);
            if (party != null) {
                role.append("; party: ").append(party);
            }
            String constituency = constituencyOf.get(id);
            if (constituency != null) {
                role.append("; constituency: ").append(constituency);
            }
            LocalDate born =
                    m.path("BirthDateIsProtected").asBoolean(true)
                            ? null
                            : date(text(m, "BirthDate"));
            entities.add(
                    new SanctionedEntity(
                            "scot-msp-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.GB_SCOTTISH_PARLIAMENT,
                            new NameInfo(
                                    full,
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
                            List.of("GB"),
                            List.of(),
                            born == null ? List.of() : List.of(born),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "GB-SCOTPARL",
                                            "Member of the Scottish Parliament",
                                            ListSource.GB_SCOTTISH_PARLIAMENT)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Scottish Parliament API listed no current members; the API changed",
                    ListSource.GB_SCOTTISH_PARLIAMENT);
        }
        return entities;
    }

    /** Maps each record's {@code ID} to its name. */
    private static Map<String, String> names(JsonNode list, String field, String fallback) {
        Map<String, String> out = new HashMap<>();
        for (JsonNode n : list) {
            String id = text(n, "ID");
            String name = text(n, field);
            if (name == null) {
                name = text(n, fallback);
            }
            if (id != null && name != null) {
                out.put(id, name);
            }
        }
        return out;
    }

    /**
     * Maps each person to the name behind the open-ended membership (no {@code ValidUntilDate})
     * that started last.
     */
    private static Map<String, String> current(
            JsonNode list, String refField, Map<String, String> refNames) {
        Map<String, String> from = new HashMap<>();
        Map<String, String> out = new HashMap<>();
        for (JsonNode n : list) {
            String person = text(n, "PersonID");
            String name = refNames.get(text(n, refField));
            if (person == null || name == null || text(n, "ValidUntilDate") != null) {
                continue;
            }
            String start = text(n, "ValidFromDate");
            start = start == null ? "" : start;
            String prev = from.get(person);
            if (prev == null || start.compareTo(prev) > 0) {
                from.put(person, start);
                out.put(person, name);
            }
        }
        return out;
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

    private static String nonEmpty(String s) {
        String t = s.replaceAll("\\s+", " ").strip();
        return t.isEmpty() ? null : t;
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull() || v.isContainerNode()) {
            return null;
        }
        return nonEmpty(v.asText());
    }

    private record Lookups(
            JsonNode memberParties,
            JsonNode parties,
            JsonNode constituencyStatuses,
            JsonNode constituencies) {}
}
