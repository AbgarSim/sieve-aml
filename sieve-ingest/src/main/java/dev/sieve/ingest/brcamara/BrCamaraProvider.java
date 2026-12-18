package dev.sieve.ingest.brcamara;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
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
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;

/**
 * Fetches the sitting federal deputies of Brazil's Chamber of Deputies (Câmara dos Deputados) from
 * the Chamber's open data API, as politically exposed persons.
 *
 * <p>The provider pages through {@code /api/v2/deputados} (deputies in office), then reads each
 * deputy's record ({@code /api/v2/deputados/{id}}) for the civil name, CPF, gender, date and place
 * of birth. A deputy whose record cannot be read is kept with the list data alone. Ids are {@code
 * br-dep-} plus the Chamber's deputy id. Tagged {@link RiskTopic#PEP}, so the public site does not
 * publish these records.
 *
 * @see <a href="https://dadosabertos.camara.leg.br/swagger/api.html">Câmara dos Deputados open data
 *     API</a>
 */
public final class BrCamaraProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://dadosabertos.camara.leg.br/api/v2/";
    private static final int PAGE_SIZE = 100;
    private static final int MAX_PAGES = 20;
    private static final int PARALLEL = 6;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private volatile List<JsonNode> listed = List.of();
    private volatile Map<String, JsonNode> details = Map.of();

    /** Creates a provider that reads the Chamber of Deputies open data API. */
    public BrCamaraProvider() {
        super(ListSource.BR_CAMARA, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the API base, ending in {@code /api/v2/}
     * @param httpClient the HTTP client to use
     */
    public BrCamaraProvider(URI uri, HttpClient httpClient) {
        super(ListSource.BR_CAMARA, uri, "application/json", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        List<JsonNode> all = new ArrayList<>();
        for (int page = 1; page <= MAX_PAGES; page++) {
            JsonNode data = get(client, page(page)).path("dados");
            if (!data.isArray() || data.isEmpty()) {
                break;
            }
            data.forEach(all::add);
            if (data.size() < PAGE_SIZE) {
                break;
            }
        }
        Map<String, Future<JsonNode>> pending = new LinkedHashMap<>();
        Map<String, JsonNode> read = new HashMap<>();
        Semaphore permits = new Semaphore(PARALLEL);
        int failed = 0;
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (JsonNode d : all) {
                String id = d.path("id").asText("");
                if (id.isEmpty()) {
                    continue;
                }
                URI uri = sourceUri().resolve("deputados/" + id);
                pending.put(
                        id,
                        pool.submit(
                                () -> {
                                    permits.acquire();
                                    try {
                                        return get(client, uri).path("dados");
                                    } finally {
                                        permits.release();
                                    }
                                }));
            }
            for (Map.Entry<String, Future<JsonNode>> e : pending.entrySet()) {
                try {
                    read.put(e.getKey(), e.getValue().get());
                } catch (ExecutionException ex) {
                    failed++;
                    log.warn(
                            "Chamber of Deputies record not read [id={}, cause={}]",
                            e.getKey(),
                            ex.getCause().getMessage());
                }
            }
        }
        if (failed > all.size() / 10) {
            throw new IOException(
                    "Chamber of Deputies records failed for " + failed + " of " + all.size());
        }
        log.info("Chamber of Deputies fetched [deputies={}, records={}]", all.size(), read.size());
        listed = all;
        details = read;
        return builder.uri(page(1)).GET().build();
    }

    private URI page(int page) {
        return sourceUri()
                .resolve(
                        "deputados?ordem=ASC&ordenarPor=nome&itens="
                                + PAGE_SIZE
                                + "&pagina="
                                + page);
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
                    "Chamber of Deputies API failed [uri="
                            + uri
                            + ", status="
                            + r.statusCode()
                            + "]");
        }
        return MAPPER.readTree(r.body());
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<JsonNode> items = listed;
        if (items.isEmpty()) {
            try {
                items = new ArrayList<>();
                MAPPER.readTree(body).path("dados").forEach(items::add);
            } catch (IOException e) {
                throw new ListIngestionException(
                        "Failed to parse Chamber of Deputies JSON: " + e.getMessage(),
                        ListSource.BR_CAMARA,
                        e);
            }
        }
        return parse(items, details);
    }

    /**
     * Builds the entities from the deputy list and the deputies' records.
     *
     * @param items the deputies in office, as listed
     * @param records each deputy's record ({@code dados}) by deputy id; may miss some
     * @return one entity per deputy
     */
    static List<SanctionedEntity> parse(List<JsonNode> items, Map<String, JsonNode> records) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode d : items) {
            String id = text(d, "id");
            String listName = text(d, "nome");
            if (id == null || listName == null || !seen.add(id)) {
                continue;
            }
            JsonNode rec = records.getOrDefault(id, MAPPER.createObjectNode());
            String civil = text(rec, "nomeCivil");
            String primary = civil != null ? civil : listName;
            List<NameInfo> aliases = new ArrayList<>();
            if (!listName.equalsIgnoreCase(primary)) {
                aliases.add(name(listName, NameType.AKA));
            }
            List<Identifier> ids = new ArrayList<>();
            String cpf = text(rec, "cpf");
            if (cpf != null && cpf.matches("\\d{11}")) {
                ids.add(new Identifier(IdentifierType.TAX_ID, cpf, "BR", "CPF"));
            }
            LocalDate born = date(text(rec, "dataNascimento"));
            String town = text(rec, "municipioNascimento");
            String state = text(rec, "ufNascimento");
            String place = town == null ? null : state == null ? town : town + ", " + state;
            JsonNode status = rec.path("ultimoStatus");
            StringBuilder role = new StringBuilder("Federal Deputy of Brazil");
            String uf = text(d, "siglaUf");
            if (uf != null) {
                role.append(" for ").append(uf);
            }
            String party = text(d, "siglaPartido");
            if (party != null) {
                role.append("; party: ").append(party);
            }
            String situation = text(status, "situacao");
            if (situation != null) {
                role.append("; status: ").append(situation);
            }
            LocalDate since = date(text(status, "data"));
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "br-dep-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.BR_CAMARA,
                            name(primary, NameType.PRIMARY),
                            aliases,
                            List.of(),
                            ids,
                            List.of("BR"),
                            List.of(),
                            born == null ? List.of() : List.of(born),
                            place == null ? List.of() : List.of(place),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "BR-CAMARA",
                                            "Federal Deputy of Brazil",
                                            ListSource.BR_CAMARA)),
                            since == null ? null : since.atStartOfDay(ZoneOffset.UTC).toInstant(),
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            String sex = text(rec, "sexo");
            entities.add(
                    "M".equals(sex)
                            ? entity.withGender(Gender.MALE)
                            : "F".equals(sex) ? entity.withGender(Gender.FEMALE) : entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Chamber of Deputies API answered no deputies; the API changed",
                    ListSource.BR_CAMARA);
        }
        return entities;
    }

    private static NameInfo name(String full, NameType type) {
        return new NameInfo(
                full, null, null, null, null, type, NameStrength.STRONG, ScriptType.LATIN);
    }

    private static LocalDate date(String s) {
        if (s == null || s.length() < 10) {
            return null;
        }
        try {
            return LocalDate.parse(s.substring(0, 10));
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
