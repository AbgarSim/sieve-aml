package dev.sieve.ingest.twly;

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
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the members of the current term of Taiwan's Legislative Yuan from the Legislative Yuan's
 * open data platform, as politically exposed persons.
 *
 * <p>Dataset 16 lists every legislator of every term with Chinese and English name, sex, party,
 * constituency and, for those who left, the leaving date. The provider keeps the latest term,
 * members who left during it included. Ids are {@code tw-ly-} plus the number of the member's
 * portrait file, which is unique per term and member. Tagged {@link RiskTopic#PEP}, so the public
 * site does not publish these records.
 *
 * @see <a href="https://data.ly.gov.tw/">Legislative Yuan open data</a>
 */
public final class TwLegislativeYuanProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://data.ly.gov.tw/odw/openDatasetJson.action?id=16&selectTerm=all&page=1";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern PICTURE = Pattern.compile("(\\d+)\\.jpg");
    private static final Map<String, String> PARTIES =
            Map.of(
                    "中國國民黨", "Kuomintang",
                    "民主進步黨", "Democratic Progressive Party",
                    "台灣民眾黨", "Taiwan People's Party",
                    "時代力量", "New Power Party",
                    "親民黨", "People First Party",
                    "台灣基進", "Taiwan Statebuilding Party",
                    "無黨籍", "independent");

    /** Creates a provider that reads the Legislative Yuan open data platform. */
    public TwLegislativeYuanProvider() {
        super(ListSource.TW_LEGISLATIVE_YUAN, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the dataset URL
     * @param httpClient the HTTP client to use
     */
    public TwLegislativeYuanProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.TW_LEGISLATIVE_YUAN,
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
                    "Failed to parse Legislative Yuan JSON: " + e.getMessage(),
                    ListSource.TW_LEGISLATIVE_YUAN,
                    e);
        }
    }

    /**
     * Builds the entities for the latest term.
     *
     * @param root the dataset answer, with a {@code jsonList} array
     * @return one entity per member of the latest term
     */
    static List<SanctionedEntity> parse(JsonNode root) {
        int latest = 0;
        for (JsonNode m : root.path("jsonList")) {
            latest = Math.max(latest, term(m));
        }
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode m : root.path("jsonList")) {
            if (latest == 0 || term(m) != latest) {
                continue;
            }
            String chinese = text(m, "name");
            String english = text(m, "ename");
            String picture = text(m, "picUrl");
            Matcher number = picture == null ? null : PICTURE.matcher(picture);
            if (number == null || !number.find() || (chinese == null && english == null)) {
                continue;
            }
            String id = number.group(1);
            if (!seen.add(id)) {
                continue;
            }
            String latin =
                    english == null
                            ? null
                            : english.replace('，', ',').replaceAll("[,\\s]+", " ").strip();
            NameInfo primary =
                    latin != null
                            ? name(latin, NameType.PRIMARY, ScriptType.LATIN)
                            : name(chinese, NameType.PRIMARY, ScriptType.CJK);
            List<NameInfo> aliases = new ArrayList<>();
            if (latin != null && chinese != null) {
                aliases.add(name(chinese, NameType.AKA, ScriptType.CJK));
            }
            StringBuilder role =
                    new StringBuilder("Member of the Legislative Yuan of Taiwan (term ")
                            .append(latest)
                            .append(')');
            String party = text(m, "party");
            if (party != null) {
                role.append("; party: ").append(PARTIES.getOrDefault(party, party));
            }
            String left = text(m, "leaveDate");
            if ("是".equals(text(m, "leaveFlag")) && left != null) {
                role.append("; left ").append(left.replace('/', '-'));
            }
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "tw-ly-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.TW_LEGISLATIVE_YUAN,
                            primary,
                            aliases,
                            List.of(),
                            List.of(),
                            List.of("TW"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "TW-LY",
                                            "Member of the Legislative Yuan of Taiwan",
                                            ListSource.TW_LEGISLATIVE_YUAN)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            String sex = text(m, "sex");
            entities.add(
                    "男".equals(sex)
                            ? entity.withGender(Gender.MALE)
                            : "女".equals(sex) ? entity.withGender(Gender.FEMALE) : entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Legislative Yuan dataset had no members; the dataset changed",
                    ListSource.TW_LEGISLATIVE_YUAN);
        }
        return entities;
    }

    private static int term(JsonNode m) {
        String t = text(m, "term");
        return t != null && t.matches("\\d{1,3}") ? Integer.parseInt(t) : 0;
    }

    private static NameInfo name(String full, NameType type, ScriptType script) {
        return new NameInfo(full, null, null, null, null, type, NameStrength.STRONG, script);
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
