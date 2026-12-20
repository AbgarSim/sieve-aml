package dev.sieve.ingest.phsenate;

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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the sitting senators of the Philippines from the Senate website's senator directory, as
 * politically exposed persons.
 *
 * <p>The Senate website reads its senators from {@code senate.gov.ph/hq/senators}, one JSON answer
 * with every senator it profiles: name (a nickname in quotes where the senator uses one), the
 * Congresses served, Senate office and whether the senator is active. A senator sits when marked
 * active and serving in the latest Congress any senator in the answer serves in. The directory
 * gives no party or date of birth; biographies, contact details and photos are not read. Ids are
 * {@code ph-sen-} plus the website's senator id. Tagged {@link RiskTopic#PEP}, so the public site
 * does not publish these records.
 *
 * @see <a href="https://senate.gov.ph/senators/20-congress-senators">Senate of the Philippines</a>
 */
public final class PhSenateProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://senate.gov.ph/hq/senators?per_page=500";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern NICKNAME =
            Pattern.compile("(?<=\\s)[\"“'‘]([^\"”'’]+)[\"”'’](?=\\s)");
    private static final Pattern INITIAL = Pattern.compile("\\p{L}\\.");

    /** Creates a provider that reads the Senate's senator directory. */
    public PhSenateProvider() {
        super(ListSource.PH_SENATE, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the directory URL
     * @param httpClient the HTTP client to use
     */
    public PhSenateProvider(URI uri, HttpClient httpClient) {
        super(ListSource.PH_SENATE, uri, "application/json", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        try {
            return parse(MAPPER.readTree(body));
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Senate directory JSON: " + e.getMessage(),
                    ListSource.PH_SENATE,
                    e);
        }
    }

    /**
     * Builds the entities from the directory.
     *
     * @param root the directory answer, with {@code senators}
     * @return one entity per sitting senator
     * @throws ListIngestionException if the answer holds no sitting senator
     */
    static List<SanctionedEntity> parse(JsonNode root) throws ListIngestionException {
        int latest = -1;
        for (JsonNode s : root.path("senators")) {
            for (JsonNode c : s.path("congress_ids")) {
                latest = Math.max(latest, number(c.asText()));
            }
        }
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode s : root.path("senators")) {
            String id = text(s, "id");
            String name = text(s, "name");
            if (id == null
                    || name == null
                    || !"active".equalsIgnoreCase(text(s, "status"))
                    || !serves(s, latest)
                    || !seen.add(id)) {
                continue;
            }
            Matcher nick = NICKNAME.matcher(name);
            String full = name;
            List<NameInfo> aliases = new ArrayList<>();
            if (nick.find()) {
                String nickname = nick.group(1).strip();
                full =
                        (name.substring(0, nick.start()) + " " + name.substring(nick.end()))
                                .replaceAll("\\s+", " ")
                                .strip();
                List<String> after = new ArrayList<>();
                for (String word : name.substring(nick.end()).strip().split("\\s+")) {
                    if (!word.isEmpty() && !INITIAL.matcher(word).matches()) {
                        after.add(word);
                    }
                }
                if (!nickname.isEmpty() && !after.isEmpty()) {
                    aliases.add(
                            new NameInfo(
                                    nickname + " " + String.join(" ", after),
                                    null,
                                    null,
                                    null,
                                    null,
                                    NameType.AKA,
                                    NameStrength.WEAK,
                                    ScriptType.LATIN));
                }
            }
            StringBuilder role = new StringBuilder("Senator of the Philippines");
            String position = text(s, "position");
            if (position != null && !"Senator".equalsIgnoreCase(position)) {
                role.append(" (").append(position).append(')');
            }
            entities.add(
                    new SanctionedEntity(
                            "ph-sen-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.PH_SENATE,
                            new NameInfo(
                                    full,
                                    null,
                                    null,
                                    null,
                                    null,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN),
                            aliases,
                            List.of(),
                            List.of(),
                            List.of("PH"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "PH-SENATE",
                                            "Senator of the Philippines",
                                            ListSource.PH_SENATE)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Senate directory had no sitting senators; the directory changed",
                    ListSource.PH_SENATE);
        }
        return entities;
    }

    private static boolean serves(JsonNode senator, int congress) {
        for (JsonNode c : senator.path("congress_ids")) {
            if (number(c.asText()) == congress) {
                return true;
            }
        }
        return false;
    }

    private static int number(String s) {
        try {
            return Integer.parseInt(s.strip());
        } catch (NumberFormatException e) {
            return -1;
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
