package dev.sieve.ingest.nostorting;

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
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches today's representatives of the Norwegian Storting from the Storting's open data service,
 * as politically exposed persons.
 *
 * <p>The export {@code dagensrepresentanter} lists everyone sitting in the Storting today,
 * substitutes who are sitting included, with given and family name, date of birth, gender, county
 * and party. Ids are {@code no-mp-} plus the Storting's person id. Tagged {@link RiskTopic#PEP}, so
 * the public site does not publish these records.
 *
 * @see <a href="https://data.stortinget.no/">Stortinget open data</a>
 */
public final class NoStortingProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://data.stortinget.no/eksport/dagensrepresentanter?format=json";
    private static final Pattern MS_DATE = Pattern.compile("/Date\\((-?\\d+)([+-]\\d{4})?\\)/");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Creates a provider that reads the Storting open data export. */
    public NoStortingProvider() {
        super(ListSource.NO_STORTING, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the export
     * @param httpClient the HTTP client to use
     */
    public NoStortingProvider(URI uri, HttpClient httpClient) {
        super(ListSource.NO_STORTING, uri, "application/json", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        try {
            return parse(MAPPER.readTree(body));
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Storting JSON: " + e.getMessage(), ListSource.NO_STORTING, e);
        }
    }

    /**
     * Builds the entities from the export.
     *
     * @param root the parsed export
     * @return one entity per representative
     */
    static List<SanctionedEntity> parse(JsonNode root) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode m : root.path("dagensrepresentanter_liste")) {
            String id = text(m, "id");
            String given = text(m, "fornavn");
            String family = text(m, "etternavn");
            if (id == null || given == null || family == null || !seen.add(id)) {
                continue;
            }
            LocalDate born = msDate(text(m, "foedselsdato"));
            StringBuilder role = new StringBuilder("Member of the Storting of Norway");
            if (m.path("vara_representant").asBoolean(false)) {
                role.append(" (sitting substitute)");
            }
            String county = text(m.path("fylke"), "navn");
            if (county != null) {
                role.append(" for ").append(county);
            }
            String party = text(m.path("parti"), "navn");
            if (party != null) {
                role.append("; party: ").append(party);
            }
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "no-mp-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.NO_STORTING,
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
                            List.of("NO"),
                            List.of(),
                            born == null ? List.of() : List.of(born),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "NO-STORTING",
                                            "Member of the Storting of Norway",
                                            ListSource.NO_STORTING)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            int gender = m.path("kjoenn").asInt(0);
            entities.add(
                    gender == 2
                            ? entity.withGender(Gender.MALE)
                            : gender == 1 ? entity.withGender(Gender.FEMALE) : entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Storting export answered no representatives; the export changed",
                    ListSource.NO_STORTING);
        }
        return entities;
    }

    /**
     * Reads a .NET JSON date such as {@code /Date(461282400000+0200)/} as the local date it names.
     *
     * @param s the value
     * @return the date, or {@code null}
     */
    static LocalDate msDate(String s) {
        if (s == null) {
            return null;
        }
        Matcher mt = MS_DATE.matcher(s);
        if (!mt.find()) {
            return null;
        }
        long ms = Long.parseLong(mt.group(1));
        int offsetSeconds = 0;
        if (mt.group(2) != null) {
            String o = mt.group(2);
            int sign = o.charAt(0) == '-' ? -1 : 1;
            offsetSeconds =
                    sign
                            * (Integer.parseInt(o.substring(1, 3)) * 3600
                                    + Integer.parseInt(o.substring(3, 5)) * 60);
        }
        return Instant.ofEpochMilli(ms)
                .atOffset(ZoneOffset.ofTotalSeconds(offsetSeconds))
                .toLocalDate();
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
