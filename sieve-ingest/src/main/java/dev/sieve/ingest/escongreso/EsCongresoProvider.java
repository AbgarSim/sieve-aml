package dev.sieve.ingest.escongreso;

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
import dev.sieve.ingest.StableIds;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the sitting members of Spain's Congress of Deputies (Congreso de los Diputados) from the
 * Congress's open data, as politically exposed persons.
 *
 * <p>The open data page links a JSON file of the deputies in office ({@code DiputadosActivos})
 * whose name carries the time it was generated, so the provider reads the page first and follows
 * the link. Each record gives the name (family names, comma, given name), constituency, electoral
 * list, parliamentary group and the date the deputy took up the seat; the Congress publishes no id
 * and no date of birth there. Ids are {@code es-cd-} plus a hash of the listed name. Tagged {@link
 * RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://www.congreso.es/es/opendata/diputados">Congreso de los Diputados, open
 *     data</a>
 */
public final class EsCongresoProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.congreso.es/es/opendata/diputados";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final DateTimeFormatter DMY = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final Pattern LINK =
            Pattern.compile("href=\"([^\"]*/opendata/diputados/DiputadosActivos__\\d+\\.json)\"");

    /** Creates a provider that reads the Congress's open data page. */
    public EsCongresoProvider() {
        super(ListSource.ES_CONGRESO, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the open data page that links the deputies file
     * @param httpClient the HTTP client to use
     */
    public EsCongresoProvider(URI uri, HttpClient httpClient) {
        super(ListSource.ES_CONGRESO, uri, "application/json", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        HttpResponse<byte[]> page =
                client.send(
                        HttpRequest.newBuilder(sourceUri())
                                .timeout(Duration.ofSeconds(60))
                                .header("Accept", "text/html")
                                .header("User-Agent", "sieve-aml/1.0")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (page.statusCode() != 200) {
            throw new IOException(
                    "Congress open data page failed [status=" + page.statusCode() + "]");
        }
        URI file =
                dataLink(new String(page.body(), StandardCharsets.UTF_8), sourceUri())
                        .orElseThrow(
                                () ->
                                        new IOException(
                                                "Congress open data page links no active"
                                                        + " deputies file; the page changed"));
        log.info("Congress deputies file found [uri={}]", file);
        return builder.uri(file).GET().build();
    }

    /**
     * Finds the JSON file of deputies in office on the open data page.
     *
     * @param html the open data page
     * @param base the page's address, to resolve a relative link
     * @return the file's address, or empty if the page links none
     */
    static Optional<URI> dataLink(String html, URI base) {
        Matcher m = LINK.matcher(html);
        return m.find() ? Optional.of(base.resolve(m.group(1))) : Optional.empty();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        try {
            return parse(MAPPER.readTree(body));
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Congress deputies JSON: " + e.getMessage(),
                    ListSource.ES_CONGRESO,
                    e);
        }
    }

    /**
     * Builds the entities from the deputies file.
     *
     * @param root the file, an array of deputies
     * @return one entity per deputy
     */
    static List<SanctionedEntity> parse(JsonNode root) {
        StableIds ids = new StableIds("es-cd-");
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode d : root) {
            String listed = text(d, "NOMBRE");
            if (listed == null) {
                continue;
            }
            int comma = listed.indexOf(',');
            String family = comma < 0 ? null : listed.substring(0, comma).strip();
            String given = comma < 0 ? null : listed.substring(comma + 1).strip();
            String full = comma < 0 ? listed : given + " " + family;
            StringBuilder role = new StringBuilder("Member of the Congress of Deputies of Spain");
            String constituency = text(d, "CIRCUNSCRIPCION");
            if (constituency != null) {
                role.append(" for ").append(constituency);
            }
            String group = text(d, "GRUPOPARLAMENTARIO");
            if (group != null) {
                role.append("; group: ").append(group);
            }
            String list = text(d, "FORMACIONELECTORAL");
            if (list != null) {
                role.append("; electoral list: ").append(list);
            }
            LocalDate since = date(text(d, "FECHAALTA"));
            if (since != null) {
                role.append("; since ").append(since);
            }
            entities.add(
                    new SanctionedEntity(
                            ids.next(listed),
                            EntityType.INDIVIDUAL,
                            ListSource.ES_CONGRESO,
                            new NameInfo(
                                    full,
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
                            List.of("ES"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "ES-CONGRESO",
                                            "Member of the Congress of Deputies of Spain",
                                            ListSource.ES_CONGRESO)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Congress deputies file had no deputies; the file changed",
                    ListSource.ES_CONGRESO);
        }
        return entities;
    }

    private static LocalDate date(String s) {
        if (s == null) {
            return null;
        }
        try {
            return LocalDate.parse(s, DMY);
        } catch (DateTimeException e) {
            return null;
        }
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
