package dev.sieve.ingest.arsenado;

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
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Fetches the senators in office in Argentina's National Senate from the Senate's open data export,
 * as politically exposed persons.
 *
 * <p>The export {@code ExportarListadoSenadores/json} lists the 72 senators with family and given
 * names, province, bloc, party or alliance and term dates. Contact fields are not read. Ids are
 * {@code ar-sen-} plus the Senate's senator id. Tagged {@link RiskTopic#PEP}, so the public site
 * does not publish these records.
 *
 * @see <a href="https://www.senado.gob.ar/micrositios/DatosAbiertos/">Senado de la Nación open
 *     data</a>
 */
public final class ArSenadoProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.senado.gob.ar/micrositios/DatosAbiertos/ExportarListadoSenadores/json";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Creates a provider that reads the Senate open data export. */
    public ArSenadoProvider() {
        super(ListSource.AR_SENADO, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the export URL
     * @param httpClient the HTTP client to use
     */
    public ArSenadoProvider(URI uri, HttpClient httpClient) {
        super(ListSource.AR_SENADO, uri, "application/json", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        try {
            return parse(MAPPER.readTree(body));
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Senate JSON: " + e.getMessage(), ListSource.AR_SENADO, e);
        }
    }

    /**
     * Builds the entities from the export.
     *
     * @param root the export, with {@code table.rows}
     * @return one entity per senator
     */
    static List<SanctionedEntity> parse(JsonNode root) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode r : root.path("table").path("rows")) {
            String id = text(r, "ID");
            String family = text(r, "APELLIDO");
            String given = text(r, "NOMBRE");
            if (id == null || family == null || !seen.add(id)) {
                continue;
            }
            String full = given == null ? family : given + " " + family;
            StringBuilder role = new StringBuilder("Senator of Argentina");
            String province = text(r, "PROVINCIA");
            if (province != null) {
                role.append(" for ").append(province);
            }
            String bloc = text(r, "BLOQUE");
            if (bloc != null) {
                role.append("; bloc: ").append(bloc);
            }
            String party = text(r, "PARTIDO O ALIANZA");
            if (party != null && !party.equalsIgnoreCase(bloc)) {
                role.append("; elected for: ").append(party);
            }
            LocalDate from = date(text(r, "D_REAL"));
            LocalDate to = date(text(r, "C_LEGAL"));
            if (from != null && to != null) {
                role.append("; term ").append(from).append(" to ").append(to);
            }
            entities.add(
                    new SanctionedEntity(
                            "ar-sen-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.AR_SENADO,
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
                            List.of("AR"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "AR-SENADO",
                                            "Senator of Argentina",
                                            ListSource.AR_SENADO)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Senate export had no senators; the export changed", ListSource.AR_SENADO);
        }
        return entities;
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
        return s.isEmpty() || "Sin Datos".equalsIgnoreCase(s) ? null : s;
    }
}
