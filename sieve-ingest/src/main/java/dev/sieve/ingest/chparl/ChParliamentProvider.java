package dev.sieve.ingest.chparl;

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
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the sitting members of the Swiss Federal Assembly (National Council and Council of
 * States), the Federal Council and the Federal Chancellor from the Parliament's open data web
 * service, as politically exposed persons.
 *
 * <p>The OData service {@code MemberCouncil} answers every active member with given and family
 * name, gender, date and place of birth, canton, council, party and parliamentary group. Ids are
 * {@code ch-mp-} plus the person number. Tagged {@link RiskTopic#PEP}, so the public site does not
 * publish these records.
 *
 * @see <a href="https://ws.parlament.ch/odata.svc/">Swiss Parliament open data web service</a>
 */
public final class ChParliamentProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://ws.parlament.ch/odata.svc/MemberCouncil?$filter=Language%20eq%20'EN'%20and"
                    + "%20Active%20eq%20true&$format=json&$select=ID,FirstName,LastName,"
                    + "GenderAsString,Council,CantonName,PartyName,ParlGroupName,"
                    + "BirthPlace_City,DateOfBirth,DateJoining";
    private static final Pattern MS_DATE = Pattern.compile("/Date\\((-?\\d+)\\)/");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Creates a provider that reads the Swiss Parliament web service. */
    public ChParliamentProvider() {
        super(ListSource.CH_PARLIAMENT, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the members query
     * @param httpClient the HTTP client to use
     */
    public ChParliamentProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.CH_PARLIAMENT,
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
                    "Failed to parse Swiss Parliament JSON: " + e.getMessage(),
                    ListSource.CH_PARLIAMENT,
                    e);
        }
    }

    /**
     * Builds the entities from the OData answer.
     *
     * @param root the parsed answer ({@code d.results} or {@code d})
     * @return one entity per active member
     */
    static List<SanctionedEntity> parse(JsonNode root) {
        JsonNode rows = root.path("d");
        if (rows.has("results")) {
            rows = rows.path("results");
        }
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode m : rows) {
            String id = text(m, "ID");
            String given = text(m, "FirstName");
            String family = text(m, "LastName");
            if (id == null || given == null || family == null || !seen.add(id)) {
                continue;
            }
            LocalDate born = msDate(text(m, "DateOfBirth"));
            LocalDate joined = msDate(text(m, "DateJoining"));
            String place = text(m, "BirthPlace_City");
            StringBuilder role = new StringBuilder(office(m.path("Council").asInt(0)));
            String canton = text(m, "CantonName");
            if (canton != null) {
                role.append(" (").append(canton).append(')');
            }
            String party = text(m, "PartyName");
            if (party != null) {
                role.append("; party: ").append(party);
            }
            String group = text(m, "ParlGroupName");
            if (group != null) {
                role.append("; group: ").append(group);
            }
            if (joined != null) {
                role.append("; since ").append(joined);
            }
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "ch-mp-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.CH_PARLIAMENT,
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
                            List.of("CH"),
                            List.of(),
                            born == null ? List.of() : List.of(born),
                            place == null ? List.of() : List.of(place),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "CH-PARLIAMENT",
                                            "Member of the Swiss Federal Assembly or Federal Council",
                                            ListSource.CH_PARLIAMENT)),
                            joined == null ? null : joined.atStartOfDay(ZoneOffset.UTC).toInstant(),
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            String gender = text(m, "GenderAsString");
            entities.add(
                    "m".equals(gender)
                            ? entity.withGender(Gender.MALE)
                            : "f".equals(gender) ? entity.withGender(Gender.FEMALE) : entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Swiss Parliament web service answered no members; the service changed",
                    ListSource.CH_PARLIAMENT);
        }
        return entities;
    }

    private static String office(int council) {
        return switch (council) {
            case 1 -> "Member of the Swiss National Council";
            case 2 -> "Member of the Swiss Council of States";
            case 99 -> "Member of the Swiss Federal Council";
            case 98 -> "Federal Chancellor of Switzerland";
            default -> "Swiss federal officeholder";
        };
    }

    /**
     * Reads an OData v2 date such as {@code /Date(-56678400000)/} (UTC milliseconds).
     *
     * @param s the value
     * @return the date, or {@code null}
     */
    static LocalDate msDate(String s) {
        if (s == null) {
            return null;
        }
        Matcher mt = MS_DATE.matcher(s);
        return mt.find()
                ? Instant.ofEpochMilli(Long.parseLong(mt.group(1)))
                        .atOffset(ZoneOffset.UTC)
                        .toLocalDate()
                : null;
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
