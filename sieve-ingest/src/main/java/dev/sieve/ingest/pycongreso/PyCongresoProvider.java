package dev.sieve.ingest.pycongreso;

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

/**
 * Fetches the members of Paraguay's Congress, deputies and senators of every legislative period
 * since 1968, from the Congress's open data API, as politically exposed persons.
 *
 * <p>The API ({@code /opendata/api/data/parlamentario/}) answers one JSON array with a record per
 * mandate: a member who sat in several periods or both chambers has one record, and one id, for
 * each. Every record is read, so former members are included; the chamber, period, seat type
 * (titular, alternate or senator for life), department, party and parliamentary bloc go into the
 * remarks. Email and telephone fields are not read; the photo links are plain {@code http} and are
 * not read either. Names are kept as written, given names first. Ids are {@code py-cong-} plus the
 * Congress's {@code idParlamentario}. Tagged {@link RiskTopic#PEP}, so the public site does not
 * publish these records.
 *
 * @see <a href="https://datos.congreso.gov.py/">Congreso Nacional del Paraguay, datos abiertos</a>
 */
public final class PyCongresoProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://datos.congreso.gov.py/opendata/api/data/parlamentario/?limit=100000";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Creates a provider that reads the Congress's open data API. */
    public PyCongresoProvider() {
        super(ListSource.PY_CONGRESO, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the members URL
     * @param httpClient the HTTP client to use
     */
    public PyCongresoProvider(URI uri, HttpClient httpClient) {
        super(ListSource.PY_CONGRESO, uri, "application/json", httpClient, Duration.ofSeconds(90));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        try {
            return parse(MAPPER.readTree(body));
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Paraguay Congress JSON: " + e.getMessage(),
                    ListSource.PY_CONGRESO,
                    e);
        }
    }

    /**
     * Builds the entities from the members answer.
     *
     * @param root the answer, an array of mandate records
     * @return one entity per mandate record
     * @throws ListIngestionException if the answer holds no members
     */
    static List<SanctionedEntity> parse(JsonNode root) throws ListIngestionException {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode m : root) {
            String id = text(m, "idParlamentario");
            String given = text(m, "nombres");
            String family = text(m, "apellidos");
            if (id == null || given == null || family == null || !seen.add(id)) {
                continue;
            }
            entities.add(
                    new SanctionedEntity(
                            "py-cong-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.PY_CONGRESO,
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
                            List.of("PY"),
                            List.of(),
                            List.of(),
                            List.of(),
                            remarks(m),
                            List.of(
                                    new SanctionsProgram(
                                            "PY-CONGRESO",
                                            "Member of the Congress of Paraguay",
                                            ListSource.PY_CONGRESO)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Paraguay Congress API answered no members; the API changed",
                    ListSource.PY_CONGRESO);
        }
        return entities;
    }

    private static String remarks(JsonNode m) {
        boolean senate = "CAMARA DE SENADORES".equalsIgnoreCase(text(m, "camaraParlamentario"));
        String type = text(m, "tipoParlamentario");
        StringBuilder role = new StringBuilder();
        if ("VITALICIO".equalsIgnoreCase(type)) {
            role.append("Senator for life, Senate of Paraguay");
        } else {
            if ("SUPLENTE".equalsIgnoreCase(type)) {
                role.append(senate ? "Alternate senator" : "Alternate deputy");
            } else {
                role.append(senate ? "Senator" : "Deputy");
            }
            role.append(senate ? ", Senate of Paraguay" : ", Chamber of Deputies of Paraguay");
        }
        String period = text(m, "periodoLegislativo");
        if (period != null) {
            role.append("; period: ").append(period);
        }
        String department = text(m, "departamento");
        if (department != null) {
            role.append("; department: ").append(department);
        }
        String party = text(m, "partidoPolitico");
        if (party != null) {
            role.append("; party: ").append(party);
        }
        String bloc = text(m, "bancada");
        if (bloc != null) {
            role.append("; bloc: ").append(bloc);
            String office = text(m, "cargoBancada");
            if (office != null && !"MIEMBRO".equalsIgnoreCase(office)) {
                role.append(" (").append(office).append(")");
            }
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
