package dev.sieve.ingest.bosenado;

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
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Fetches the sitting senators of Bolivia's Chamber of Senators (Cámara de Senadores) from the JSON
 * endpoint behind the Senate's website, as politically exposed persons.
 *
 * <p>The endpoint ({@code apisi.senado.gob.bo/page/senadores}) answers every senator record it
 * holds: titular senators and their alternates, of this term and earlier ones. Only active records
 * ({@code statusCode} "A") of titular senators (no {@code titular_id}) are read, with name, date
 * and place of birth, and party. The gender field holds a catalogue id: 183 for men and 52 for
 * women in the answer read on 20 December 2026; other values are left out. The department field
 * also holds a catalogue id without names and is not read, nor are e-mail addresses and photos. Ids
 * are {@code bo-sen-} plus the record id. Tagged {@link RiskTopic#PEP}, so the public site does not
 * publish these records.
 *
 * @see <a href="https://senado.gob.bo/">Cámara de Senadores de Bolivia</a>
 */
public final class BoSenadoProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://apisi.senado.gob.bo/page/senadores";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Creates a provider that reads the Senate's senators endpoint. */
    public BoSenadoProvider() {
        super(ListSource.BO_SENADO, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the senators endpoint
     * @param httpClient the HTTP client to use
     */
    public BoSenadoProvider(URI uri, HttpClient httpClient) {
        super(ListSource.BO_SENADO, uri, "application/json", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        JsonNode data;
        try {
            data = MAPPER.readTree(body).path("data");
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Bolivian Senate JSON: " + e.getMessage(),
                    ListSource.BO_SENADO,
                    e);
        }
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode s : data) {
            if (!"A".equals(text(s, "statusCode")) || text(s, "titular_id") != null) {
                continue;
            }
            SanctionedEntity e = entity(s);
            if (e != null) {
                entities.add(e);
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Bolivian Senate answer holds no active senators; the endpoint changed",
                    ListSource.BO_SENADO);
        }
        return entities;
    }

    private static SanctionedEntity entity(JsonNode s) {
        String given = text(s, "nombre");
        String family = text(s, "apellidos");
        String full = ((given == null ? "" : given) + " " + (family == null ? "" : family)).strip();
        if (full.isEmpty() || text(s, "id") == null) {
            return null;
        }
        LocalDate born = date(text(s, "fecha_nacimiento"));
        String place = text(s, "lugar_nacimiento");
        if (place != null) {
            place = place.replaceAll("\\s*-\\s*", " - ");
        }
        StringBuilder role = new StringBuilder("Senator, Chamber of Senators of Bolivia");
        String party = text(s.path("bancada"), "nombre");
        String acronym = text(s.path("bancada"), "sigla");
        if (party != null) {
            role.append("; party: ").append(party);
            if (acronym != null && !acronym.equals(party)) {
                role.append(" (").append(acronym).append(')');
            }
        }
        Gender gender =
                switch (String.valueOf(text(s, "genero"))) {
                    case "183" -> Gender.MALE;
                    case "52" -> Gender.FEMALE;
                    default -> null;
                };
        return new SanctionedEntity(
                "bo-sen-" + text(s, "id"),
                EntityType.INDIVIDUAL,
                ListSource.BO_SENADO,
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
                List.of("BO"),
                List.of(),
                born == null ? List.of() : List.of(born),
                place == null ? List.of() : List.of(place),
                gender,
                null,
                role.toString(),
                List.of(),
                null,
                List.of(
                        new SanctionsProgram(
                                "BO-SENADO",
                                "Member of the Chamber of Senators of Bolivia",
                                ListSource.BO_SENADO)),
                null,
                Instant.now(),
                Set.of(RiskTopic.PEP),
                List.of(),
                List.of());
    }

    private static LocalDate date(String value) {
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(value.length() > 10 ? value.substring(0, 10) : value);
        } catch (DateTimeException e) {
            return null;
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
