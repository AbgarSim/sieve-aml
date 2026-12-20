package dev.sieve.ingest.paasamblea;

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
import java.util.List;
import java.util.Set;

/**
 * Fetches the deputies of Panama's National Assembly (Asamblea Nacional) from the JSON endpoint
 * behind the Assembly's list of deputies, as politically exposed persons.
 *
 * <p>The endpoint ({@code /Data/Diputado/List}, with a page size of 0 for every deputy) gives each
 * deputy's given names and family names, party, province, electoral circuit and alternates
 * (suplentes). Names are kept in the capitals the Assembly uses, with repeated spaces closed up.
 * The alternates are named in the remarks only. E-mail addresses, photos and the CV files are not
 * read. Ids are {@code pa-an-} plus the deputy's id. Tagged {@link RiskTopic#PEP}, so the public
 * site does not publish these records.
 *
 * @see <a href="https://www.asamblea.gob.pa/Page/diputados">Asamblea Nacional de Panamá:
 *     diputados</a>
 */
public final class PaAsambleaProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.asamblea.gob.pa/Data/Diputado/List?page=1&pageSize=0&search=";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Creates a provider that reads the Assembly's deputies endpoint. */
    public PaAsambleaProvider() {
        super(ListSource.PA_ASAMBLEA, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the deputies endpoint
     * @param httpClient the HTTP client to use
     */
    public PaAsambleaProvider(URI uri, HttpClient httpClient) {
        super(ListSource.PA_ASAMBLEA, uri, "application/json", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        JsonNode data;
        try {
            data = MAPPER.readTree(body).path("data");
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Panama National Assembly JSON: " + e.getMessage(),
                    ListSource.PA_ASAMBLEA,
                    e);
        }
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode d : data) {
            SanctionedEntity e = entity(d);
            if (e != null) {
                entities.add(e);
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Panama National Assembly answer holds no deputies; the endpoint changed",
                    ListSource.PA_ASAMBLEA);
        }
        return entities;
    }

    private static SanctionedEntity entity(JsonNode d) {
        JsonNode person = d.path("Persona");
        String given = text(person, "Nombres");
        String family = text(person, "Apellidos");
        String full = text(person, "Nombre_Completo");
        if (full == null) {
            full = ((given == null ? "" : given) + " " + (family == null ? "" : family)).strip();
        }
        String id = text(d, "ID");
        if (full.isEmpty() || id == null) {
            return null;
        }
        StringBuilder role = new StringBuilder("Deputy, National Assembly of Panama");
        append(role, "; party: ", text(d, "Partido"));
        append(role, "; province: ", text(d, "Provincia"));
        append(role, "; circuit: ", text(d, "Circuito"));
        append(role, "; alternates: ", text(d, "Suplentes"));
        return new SanctionedEntity(
                "pa-an-" + id,
                EntityType.INDIVIDUAL,
                ListSource.PA_ASAMBLEA,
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
                List.of("PA"),
                List.of(),
                List.of(),
                List.of(),
                role.toString(),
                List.of(
                        new SanctionsProgram(
                                "PA-ASAMBLEA",
                                "Deputy of the National Assembly of Panama",
                                ListSource.PA_ASAMBLEA)),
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

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull()) {
            return null;
        }
        String s = v.asText().replaceAll("\\s+", " ").strip();
        return s.isEmpty() ? null : s;
    }
}
