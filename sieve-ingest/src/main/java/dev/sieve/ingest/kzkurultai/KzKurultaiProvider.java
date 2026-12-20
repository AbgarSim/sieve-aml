package dev.sieve.ingest.kzkurultai;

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
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Fetches the deputies of the Kurultai, Kazakhstan's unicameral parliament under the Constitution
 * in force since 1 July 2026, as politically exposed persons.
 *
 * <p>The Kurultai's website reads its deputies from a JSON endpoint ({@code /api/core/deputies/})
 * that answers in the language of the {@code Accept-Language} header. The English answer gives the
 * names in Latin script, the position, committee, party and, for some deputies, the region; the
 * Russian answer, read second, adds the names in Cyrillic with the patronymic, kept as an alias.
 * Only deputies marked active are read; e-mail addresses, telephone numbers, social media links and
 * photos are not. Ids are {@code kz-kurultai-} plus the deputy's id. Tagged {@link RiskTopic#PEP},
 * so the public site does not publish these records.
 *
 * @see <a href="https://quryltai.kz/en/composition-n-structure/deputies">Kurultai of the Republic
 *     of Kazakhstan: deputies</a>
 */
public final class KzKurultaiProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://quryltai.kz/api/core/deputies/";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private volatile byte[] russian = new byte[0];

    /** Creates a provider that reads the Kurultai's deputies endpoint. */
    public KzKurultaiProvider() {
        super(ListSource.KZ_KURULTAI, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the deputies endpoint
     * @param httpClient the HTTP client to use
     */
    public KzKurultaiProvider(URI uri, HttpClient httpClient) {
        super(ListSource.KZ_KURULTAI, uri, "application/json", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        HttpResponse<byte[]> ru =
                client.send(
                        HttpRequest.newBuilder(sourceUri())
                                .timeout(Duration.ofSeconds(60))
                                .header("Accept", "application/json")
                                .header("Accept-Language", "ru")
                                .header("User-Agent", "sieve-aml/1.0")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        russian = ru.statusCode() == 200 ? ru.body() : new byte[0];
        return builder.header("Accept-Language", "en").GET().build();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(body, russian);
    }

    /**
     * Builds the entities from the English answer, with the Cyrillic names of the Russian one.
     *
     * @param english the English answer
     * @param russian the Russian answer, may be empty
     * @return one entity per active deputy
     * @throws ListIngestionException if the English answer cannot be read or holds no deputies
     */
    static List<SanctionedEntity> parse(byte[] english, byte[] russian)
            throws ListIngestionException {
        JsonNode deputies;
        try {
            deputies = MAPPER.readTree(english);
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Kurultai deputies JSON: " + e.getMessage(),
                    ListSource.KZ_KURULTAI,
                    e);
        }
        Map<String, JsonNode> cyrillic = new HashMap<>();
        if (russian.length > 0) {
            try {
                for (JsonNode d : MAPPER.readTree(russian)) {
                    cyrillic.put(d.path("id").asText(), d);
                }
            } catch (IOException e) {
                cyrillic.clear();
            }
        }
        List<SanctionedEntity> entities = new ArrayList<>();
        if (deputies.isArray()) {
            for (JsonNode d : deputies) {
                if (!d.path("is_active").asBoolean(true) || d.path("id").isMissingNode()) {
                    continue;
                }
                SanctionedEntity e = entity(d, cyrillic.get(d.path("id").asText()));
                if (e != null) {
                    entities.add(e);
                }
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Kurultai deputies answer holds no active deputies; the endpoint changed",
                    ListSource.KZ_KURULTAI);
        }
        return entities;
    }

    private static SanctionedEntity entity(JsonNode d, JsonNode ru) {
        String given = text(d, "first_name");
        String family = text(d, "last_name");
        String patronymic = text(d, "patronymic");
        String full = join(given, patronymic, family);
        if (full.isEmpty()) {
            return null;
        }
        List<NameInfo> aliases = new ArrayList<>();
        if (ru != null) {
            String ruGiven = text(ru, "first_name");
            String ruFamily = text(ru, "last_name");
            String ruPatronymic = text(ru, "patronymic");
            String ruFull = join(ruFamily, ruGiven, ruPatronymic);
            if (!ruFull.isEmpty()) {
                aliases.add(
                        new NameInfo(
                                ruFull,
                                ruGiven,
                                ruFamily,
                                ruPatronymic,
                                null,
                                NameType.AKA,
                                NameStrength.STRONG,
                                ScriptType.CYRILLIC));
            }
        }
        StringBuilder role = new StringBuilder("Deputy of the Kurultai of Kazakhstan");
        append(role, "; ", text(d, "position"));
        append(role, "; committee: ", text(d.path("committee"), "name"));
        append(role, "; party: ", text(d.path("party"), "name"));
        append(role, "; region: ", text(d.path("region"), "name"));
        return new SanctionedEntity(
                "kz-kurultai-" + d.path("id").asText(),
                EntityType.INDIVIDUAL,
                ListSource.KZ_KURULTAI,
                new NameInfo(
                        full,
                        given,
                        family,
                        patronymic,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        ScriptType.LATIN),
                aliases,
                List.of(),
                List.of(),
                List.of("KZ"),
                List.of(),
                List.of(),
                List.of(),
                role.toString(),
                List.of(
                        new SanctionsProgram(
                                "KZ-KURULTAI",
                                "Deputy of the Kurultai of Kazakhstan",
                                ListSource.KZ_KURULTAI)),
                null,
                Instant.now(),
                Set.of(RiskTopic.PEP),
                List.of());
    }

    private static void append(StringBuilder sb, String label, String value) {
        if (value != null) {
            sb.append(label).append(value);
        }
    }

    private static String join(String... parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p != null) {
                sb.append(sb.isEmpty() ? "" : " ").append(p);
            }
        }
        return sb.toString();
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull()) {
            return null;
        }
        String s = v.asText().replaceAll("\\s+", " ").strip();
        return s.isEmpty() ? null : s;
    }
}
