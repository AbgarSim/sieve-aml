package dev.sieve.ingest.zwparl;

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
import java.util.Locale;
import java.util.Set;

/**
 * Fetches the sitting members of the Parliament of Zimbabwe, both the National Assembly and the
 * Senate, as politically exposed persons, from the member API of Parliament's e-portal.
 *
 * <p>The API ({@code /api/member}) returns every member Parliament has on record, past and present,
 * in one page when asked for 2,000 rows. A member is kept when the record is not archived and one
 * of its parliament memberships is in a parliament that has not ended and has no end date of its
 * own. Each record gives the name, house, kind of seat (constituency, women's or youth quota,
 * provincial, chief, persons with disabilities), constituency and province, party, title, nickname,
 * gender, date and place of birth. Email addresses, phone numbers, photos, biographies, religion
 * and marital status are left out. Ids are {@code zw-parl-} plus the member id. Tagged {@link
 * RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://e-portal.parlzim.gov.zw/">Parliament of Zimbabwe e-portal</a>
 */
public final class ZwParliamentProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://e-portal.parlzim.gov.zw/api/member?limit=2000";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Creates a provider that reads the e-portal member API. */
    public ZwParliamentProvider() {
        super(ListSource.ZW_PARLIAMENT, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the member API
     * @param httpClient the HTTP client to use
     */
    public ZwParliamentProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.ZW_PARLIAMENT,
                uri,
                "application/json",
                httpClient,
                Duration.ofSeconds(90));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        JsonNode root;
        try {
            root = MAPPER.readTree(body);
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Zimbabwe Parliament member JSON: " + e.getMessage(),
                    ListSource.ZW_PARLIAMENT,
                    e);
        }
        return parse(root);
    }

    /**
     * Builds the entities from the member API answer.
     *
     * @param root the parsed answer
     * @return one entity per sitting member
     * @throws ListIngestionException if the answer holds no sitting member
     */
    static List<SanctionedEntity> parse(JsonNode root) throws ListIngestionException {
        Instant now = Instant.now();
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode m : root.path("members")) {
            String id = text(m, "id");
            String name = text(m, "fullName");
            if (id == null
                    || name == null
                    || m.path("archived").asBoolean(false)
                    || !sitting(m)
                    || !seen.add(id)) {
                continue;
            }
            name = name.replaceFirst("^(?i)Hon\\.?\\s+", "").strip();
            String house = text(m, "house");
            boolean senate = "SENATE".equals(house);
            String chamber =
                    senate
                            ? "Member of the Senate of Zimbabwe"
                            : "Member of the National Assembly of Zimbabwe";
            StringBuilder role = new StringBuilder(chamber);
            String seat = text(m, "entryType");
            if (seat != null) {
                role.append(" (").append(seat(seat)).append(')');
            }
            JsonNode constituency = m.path("constituency");
            String place = text(constituency, "name");
            if (place != null) {
                String province = text(constituency, "province");
                role.append(" for ").append(place);
                if (province != null) {
                    role.append(", ").append(province).append(" province");
                }
            }
            String party = text(m.path("party"), "name");
            if (party != null) {
                role.append("; party: ").append(party);
            }
            String title = text(m, "title");
            List<NameInfo> aliases = new ArrayList<>();
            String nick = text(m, "nickName");
            if (nick != null && !nick.equalsIgnoreCase(name)) {
                aliases.add(new NameInfo(nick, null, null, null, null, NameType.AKA, null, null));
            }
            List<LocalDate> dobs = new ArrayList<>();
            LocalDate dob = date(text(m, "dateOfBirth"));
            if (dob != null) {
                dobs.add(dob);
            }
            String pob = text(m, "placeOfBirth");
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "zw-parl-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.ZW_PARLIAMENT,
                            new NameInfo(
                                    name,
                                    null,
                                    null,
                                    null,
                                    title,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN),
                            aliases,
                            List.of(),
                            List.of(),
                            List.of("ZW"),
                            List.of(),
                            dobs,
                            pob == null ? List.of() : List.of(pob),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            senate ? "ZW-SENATE" : "ZW-NATIONAL-ASSEMBLY",
                                            chamber,
                                            ListSource.ZW_PARLIAMENT)),
                            null,
                            now,
                            Set.of(RiskTopic.PEP),
                            List.of());
            Gender gender = gender(text(m, "gender"));
            if (gender != null) {
                entity = entity.withGender(gender);
            }
            entities.add(entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Zimbabwe Parliament member API had no sitting members; the API changed",
                    ListSource.ZW_PARLIAMENT);
        }
        return entities;
    }

    private static boolean sitting(JsonNode member) {
        for (JsonNode membership : member.path("parliamentMemberships")) {
            JsonNode parliament = membership.path("parliament");
            if (parliament.isObject()
                    && parliament.path("endedOn").isNull()
                    && text(membership, "endDate") == null) {
                return true;
            }
        }
        return false;
    }

    private static String seat(String entryType) {
        return switch (entryType) {
            case "CONSTITUENCY" -> "constituency";
            case "WOMENS_QUOTA" -> "women's quota";
            case "YOUTH_QUOTA" -> "youth quota";
            case "PROVINCIAL" -> "provincial";
            case "CHIEF" -> "chief";
            case "PWD" -> "persons with disabilities";
            default -> entryType.toLowerCase(Locale.ROOT).replace('_', ' ');
        };
    }

    private static Gender gender(String value) {
        if (value == null) {
            return null;
        }
        return switch (value.toUpperCase(Locale.ROOT)) {
            case "MALE" -> Gender.MALE;
            case "FEMALE" -> Gender.FEMALE;
            default -> null;
        };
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
        JsonNode value = node.path(field);
        if (value.isMissingNode() || value.isNull()) {
            return null;
        }
        String s = value.asText().strip();
        return s.isEmpty() ? null : s;
    }
}
