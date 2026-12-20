package dev.sieve.ingest.hklegco;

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
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Fetches the members of Hong Kong's Legislative Council from the member list the Council's mobile
 * API serves, as politically exposed persons.
 *
 * <p>The API ({@code app4.legco.gov.hk/mapi/en/api/LASS/getListMember}) returns every sitting
 * member with the English salutation name ("Dr Hon Starry LEE Wai-king"), honours, constituency and
 * constituency type, whether the member is the President, and a search key whose first two fields
 * are the Chinese name in traditional and simplified characters. The words before "Hon" become the
 * title; the family name is the word in capitals. Photos are not read. Ids are {@code hk-legco-}
 * plus the Council's member id. Tagged {@link RiskTopic#PEP}, so the public site does not publish
 * these records.
 *
 * @see <a href="https://www.legco.gov.hk/en/members/legco-members/members-biographies.html">
 *     Legislative Council, members</a>
 */
public final class HkLegcoProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://app4.legco.gov.hk/mapi/en/api/LASS/getListMember";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Creates a provider that reads the Legislative Council member list. */
    public HkLegcoProvider() {
        super(ListSource.HK_LEGCO, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the API URL
     * @param httpClient the HTTP client to use
     */
    public HkLegcoProvider(URI uri, HttpClient httpClient) {
        super(ListSource.HK_LEGCO, uri, "application/json", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        try {
            return parse(MAPPER.readTree(body));
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Legislative Council member JSON: " + e.getMessage(),
                    ListSource.HK_LEGCO,
                    e);
        }
    }

    /**
     * Builds the entities from the API answer.
     *
     * @param root the answer, with {@code data}
     * @return one entity per active member
     * @throws ListIngestionException if the answer holds no member
     */
    static List<SanctionedEntity> parse(JsonNode root) throws ListIngestionException {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode m : root.path("data")) {
            String id = text(m, "member_id");
            String salute = text(m, "salute_name");
            if (id == null
                    || salute == null
                    || "N".equalsIgnoreCase(text(m, "is_active"))
                    || !seen.add(id)) {
                continue;
            }
            String[] words = salute.split("\\s+");
            int hon = -1;
            for (int i = 0; i < words.length; i++) {
                if (words[i].equals("Hon")) {
                    hon = i;
                    break;
                }
            }
            String title = hon < 0 ? null : String.join(" ", List.of(words).subList(0, hon + 1));
            List<String> rest = List.of(words).subList(hon + 1, words.length);
            String family = null;
            List<String> given = new ArrayList<>();
            for (String w : rest) {
                if (family == null
                        && w.length() > 1
                        && w.equals(w.toUpperCase())
                        && w.matches(".*\\p{L}.*")) {
                    family = w;
                } else {
                    given.add(w);
                }
            }
            String full = String.join(" ", rest);
            List<NameInfo> aliases = new ArrayList<>();
            String key = text(m, "search_key");
            if (key != null) {
                String[] parts = key.split("\\|");
                for (int i = 0; i < Math.min(2, parts.length); i++) {
                    String chinese = parts[i].strip();
                    if (!chinese.isEmpty()
                            && aliases.stream().noneMatch(a -> a.fullName().equals(chinese))) {
                        aliases.add(
                                new NameInfo(
                                        chinese,
                                        null,
                                        null,
                                        null,
                                        null,
                                        NameType.AKA,
                                        NameStrength.STRONG,
                                        ScriptType.CJK));
                    }
                }
            }
            boolean president = "Y".equalsIgnoreCase(text(m, "is_president"));
            StringBuilder role =
                    new StringBuilder(
                            president
                                    ? "President of the Legislative Council of Hong Kong"
                                    : "Member of the Legislative Council of Hong Kong");
            String constituency = text(m, "constituency");
            String type = text(m, "constituency_type");
            if (constituency != null) {
                role.append("; constituency: ").append(constituency);
                if (type != null && !type.equals(constituency)) {
                    role.append(" (").append(type).append(')');
                }
            }
            String honour = text(m, "honour");
            if (honour != null && !honour.equals("-")) {
                role.append("; honours: ").append(honour);
            }
            entities.add(
                    new SanctionedEntity(
                            "hk-legco-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.HK_LEGCO,
                            new NameInfo(
                                    full,
                                    given.isEmpty() ? null : String.join(" ", given),
                                    family,
                                    null,
                                    title,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN),
                            aliases,
                            List.of(),
                            List.of(),
                            List.of("HK"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "HK-LEGCO",
                                            "Member of the Legislative Council of Hong Kong",
                                            ListSource.HK_LEGCO)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Legislative Council member list had no members; the API changed",
                    ListSource.HK_LEGCO);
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
