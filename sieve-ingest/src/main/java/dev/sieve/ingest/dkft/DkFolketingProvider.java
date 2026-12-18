package dev.sieve.ingest.dkft;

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
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the sitting members of the Danish Folketing and the ministers from the Folketing's open
 * data service (ODA), as politically exposed persons.
 *
 * <p>The OData query reads the persons ({@code Aktør} of type 5) whose biography is marked active
 * ({@code <status>1</status>}), page by page. Each biography is a small XML document with the
 * person's sex, party, date of birth and current titles ("Medlem af Folketinget", "Minister").
 * Active persons who hold neither title today (former substitutes, for example) and persons with a
 * date of death are left out. Ids are {@code dk-mp-} plus the ODA actor id. Tagged {@link
 * RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://www.ft.dk/da/dokumenter/aabne_data">Folketingets åbne data</a>
 */
public final class DkFolketingProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://oda.ft.dk/api/Akt%C3%B8r?$filter=typeid%20eq%205%20and%20substringof("
                    + "%27%3Cstatus%3E1%3C%2Fstatus%3E%27%2Cbiografi)";
    private static final String MEMBER = "Medlem af Folketinget";
    private static final String MINISTER = "Minister";
    private static final int PAGE_SIZE = 100;
    private static final int MAX_PAGES = 20;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private volatile List<JsonNode> actors = List.of();

    /** Creates a provider that reads the Folketing open data service. */
    public DkFolketingProvider() {
        super(ListSource.DK_FOLKETING, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the actor query
     * @param httpClient the HTTP client to use
     */
    public DkFolketingProvider(URI uri, HttpClient httpClient) {
        super(ListSource.DK_FOLKETING, uri, "application/json", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        List<JsonNode> all = new ArrayList<>();
        for (int page = 0; page < MAX_PAGES; page++) {
            JsonNode value = get(client, page(page)).path("value");
            if (!value.isArray() || value.isEmpty()) {
                break;
            }
            value.forEach(all::add);
            if (value.size() < PAGE_SIZE) {
                break;
            }
        }
        log.info("Folketing persons fetched [persons={}]", all.size());
        actors = all;
        return builder.uri(page(0)).GET().build();
    }

    private URI page(int page) {
        return URI.create(sourceUri() + "&$skip=" + page * PAGE_SIZE);
    }

    private static JsonNode get(HttpClient client, URI uri)
            throws IOException, InterruptedException {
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
                    "Folketing open data failed [uri=" + uri + ", status=" + r.statusCode() + "]");
        }
        return MAPPER.readTree(r.body());
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<JsonNode> items = actors;
        if (items.isEmpty()) {
            try {
                items = new ArrayList<>();
                MAPPER.readTree(body).path("value").forEach(items::add);
            } catch (IOException e) {
                throw new ListIngestionException(
                        "Failed to parse Folketing JSON: " + e.getMessage(),
                        ListSource.DK_FOLKETING,
                        e);
            }
        }
        return parse(items);
    }

    /**
     * Builds the entities from the active persons.
     *
     * @param items the persons of every page
     * @return one entity per sitting member or minister
     */
    static List<SanctionedEntity> parse(List<JsonNode> items) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode a : items) {
            String id = text(a, "id");
            String bio = text(a, "biografi");
            String given = text(a, "fornavn");
            String family = text(a, "efternavn");
            if (id == null || bio == null || given == null || family == null) {
                continue;
            }
            if (tag(bio, "died") != null) {
                continue;
            }
            List<String> offices = new ArrayList<>();
            String titles = tag(bio, "formattedTitle");
            if (titles != null) {
                for (String t : titles.split(";")) {
                    String s = t.strip();
                    if (s.equals(MEMBER)) {
                        offices.add("Member of the Folketing of Denmark");
                    } else if (s.equals(MINISTER)) {
                        offices.add("Minister of Denmark");
                    }
                }
            }
            if (offices.isEmpty() || !seen.add(id)) {
                continue;
            }
            StringBuilder role = new StringBuilder(String.join("; ", offices));
            String party = tag(bio, "party");
            if (party != null) {
                role.append("; party: ").append(party);
            }
            LocalDate born = born(tag(bio, "born"));
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "dk-mp-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.DK_FOLKETING,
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
                            List.of("DK"),
                            List.of(),
                            born == null ? List.of() : List.of(born),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "DK-FOLKETING",
                                            "Member of the Folketing or minister of Denmark",
                                            ListSource.DK_FOLKETING)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            String sex = tag(bio, "sex");
            entities.add(
                    "Mand".equals(sex)
                            ? entity.withGender(Gender.MALE)
                            : "Kvinde".equals(sex) ? entity.withGender(Gender.FEMALE) : entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Folketing open data answered no sitting members; the service changed",
                    ListSource.DK_FOLKETING);
        }
        return entities;
    }

    private static String tag(String xml, String name) {
        Matcher m = Pattern.compile("<" + name + ">([^<]*)</" + name + ">").matcher(xml);
        if (!m.find()) {
            return null;
        }
        String s = m.group(1).strip();
        return s.isEmpty() ? null : s;
    }

    private static LocalDate born(String s) {
        if (s == null || !s.matches("\\d{2}-\\d{2}-\\d{4}")) {
            return null;
        }
        try {
            return LocalDate.of(
                    Integer.parseInt(s.substring(6)),
                    Integer.parseInt(s.substring(3, 5)),
                    Integer.parseInt(s.substring(0, 2)));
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
