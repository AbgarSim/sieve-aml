package dev.sieve.ingest.usleg;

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
import dev.sieve.ingest.CsvRows;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Fetches the current members of the US state legislatures from the per-state CSV files that Open
 * States publishes, as politically exposed persons.
 *
 * <p>Open States keeps one file of current legislators for each state, the District of Columbia and
 * Puerto Rico ({@code https://data.openstates.org/people/current/<state>.csv}), with the Open Civic
 * Data person id, name, party, chamber, district, gender and, for some, the date of birth. The
 * provider reads every file, four at a time. Ids are {@code us-leg-} plus the person's id. The data
 * is dedicated to the public domain (CC0). Tagged {@link RiskTopic#PEP}, so the public site does
 * not publish these records.
 *
 * @see <a href="https://open.pluralpolicy.com/data/">Open States data downloads</a>
 */
public final class UsStateLegislatorsProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://data.openstates.org/people/current/";

    /** The states, DC and Puerto Rico, by postal code, with their names. */
    static final Map<String, String> STATES = states();

    private volatile Map<String, String> files = Map.of();

    /** Creates a provider that reads the Open States current-legislator files. */
    public UsStateLegislatorsProvider() {
        super(ListSource.US_STATE_LEGISLATORS, URI.create(DEFAULT_URL), "text/csv");
    }

    /**
     * Creates a provider with a custom base URI and HTTP client (for testing).
     *
     * @param uri the folder that holds the {@code <state>.csv} files, ending in a slash
     * @param httpClient the HTTP client to use
     */
    public UsStateLegislatorsProvider(URI uri, HttpClient httpClient) {
        super(ListSource.US_STATE_LEGISLATORS, uri, "text/csv", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        Map<String, Future<String>> pending = new LinkedHashMap<>();
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            for (String state : STATES.keySet()) {
                URI uri = sourceUri().resolve(state + ".csv");
                pending.put(state, pool.submit(() -> get(client, uri)));
            }
            Map<String, String> all = new LinkedHashMap<>();
            for (Map.Entry<String, Future<String>> e : pending.entrySet()) {
                try {
                    String text = e.getValue().get();
                    if (text != null) {
                        all.put(e.getKey(), text);
                    }
                } catch (java.util.concurrent.ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    if (cause instanceof IOException io) {
                        throw io;
                    }
                    throw new IOException(cause);
                }
            }
            log.info("US state legislator files fetched [states={}]", all.size());
            files = all;
        } finally {
            pool.shutdownNow();
        }
        return builder.uri(sourceUri().resolve("ak.csv")).GET().build();
    }

    private static String get(HttpClient client, URI uri) throws IOException, InterruptedException {
        HttpResponse<byte[]> r =
                client.send(
                        HttpRequest.newBuilder(uri)
                                .timeout(Duration.ofSeconds(60))
                                .header("User-Agent", "sieve-aml/1.0")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (r.statusCode() == 404) {
            return null;
        }
        if (r.statusCode() != 200) {
            throw new IOException(
                    "Open States legislator file failed [uri="
                            + uri
                            + ", status="
                            + r.statusCode()
                            + "]");
        }
        return new String(r.body(), StandardCharsets.UTF_8);
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        Map<String, String> all = files;
        if (all.isEmpty()) {
            all = Map.of("ak", new String(body, StandardCharsets.UTF_8));
        }
        return parse(all);
    }

    /**
     * Builds the entities from the state files.
     *
     * @param files each file's text by lower-case postal code
     * @return one entity per legislator
     */
    static List<SanctionedEntity> parse(Map<String, String> files) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Map.Entry<String, String> file : files.entrySet()) {
            String state = file.getKey().toLowerCase(Locale.ROOT);
            List<List<String>> rows = CsvRows.parse(file.getValue());
            if (rows.isEmpty()) {
                continue;
            }
            Map<String, Integer> header = new HashMap<>();
            List<String> head = rows.get(0);
            for (int i = 0; i < head.size(); i++) {
                header.put(head.get(i).strip().toLowerCase(Locale.ROOT), i);
            }
            if (!header.containsKey("id") || !header.containsKey("name")) {
                throw new ListIngestionException(
                        "Open States file for "
                                + state
                                + " has no id or name column; the format changed",
                        ListSource.US_STATE_LEGISLATORS);
            }
            for (List<String> row : rows.subList(1, rows.size())) {
                SanctionedEntity e = entity(state, header, row);
                if (e != null && seen.add(e.id())) {
                    entities.add(e);
                }
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Open States files held no legislators; the format changed",
                    ListSource.US_STATE_LEGISLATORS);
        }
        return entities;
    }

    private static SanctionedEntity entity(
            String state, Map<String, Integer> header, List<String> row) {
        String id = field(header, row, "id");
        String name = field(header, row, "name");
        if (id == null || name == null) {
            return null;
        }
        String key = id.startsWith("ocd-person/") ? id.substring("ocd-person/".length()) : id;
        String given = field(header, row, "given_name");
        String family = field(header, row, "family_name");
        List<NameInfo> aliases = new ArrayList<>();
        if (given != null && family != null) {
            String formal = given + " " + family;
            if (!formal.equalsIgnoreCase(name)) {
                aliases.add(
                        new NameInfo(
                                formal,
                                given,
                                family,
                                null,
                                null,
                                NameType.AKA,
                                NameStrength.STRONG,
                                ScriptType.LATIN));
            }
        }

        String stateName = STATES.getOrDefault(state, state.toUpperCase(Locale.ROOT));
        String chamber = field(header, row, "current_chamber");
        String district = field(header, row, "current_district");
        String party = field(header, row, "current_party");
        String house = chamberName(state, chamber);
        StringBuilder role = new StringBuilder("Member of the ").append(stateName);
        role.append(" ").append(house);
        if (district != null) {
            role.append(", district ").append(district);
        }
        if (party != null) {
            role.append("; party: ").append(party);
        }

        LocalDate born = date(field(header, row, "birth_date"));
        SanctionedEntity entity =
                new SanctionedEntity(
                        "us-leg-" + key,
                        EntityType.INDIVIDUAL,
                        ListSource.US_STATE_LEGISLATORS,
                        new NameInfo(
                                name,
                                given,
                                family,
                                null,
                                null,
                                NameType.PRIMARY,
                                NameStrength.STRONG,
                                ScriptType.LATIN),
                        aliases,
                        List.of(),
                        List.of(),
                        List.of("US"),
                        List.of(),
                        born == null ? List.of() : List.of(born),
                        List.of(),
                        role.toString(),
                        List.of(
                                new SanctionsProgram(
                                        "US-" + state.toUpperCase(Locale.ROOT) + "-LEGISLATURE",
                                        stateName + " " + house,
                                        ListSource.US_STATE_LEGISLATORS)),
                        null,
                        Instant.now(),
                        Set.of(RiskTopic.PEP),
                        List.of());
        String gender = field(header, row, "gender");
        if (gender != null) {
            String g = gender.toLowerCase(Locale.ROOT);
            if (g.equals("male") || g.equals("m")) {
                return entity.withGender(Gender.MALE);
            }
            if (g.equals("female") || g.equals("f")) {
                return entity.withGender(Gender.FEMALE);
            }
        }
        return entity;
    }

    private static String chamberName(String state, String chamber) {
        if ("upper".equals(chamber)) {
            return "Senate";
        }
        if ("lower".equals(chamber)) {
            return "House";
        }
        if ("legislature".equals(chamber)) {
            return "dc".equals(state) ? "Council" : "Legislature";
        }
        return "legislature";
    }

    private static LocalDate date(String value) {
        if (value == null || value.length() < 10) {
            return null;
        }
        try {
            return LocalDate.parse(value.substring(0, 10));
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static String field(Map<String, Integer> header, List<String> row, String column) {
        Integer i = header.get(column);
        if (i == null) {
            return null;
        }
        String v = CsvRows.field(row, i);
        if (v == null) {
            return null;
        }
        v = v.strip();
        return v.isEmpty() ? null : v;
    }

    private static Map<String, String> states() {
        String[] pairs = {
            "al",
            "Alabama",
            "ak",
            "Alaska",
            "az",
            "Arizona",
            "ar",
            "Arkansas",
            "ca",
            "California",
            "co",
            "Colorado",
            "ct",
            "Connecticut",
            "de",
            "Delaware",
            "dc",
            "District of Columbia",
            "fl",
            "Florida",
            "ga",
            "Georgia",
            "hi",
            "Hawaii",
            "id",
            "Idaho",
            "il",
            "Illinois",
            "in",
            "Indiana",
            "ia",
            "Iowa",
            "ks",
            "Kansas",
            "ky",
            "Kentucky",
            "la",
            "Louisiana",
            "me",
            "Maine",
            "md",
            "Maryland",
            "ma",
            "Massachusetts",
            "mi",
            "Michigan",
            "mn",
            "Minnesota",
            "ms",
            "Mississippi",
            "mo",
            "Missouri",
            "mt",
            "Montana",
            "ne",
            "Nebraska",
            "nv",
            "Nevada",
            "nh",
            "New Hampshire",
            "nj",
            "New Jersey",
            "nm",
            "New Mexico",
            "ny",
            "New York",
            "nc",
            "North Carolina",
            "nd",
            "North Dakota",
            "oh",
            "Ohio",
            "ok",
            "Oklahoma",
            "or",
            "Oregon",
            "pa",
            "Pennsylvania",
            "pr",
            "Puerto Rico",
            "ri",
            "Rhode Island",
            "sc",
            "South Carolina",
            "sd",
            "South Dakota",
            "tn",
            "Tennessee",
            "tx",
            "Texas",
            "ut",
            "Utah",
            "vt",
            "Vermont",
            "va",
            "Virginia",
            "wa",
            "Washington",
            "wv",
            "West Virginia",
            "wi",
            "Wisconsin",
            "wy",
            "Wyoming"
        };
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put(pairs[i], pairs[i + 1]);
        }
        return java.util.Collections.unmodifiableMap(map);
    }
}
