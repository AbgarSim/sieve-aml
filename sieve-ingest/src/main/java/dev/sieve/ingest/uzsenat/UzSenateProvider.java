package dev.sieve.ingest.uzsenat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityImage;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fetches the members of the Senate of the Oliy Majlis of Uzbekistan from the Senate's person API,
 * as politically exposed persons.
 *
 * <p>The API ({@code /api/v1/site/person/list?type=1}) answers {@code data.results}, one record per
 * senator with full name, photo, main post ({@code work_place}, the Senate office or the senator's
 * post outside the Senate, such as a regional governor) and committee; {@code data.count} gives the
 * total. One request with {@code limit=200} reads every senator; a warning is logged if the total
 * is ever larger than the records answered. Reception hours are not read. Names are kept as
 * written, family name first, in Uzbek Latin. Ids are {@code uz-sen-} plus the API's person id.
 * Tagged {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://senat.uz/">Senate of the Oliy Majlis of the Republic of Uzbekistan</a>
 */
public final class UzSenateProvider extends AbstractListProvider {

    private static final Logger LOG = LoggerFactory.getLogger(UzSenateProvider.class);
    private static final String DEFAULT_URL =
            "https://senat.uz/api/v1/site/person/list?type=1&limit=200&offset=0";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Creates a provider that reads the Senate's person API. */
    public UzSenateProvider() {
        super(ListSource.UZ_SENATE, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the senators URL
     * @param httpClient the HTTP client to use
     */
    public UzSenateProvider(URI uri, HttpClient httpClient) {
        super(ListSource.UZ_SENATE, uri, "application/json", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        try {
            return parse(MAPPER.readTree(body));
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Uzbekistan Senate JSON: " + e.getMessage(),
                    ListSource.UZ_SENATE,
                    e);
        }
    }

    /**
     * Builds the entities from the senators answer.
     *
     * @param root the answer, with the senators under {@code data.results}
     * @return one entity per senator
     * @throws ListIngestionException if the answer holds no senators
     */
    static List<SanctionedEntity> parse(JsonNode root) throws ListIngestionException {
        JsonNode results = root.path("data").path("results");
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode m : results) {
            String id = text(m, "id");
            String name = text(m, "full_name");
            if (id == null || name == null || !seen.add(id)) {
                continue;
            }
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "uz-sen-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.UZ_SENATE,
                            new NameInfo(
                                    name,
                                    null,
                                    null,
                                    null,
                                    null,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of("UZ"),
                            List.of(),
                            List.of(),
                            List.of(),
                            remarks(m),
                            List.of(
                                    new SanctionsProgram(
                                            "UZ-SENATE",
                                            "Member of the Senate of the Oliy Majlis of Uzbekistan",
                                            ListSource.UZ_SENATE)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            String image = text(m, "avatar");
            if (image != null && image.startsWith("https://")) {
                entity =
                        entity.withImages(
                                List.of(
                                        new EntityImage(
                                                image,
                                                null,
                                                "https://senat.uz/",
                                                "Senate of the Oliy Majlis of the Republic of"
                                                        + " Uzbekistan",
                                                null)));
            }
            entities.add(entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Uzbekistan Senate API answered no senators; the API changed",
                    ListSource.UZ_SENATE);
        }
        int count = root.path("data").path("count").asInt(0);
        if (count > results.size()) {
            LOG.warn(
                    "Uzbekistan Senate API holds more senators than one page answered"
                            + " [count={}, answered={}]",
                    count,
                    results.size());
        }
        return entities;
    }

    private static String remarks(JsonNode m) {
        StringBuilder role = new StringBuilder("Senator, Senate of the Oliy Majlis of Uzbekistan");
        String post = text(m, "work_place");
        if (post != null) {
            role.append("; post: ").append(post);
        }
        String committee = text(m, "committee");
        if (committee != null) {
            role.append("; committee: ").append(committee);
        }
        return role.toString();
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull() || v.isContainerNode()) {
            return null;
        }
        String s = v.asText().replaceAll("\\s+", " ").strip();
        return s.isEmpty() ? null : s;
    }
}
