package dev.sieve.ingest.inloksabha;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityImage;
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
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Fetches the members of the Lok Sabha, the lower house of India's Parliament, as politically
 * exposed persons.
 *
 * <p>The Lok Sabha's members page reads every member it has ever had from one JSON endpoint ({@code
 * sansad.in/api_ls/member}): the member number, name, honorific, gender, date of birth, party,
 * state and constituency, the Lok Sabhas they sat in and their status (sitting, former, resigned,
 * died). Loaded are the sitting members and the former or resigned members whose last Lok Sabha is
 * the current or the previous one, as a PEP stays exposed for some years after leaving office;
 * members who died and members of older Lok Sabhas are left out. The endpoint also carries
 * addresses, telephone numbers and e-mail addresses; they are not read. Ids are {@code in-ls-} plus
 * the member number. Records are tagged {@link RiskTopic#PEP}.
 *
 * @see <a href="https://sansad.in/ls/members">Lok Sabha: members</a>
 */
public final class InLokSabhaProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://sansad.in/api_ls/member";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Creates a provider that reads the Lok Sabha members endpoint. */
    public InLokSabhaProvider() {
        super(ListSource.IN_LOK_SABHA, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the members endpoint
     * @param httpClient the HTTP client to use
     */
    public InLokSabhaProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.IN_LOK_SABHA,
                uri,
                "application/json",
                httpClient,
                Duration.ofSeconds(120));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        JsonNode members;
        try {
            members = MAPPER.readTree(body).path("membersDtoList");
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Lok Sabha members JSON: " + e.getMessage(),
                    ListSource.IN_LOK_SABHA,
                    e);
        }
        int current = 0;
        for (JsonNode m : members) {
            if ("Sitting".equalsIgnoreCase(text(m, "status"))) {
                current = Math.max(current, m.path("lastLoksabha").asInt(0));
            }
        }
        if (current == 0) {
            throw new ListIngestionException(
                    "Lok Sabha members answer holds no sitting members; the endpoint changed",
                    ListSource.IN_LOK_SABHA);
        }
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode m : members) {
            String number = text(m, "mpsno");
            String status = text(m, "status");
            int last = m.path("lastLoksabha").asInt(0);
            boolean sitting = "Sitting".equalsIgnoreCase(status) && last == current;
            boolean recent =
                    ("Former".equalsIgnoreCase(status) || "Resigned".equalsIgnoreCase(status))
                            && last >= current - 1;
            if (number == null || !(sitting || recent) || !seen.add(number)) {
                continue;
            }
            SanctionedEntity e = entity(m, number, sitting, last);
            if (e != null) {
                entities.add(e);
            }
        }
        return entities;
    }

    private static SanctionedEntity entity(JsonNode m, String number, boolean sitting, int last) {
        String first = text(m, "firstName");
        String family = text(m, "lastName");
        String full = text(m, "mpFirstLastName");
        if (full == null) {
            full = join(first, family);
        }
        if (full == null) {
            return null;
        }
        StringBuilder role =
                new StringBuilder(
                        sitting
                                ? "Member of the " + ordinal(last) + " Lok Sabha (India)"
                                : "Former member of the Lok Sabha (India), last in the "
                                        + ordinal(last)
                                        + " Lok Sabha");
        if ("Resigned".equalsIgnoreCase(text(m, "status"))) {
            role.append(", resigned");
        }
        String party = text(m, "partyFname");
        String partyShort = text(m, "partySname");
        if (party != null) {
            role.append("; party: ").append(party);
            if (partyShort != null && !partyShort.equals(party)) {
                role.append(" (").append(partyShort).append(')');
            }
        }
        String constituency = join(text(m, "constName"), text(m, "stateName"), ", ");
        if (constituency != null) {
            role.append("; constituency: ").append(constituency);
        }
        String terms = text(m, "lsExpr");
        if (terms != null) {
            role.append("; Lok Sabhas: ").append(terms.replace(",", ", "));
        }
        LocalDate born = date(text(m, "dob"));
        SanctionedEntity entity =
                new SanctionedEntity(
                        "in-ls-" + number,
                        EntityType.INDIVIDUAL,
                        ListSource.IN_LOK_SABHA,
                        new NameInfo(
                                full,
                                first,
                                family,
                                null,
                                text(m, "initial"),
                                NameType.PRIMARY,
                                NameStrength.STRONG,
                                ScriptType.LATIN),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of("IN"),
                        List.of(),
                        born == null ? List.of() : List.of(born),
                        List.of(),
                        role.toString(),
                        List.of(
                                new SanctionsProgram(
                                        "IN-LOK-SABHA",
                                        "Member of the Lok Sabha of India",
                                        ListSource.IN_LOK_SABHA)),
                        null,
                        Instant.now(),
                        Set.of(RiskTopic.PEP),
                        List.of());
        String gender = text(m, "gender");
        if ("Male".equalsIgnoreCase(gender)) {
            entity = entity.withGender(Gender.MALE);
        } else if ("Female".equalsIgnoreCase(gender)) {
            entity = entity.withGender(Gender.FEMALE);
        }
        String image = text(m, "imageUrl");
        if (image != null && image.startsWith("https://")) {
            entity =
                    entity.withImages(
                            List.of(
                                    new EntityImage(
                                            image,
                                            null,
                                            "https://sansad.in/ls/members",
                                            "Lok Sabha Secretariat",
                                            null)));
        }
        return entity;
    }

    private static String ordinal(int n) {
        int mod100 = n % 100;
        String suffix =
                mod100 >= 11 && mod100 <= 13
                        ? "th"
                        : switch (n % 10) {
                            case 1 -> "st";
                            case 2 -> "nd";
                            case 3 -> "rd";
                            default -> "th";
                        };
        return n + suffix;
    }

    private static String join(String a, String b) {
        return join(a, b, " ");
    }

    private static String join(String a, String b, String separator) {
        if (a == null) {
            return b;
        }
        return b == null ? a : a + separator + b;
    }

    private static LocalDate date(String value) {
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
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
