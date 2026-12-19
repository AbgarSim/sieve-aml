package dev.sieve.ingest.auparliament;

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
 * Fetches the sitting members and senators of Australia's Parliament from the Parliamentary
 * Handbook API, as politically exposed persons.
 *
 * <p>The Handbook's OData service ({@code handbookapi.aph.gov.au/api/individuals}), filtered to
 * {@code InCurrentParliament eq 'True'}, returns every sitting member of the House of
 * Representatives and every senator with given, middle and family names, preferred name, date of
 * birth (sometimes a year only), gender, party, electorate or Senate state. Someone with an
 * electorate sits in the House; anyone else in the Senate. Places of birth, marital status,
 * schooling, occupations and photos are not read. Ids are {@code au-mp-} plus the Handbook's PHID.
 * Tagged {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://handbook.aph.gov.au/">Parliamentary Handbook of the Commonwealth of
 *     Australia</a>
 */
public final class AuParliamentProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://handbookapi.aph.gov.au/api/individuals?$filter=InCurrentParliament%20eq%20'True'";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Creates a provider that reads the Parliamentary Handbook API. */
    public AuParliamentProvider() {
        super(ListSource.AU_PARLIAMENT, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the API URL
     * @param httpClient the HTTP client to use
     */
    public AuParliamentProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.AU_PARLIAMENT,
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
                    "Failed to parse Parliamentary Handbook JSON: " + e.getMessage(),
                    ListSource.AU_PARLIAMENT,
                    e);
        }
    }

    /**
     * Builds the entities from the API answer.
     *
     * @param root the OData answer, with {@code value}
     * @return one entity per sitting member or senator
     * @throws ListIngestionException if the answer holds no sitting parliamentarian
     */
    static List<SanctionedEntity> parse(JsonNode root) throws ListIngestionException {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode p : root.path("value")) {
            String id = text(p, "PHID");
            String family = text(p, "FamilyName");
            if (id == null
                    || family == null
                    || !"True".equalsIgnoreCase(text(p, "InCurrentParliament"))
                    || text(p, "DateOfDeath") != null
                    || !seen.add(id)) {
                continue;
            }
            String given = text(p, "GivenName");
            String middle = text(p, "MiddleNames");
            StringBuilder full = new StringBuilder();
            for (String part : new String[] {given, middle, family}) {
                if (part != null) {
                    full.append(full.isEmpty() ? "" : " ").append(part);
                }
            }
            List<NameInfo> aliases = new ArrayList<>();
            String preferred = text(p, "PreferredName");
            if (preferred != null) {
                preferred = preferred.replace("(", "").replace(")", "").strip();
                if (!preferred.isEmpty() && !preferred.equals(given)) {
                    aliases.add(
                            new NameInfo(
                                    preferred + " " + family,
                                    preferred,
                                    family,
                                    null,
                                    null,
                                    NameType.AKA,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN));
                }
            }
            String electorate = text(p, "Electorate");
            String state = text(p, "State");
            StringBuilder role = new StringBuilder();
            if (electorate != null) {
                role.append("Member of the Australian House of Representatives for ")
                        .append(electorate);
                if (state != null) {
                    role.append(", ").append(state);
                }
            } else {
                String senateState = text(p, "SenateState");
                role.append("Senator for ").append(senateState != null ? senateState : state);
            }
            String party = text(p, "Party");
            if (party != null) {
                role.append("; party: ").append(party);
            }
            String born = text(p, "DateOfBirth");
            LocalDate dob = date(born);
            if (dob == null && born != null && born.matches("\\d{4}")) {
                role.append("; born ").append(born);
            }
            boolean senator = electorate == null;
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "au-mp-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.AU_PARLIAMENT,
                            new NameInfo(
                                    full.toString(),
                                    given,
                                    family,
                                    middle,
                                    title(text(p, "DisplayName"), given),
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN),
                            aliases,
                            List.of(),
                            List.of(),
                            List.of("AU"),
                            List.of(),
                            dob == null ? List.of() : List.of(dob),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            senator ? "AU-SENATE" : "AU-HOUSE",
                                            senator
                                                    ? "Senator of Australia"
                                                    : "Member of the Australian House of"
                                                            + " Representatives",
                                            ListSource.AU_PARLIAMENT)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            String gender = text(p, "Gender");
            entities.add(
                    "Male".equalsIgnoreCase(gender)
                            ? entity.withGender(Gender.MALE)
                            : "Female".equalsIgnoreCase(gender)
                                    ? entity.withGender(Gender.FEMALE)
                                    : entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Parliamentary Handbook answer had no sitting parliamentarians; the API changed",
                    ListSource.AU_PARLIAMENT);
        }
        return entities;
    }

    /**
     * Returns the title in a display name such as {@code ALBANESE, the Hon. Anthony Norman}: the
     * words between the comma and the given name, without a leading "the".
     */
    private static String title(String displayName, String given) {
        if (displayName == null || given == null) {
            return null;
        }
        int comma = displayName.indexOf(',');
        int at = displayName.indexOf(given, comma + 1);
        if (comma < 0 || at <= comma) {
            return null;
        }
        String t = displayName.substring(comma + 1, at).strip();
        if (t.regionMatches(true, 0, "the ", 0, 4)) {
            t = t.substring(4).strip();
        }
        return t.isEmpty() ? null : t;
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
}
