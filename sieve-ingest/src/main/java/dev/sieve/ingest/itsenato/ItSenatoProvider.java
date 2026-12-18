package dev.sieve.ingest.itsenato;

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
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Fetches the sitting members of Italy's Senate, the Senato della Repubblica, from the Senate's
 * open data SPARQL endpoint, as politically exposed persons.
 *
 * <p>One SPARQL query over the Senate's OSR ontology selects every {@code osr:Senatore} with an
 * open mandate (no {@code osr:fine}) in the current legislature, or an open life mandate, with
 * name, date and place of birth, mandate type and start, and the current parliamentary group when
 * published. Ids are {@code it-sen-} plus the senator's number from the resource URI. Tagged {@link
 * RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://dati.senato.it/sito/home">dati.senato.it</a>
 */
public final class ItSenatoProvider extends AbstractListProvider {

    /** The current legislature (XIX, from October 2022). */
    static final int LEGISLATURE = 19;

    /** The SPARQL query sent to the endpoint. */
    static final String QUERY =
            """
            PREFIX osr: <http://dati.senato.it/osr/>
            PREFIX foaf: <http://xmlns.com/foaf/0.1/>
            SELECT DISTINCT ?senatore ?nome ?cognome ?dataNascita ?cittaNascita \
            ?provinciaNascita ?tipoMandato ?inizioMandato ?gruppo
            WHERE {
              ?senatore a osr:Senatore ;
                        foaf:firstName ?nome ;
                        foaf:lastName ?cognome ;
                        osr:mandato ?mandato .
              ?mandato osr:inizio ?inizioMandato .
              OPTIONAL { ?mandato osr:legislatura ?leg }
              OPTIONAL { ?mandato osr:tipoMandato ?tipoMandato }
              OPTIONAL { ?mandato osr:fine ?fineMandato }
              FILTER (!BOUND(?fineMandato))
              FILTER (STR(?leg) = "%d" || CONTAINS(LCASE(STR(?tipoMandato)), "vita"))
              OPTIONAL { ?senatore osr:dataNascita ?dataNascita }
              OPTIONAL { ?senatore osr:cittaNascita ?cittaNascita }
              OPTIONAL { ?senatore osr:provinciaNascita ?provinciaNascita }
              OPTIONAL {
                ?senatore osr:aderisce ?adesione .
                ?adesione osr:legislatura ?legAd ;
                          osr:gruppo ?g .
                ?g osr:denominazione ?den .
                ?den osr:titolo ?gruppo .
                OPTIONAL { ?adesione osr:fine ?fineAd }
                OPTIONAL { ?den osr:fine ?fineDen }
                FILTER (STR(?legAd) = "%d" && !BOUND(?fineAd) && !BOUND(?fineDen))
              }
            }
            ORDER BY ?cognome ?nome
            """
                    .formatted(LEGISLATURE, LEGISLATURE);

    private static final String DEFAULT_URL =
            "https://dati.senato.it/sparql?format=json&query="
                    + URLEncoder.encode(QUERY, StandardCharsets.UTF_8);
    private static final String ACCEPT = "application/sparql-results+json, application/json";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Creates a provider that queries the Senate's SPARQL endpoint. */
    public ItSenatoProvider() {
        super(ListSource.IT_SENATO, URI.create(DEFAULT_URL), ACCEPT);
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the SPARQL query URL
     * @param httpClient the HTTP client to use
     */
    public ItSenatoProvider(URI uri, HttpClient httpClient) {
        super(ListSource.IT_SENATO, uri, ACCEPT, httpClient, Duration.ofSeconds(90));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        try {
            return parse(MAPPER.readTree(body));
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Senate SPARQL JSON: " + e.getMessage(),
                    ListSource.IT_SENATO,
                    e);
        }
    }

    /**
     * Builds the entities from a SPARQL JSON answer ({@code results.bindings}). A senator who
     * appears on several rows (for example with two group names) is kept once, from the first row.
     *
     * @param root the SPARQL JSON answer
     * @return one entity per senator
     * @throws ListIngestionException when the answer holds no senator
     */
    static List<SanctionedEntity> parse(JsonNode root) throws ListIngestionException {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode row : root.path("results").path("bindings")) {
            String id = id(value(row, "senatore"));
            String first = value(row, "nome");
            String last = value(row, "cognome");
            if (id == null || first == null || last == null || !seen.add(id)) {
                continue;
            }
            String type = value(row, "tipoMandato");
            boolean forLife = type != null && type.toLowerCase(Locale.ROOT).contains("vita");
            StringBuilder role =
                    new StringBuilder(forLife ? "Senator for life" : "Senator").append(" (Italy)");
            String group = value(row, "gruppo");
            if (group != null) {
                role.append("; group: ").append(group);
            }
            LocalDate since = date(value(row, "inizioMandato"));
            if (since != null) {
                role.append("; since ").append(since);
            }
            LocalDate born = date(value(row, "dataNascita"));
            String place = value(row, "cittaNascita");
            String province = value(row, "provinciaNascita");
            if (place != null && province != null && !province.equalsIgnoreCase(place)) {
                place = place + " (" + province + ")";
            }
            entities.add(
                    new SanctionedEntity(
                            "it-sen-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.IT_SENATO,
                            new NameInfo(
                                    first + " " + last,
                                    first,
                                    last,
                                    null,
                                    null,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of("IT"),
                            List.of(),
                            born == null ? List.of() : List.of(born),
                            place == null ? List.of() : List.of(place),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "IT-SENATO",
                                            "Member of the Senate of the Italian Republic",
                                            ListSource.IT_SENATO)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Senate SPARQL endpoint answered no senators; the data changed",
                    ListSource.IT_SENATO);
        }
        return entities;
    }

    /** The trailing number of a senator URI such as {@code http://dati.senato.it/senatore/1445}. */
    private static String id(String uri) {
        if (uri == null) {
            return null;
        }
        String tail = uri.substring(uri.lastIndexOf('/') + 1).strip();
        return tail.matches("\\d+") ? tail : null;
    }

    /** Reads {@code yyyy-MM-dd} (optionally with a time part) or {@code yyyyMMdd}. */
    private static LocalDate date(String s) {
        if (s == null) {
            return null;
        }
        try {
            if (s.matches("\\d{8}")) {
                return LocalDate.of(
                        Integer.parseInt(s.substring(0, 4)),
                        Integer.parseInt(s.substring(4, 6)),
                        Integer.parseInt(s.substring(6, 8)));
            }
            return s.length() >= 10 ? LocalDate.parse(s.substring(0, 10)) : null;
        } catch (DateTimeException | NumberFormatException e) {
            return null;
        }
    }

    private static String value(JsonNode row, String var) {
        JsonNode v = row.path(var).get("value");
        if (v == null || v.isNull()) {
            return null;
        }
        String s = v.asText().strip();
        return s.isEmpty() ? null : s;
    }
}
