package dev.sieve.ingest.brsenado;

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
 * Fetches the senators in office in Brazil's Federal Senate from the Senate's open data API, as
 * politically exposed persons.
 *
 * <p>The provider reads {@code /dadosabertos/senador/lista/atual.json} (senators in office,
 * substitutes sitting in place of a senator included), then each senator's record ({@code
 * /dadosabertos/senador/{code}.json}) for the date and place of birth. A senator whose record
 * cannot be read is kept with the list data alone. Ids are {@code br-sen-} plus the Senate's
 * parliamentarian code. Tagged {@link RiskTopic#PEP}, so the public site does not publish these
 * records.
 *
 * @see <a href="https://legis.senado.leg.br/dadosabertos/docs/">Senado Federal open data</a>
 */
public final class BrSenadoProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://legis.senado.leg.br/dadosabertos/senador/";
    private static final int PARALLEL = 4;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private volatile Map<String, JsonNode> details = Map.of();

    /** Creates a provider that reads the Senate open data API. */
    public BrSenadoProvider() {
        super(ListSource.BR_SENADO, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the API base, ending in {@code /senador/}
     * @param httpClient the HTTP client to use
     */
    public BrSenadoProvider(URI uri, HttpClient httpClient) {
        super(ListSource.BR_SENADO, uri, "application/json", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        URI list = sourceUri().resolve("lista/atual.json");
        List<JsonNode> senators = senators(get(client, list));
        Map<String, Future<JsonNode>> pending = new LinkedHashMap<>();
        Map<String, JsonNode> read = new HashMap<>();
        Semaphore permits = new Semaphore(PARALLEL);
        int failed = 0;
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (JsonNode s : senators) {
                String code = text(s.path("IdentificacaoParlamentar"), "CodigoParlamentar");
                if (code == null || !code.matches("\\d+")) {
                    continue;
                }
                URI uri = sourceUri().resolve(code + ".json");
                pending.put(
                        code,
                        pool.submit(
                                () -> {
                                    permits.acquire();
                                    try {
                                        return get(client, uri)
                                                .path("DetalheParlamentar")
                                                .path("Parlamentar");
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
                            "Senate record not read [code={}, cause={}]",
                            e.getKey(),
                            ex.getCause().getMessage());
                }
            }
        }
        if (failed > senators.size() / 10) {
            throw new IOException("Senate records failed for " + failed + " of " + senators.size());
        }
        log.info("Senate fetched [senators={}, records={}]", senators.size(), read.size());
        details = read;
        return builder.uri(list).GET().build();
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
                    "Senate API failed [uri=" + uri + ", status=" + r.statusCode() + "]");
        }
        return MAPPER.readTree(r.body());
    }

    /**
     * Reads the senators from the in-office list.
     *
     * @param root the {@code lista/atual.json} answer
     * @return the {@code Parlamentar} entries
     */
    static List<JsonNode> senators(JsonNode root) {
        JsonNode p =
                root.path("ListaParlamentarEmExercicio").path("Parlamentares").path("Parlamentar");
        List<JsonNode> out = new ArrayList<>();
        if (p.isArray()) {
            p.forEach(out::add);
        } else if (p.isObject()) {
            out.add(p);
        }
        return out;
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        try {
            return parse(senators(MAPPER.readTree(body)), details);
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Senate JSON: " + e.getMessage(), ListSource.BR_SENADO, e);
        }
    }

    /**
     * Builds the entities from the senators and their records.
     *
     * @param senators the in-office list entries
     * @param records each senator's record ({@code Parlamentar}) by code; may miss some
     * @return one entity per senator
     */
    static List<SanctionedEntity> parse(List<JsonNode> senators, Map<String, JsonNode> records) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode s : senators) {
            JsonNode id = s.path("IdentificacaoParlamentar");
            String code = text(id, "CodigoParlamentar");
            String full = text(id, "NomeCompletoParlamentar");
            String used = text(id, "NomeParlamentar");
            String primary = full != null ? full : used;
            if (code == null || primary == null || !seen.add(code)) {
                continue;
            }
            List<NameInfo> aliases = new ArrayList<>();
            if (used != null && !used.equalsIgnoreCase(primary)) {
                aliases.add(name(used, NameType.AKA));
            }
            JsonNode basic =
                    records.getOrDefault(code, MAPPER.createObjectNode())
                            .path("DadosBasicosParlamentar");
            LocalDate born = date(text(basic, "DataNascimento"));
            String town = text(basic, "Naturalidade");
            String state = text(basic, "UfNaturalidade");
            String place = town == null ? null : state == null ? town : town + ", " + state;
            StringBuilder role = new StringBuilder("Senator of Brazil");
            String uf = text(id, "UfParlamentar");
            if (uf != null) {
                role.append(" for ").append(uf);
            }
            String seat = text(s.path("Mandato"), "DescricaoParticipacao");
            if (seat != null && !"Titular".equalsIgnoreCase(seat)) {
                role.append(" (").append(seat).append(" in office)");
            }
            String party = text(id, "SiglaPartidoParlamentar");
            if (party != null) {
                role.append("; party: ").append(party);
            }
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "br-sen-" + code,
                            EntityType.INDIVIDUAL,
                            ListSource.BR_SENADO,
                            name(primary, NameType.PRIMARY),
                            aliases,
                            List.of(),
                            List.of(),
                            List.of("BR"),
                            List.of(),
                            born == null ? List.of() : List.of(born),
                            place == null ? List.of() : List.of(place),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "BR-SENADO",
                                            "Senator of Brazil",
                                            ListSource.BR_SENADO)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            String sex = text(id, "SexoParlamentar");
            entities.add(
                    "Masculino".equalsIgnoreCase(sex)
                            ? entity.withGender(Gender.MALE)
                            : "Feminino".equalsIgnoreCase(sex)
                                    ? entity.withGender(Gender.FEMALE)
                                    : entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Senate API answered no senators; the API changed", ListSource.BR_SENADO);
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
