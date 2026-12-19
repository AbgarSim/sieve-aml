package dev.sieve.ingest.kgkenesh;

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
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Fetches the deputies of Kyrgyzstan's parliament, the Jogorku Kenesh, from the parliament's
 * deputies API, as politically exposed persons.
 *
 * <p>The API ({@code /api/deputies}) is paged, twenty deputies a page, with the page count in
 * {@code page.totalPages}; the provider reads the first page, then {@code ?page=1}, {@code
 * ?page=2}, ... up to the last. Each record gives the family name, given name and patronymic,
 * gender, the Presidium office (chair, first deputy chair, deputy chair), the deputy group
 * (faction), committee and constituency; group and committee names are read in Russian. Records the
 * API marks inactive are skipped. Email, telephone and social media fields are not read, nor the
 * photo, which the API gives as a bare file name. Names are in Cyrillic, family name first. Ids are
 * {@code kg-dep-} plus the API's deputy id. Tagged {@link RiskTopic#PEP}, so the public site does
 * not publish these records.
 *
 * @see <a href="https://kenesh.kg/">Jogorku Kenesh of the Kyrgyz Republic</a>
 */
public final class KgJogorkuKeneshProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://kenesh.kg/api/deputies";
    private static final int MAX_PAGES = 30;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private volatile List<byte[]> otherPages = List.of();

    /** Creates a provider that reads the parliament's deputies API. */
    public KgJogorkuKeneshProvider() {
        super(ListSource.KG_JOGORKU_KENESH, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the deputies URL, without a page parameter
     * @param httpClient the HTTP client to use
     */
    public KgJogorkuKeneshProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.KG_JOGORKU_KENESH,
                uri,
                "application/json",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        int total =
                MAPPER.readTree(get(client, sourceUri())).path("page").path("totalPages").asInt(1);
        String separator = sourceUri().toString().contains("?") ? "&" : "?";
        List<byte[]> pages = new ArrayList<>();
        for (int p = 1; p < Math.min(total, MAX_PAGES); p++) {
            pages.add(get(client, URI.create(sourceUri() + separator + "page=" + p)));
        }
        log.info("Jogorku Kenesh pages fetched [pages={}]", pages.size() + 1);
        otherPages = pages;
        return builder.uri(sourceUri()).GET().build();
    }

    private static byte[] get(HttpClient client, URI uri) throws IOException, InterruptedException {
        HttpResponse<byte[]> r =
                client.send(
                        HttpRequest.newBuilder(uri)
                                .timeout(Duration.ofSeconds(60))
                                .header("User-Agent", "sieve-aml/1.0")
                                .header("Accept", "application/json")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (r.statusCode() != 200) {
            throw new IOException(
                    "Jogorku Kenesh deputies page failed [uri="
                            + uri
                            + ", status="
                            + r.statusCode()
                            + "]");
        }
        return r.body();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<JsonNode> pages = new ArrayList<>();
        try {
            pages.add(MAPPER.readTree(body));
            for (byte[] page : otherPages) {
                pages.add(MAPPER.readTree(page));
            }
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Jogorku Kenesh JSON: " + e.getMessage(),
                    ListSource.KG_JOGORKU_KENESH,
                    e);
        }
        return parse(pages);
    }

    /**
     * Builds the entities from the deputies pages.
     *
     * @param pages the answers, each with the deputies under {@code content}
     * @return one entity per active deputy
     * @throws ListIngestionException if the pages hold no deputies
     */
    static List<SanctionedEntity> parse(List<JsonNode> pages) throws ListIngestionException {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode page : pages) {
            for (JsonNode m : page.path("content")) {
                String id = text(m, "id");
                String family = text(m, "lastName");
                String given = text(m, "firstName");
                String patronymic = text(m, "surname");
                if (id == null
                        || family == null
                        || given == null
                        || !m.path("status").asBoolean(true)
                        || !seen.add(id)) {
                    continue;
                }
                String full = family + " " + given + (patronymic == null ? "" : " " + patronymic);
                SanctionedEntity entity =
                        new SanctionedEntity(
                                "kg-dep-" + id,
                                EntityType.INDIVIDUAL,
                                ListSource.KG_JOGORKU_KENESH,
                                new NameInfo(
                                        full,
                                        given,
                                        family,
                                        patronymic,
                                        null,
                                        NameType.PRIMARY,
                                        NameStrength.STRONG,
                                        ScriptType.CYRILLIC),
                                List.of(),
                                List.of(),
                                List.of(),
                                List.of("KG"),
                                List.of(),
                                List.of(),
                                List.of(),
                                remarks(m),
                                List.of(
                                        new SanctionsProgram(
                                                "KG-JOGORKU-KENESH",
                                                "Deputy of the Jogorku Kenesh of the Kyrgyz"
                                                        + " Republic",
                                                ListSource.KG_JOGORKU_KENESH)),
                                null,
                                Instant.now(),
                                Set.of(RiskTopic.PEP),
                                List.of());
                String sex = text(m, "gender");
                entities.add(
                        "MALE".equalsIgnoreCase(sex)
                                ? entity.withGender(Gender.MALE)
                                : "FEMALE".equalsIgnoreCase(sex)
                                        ? entity.withGender(Gender.FEMALE)
                                        : entity);
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Jogorku Kenesh API answered no deputies; the API changed",
                    ListSource.KG_JOGORKU_KENESH);
        }
        return entities;
    }

    private static String remarks(JsonNode m) {
        StringBuilder role = new StringBuilder("Deputy, Jogorku Kenesh of the Kyrgyz Republic");
        if (m.path("chairman").asBoolean(false)) {
            role.append("; office: Chairman");
        } else if (m.path("firstDeputyChairman").asBoolean(false)) {
            role.append("; office: First Deputy Chairman");
        } else if (m.path("deputyChairman").asBoolean(false)) {
            role.append("; office: Deputy Chairman");
        }
        List<String> groups = titles(m.path("factions"));
        if (!groups.isEmpty()) {
            role.append("; group: ").append(String.join(", ", groups));
            if (m.path("headParliamentaryGroup").asBoolean(false)
                    || m.path("fractionLeader").asBoolean(false)) {
                role.append(" (head)");
            } else if (m.path("deputyHeadParliamentaryGroup").asBoolean(false)) {
                role.append(" (deputy head)");
            }
        }
        List<String> committees = titles(m.path("committees"));
        if (!committees.isEmpty()) {
            role.append("; committee: ").append(String.join(", ", committees));
        }
        String constituency = text(m, "constituencyRu");
        if (constituency == null) {
            constituency = text(m, "constituencyKg");
        }
        if (constituency != null) {
            role.append("; constituency: ").append(constituency);
        }
        return role.toString();
    }

    private static List<String> titles(JsonNode items) {
        List<String> out = new ArrayList<>();
        for (JsonNode item : items) {
            String title = text(item, "titleRu");
            if (title == null) {
                title = text(item, "titleKg");
            }
            if (title != null && !out.contains(title)) {
                out.add(title);
            }
        }
        return out;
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
