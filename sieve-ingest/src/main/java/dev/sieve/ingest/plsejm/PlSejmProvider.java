package dev.sieve.ingest.plsejm;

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
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Fetches the members (posłowie) of the current term of the Polish Sejm from the Sejm API, as
 * politically exposed persons.
 *
 * <p>The provider first reads {@code /sejm/term} to find the current term, then {@code
 * /sejm/term{n}/MP}, which lists every member of that term with given names, family name, date and
 * place of birth, club, electoral district and, for members whose mandate ended, the end date and
 * cause. Members who died are left out. Ids are {@code pl-mp-} plus the term and the member's
 * number in that term. Tagged {@link RiskTopic#PEP}, so the public site does not publish these
 * records.
 *
 * @see <a href="https://api.sejm.gov.pl/">Sejm API</a>
 */
public final class PlSejmProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://api.sejm.gov.pl/sejm/";
    private static final int FALLBACK_TERM = 10;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private volatile int term = FALLBACK_TERM;

    /** Creates a provider that reads the Sejm API. */
    public PlSejmProvider() {
        super(ListSource.PL_SEJM, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the API base, ending in {@code /sejm/}
     * @param httpClient the HTTP client to use
     */
    public PlSejmProvider(URI uri, HttpClient httpClient) {
        super(ListSource.PL_SEJM, uri, "application/json", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        URI terms = sourceUri().resolve("term");
        HttpResponse<byte[]> r =
                client.send(
                        HttpRequest.newBuilder(terms)
                                .timeout(Duration.ofSeconds(60))
                                .header("User-Agent", "sieve-aml/1.0")
                                .header("Accept", "application/json")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (r.statusCode() != 200) {
            throw new IOException(
                    "Sejm API term list failed [uri=" + terms + ", status=" + r.statusCode() + "]");
        }
        term = currentTerm(MAPPER.readTree(r.body()));
        log.info("Sejm current term [term={}]", term);
        return builder.uri(sourceUri().resolve("term" + term + "/MP")).GET().build();
    }

    /**
     * Picks the current term from the term list.
     *
     * @param terms the {@code /sejm/term} answer
     * @return the term marked current, else the highest number, else the fallback
     */
    static int currentTerm(JsonNode terms) {
        int highest = 0;
        for (JsonNode t : terms) {
            int n = t.path("num").asInt(0);
            if (t.path("current").asBoolean(false)) {
                return n;
            }
            highest = Math.max(highest, n);
        }
        return highest > 0 ? highest : FALLBACK_TERM;
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        try {
            return parse(MAPPER.readTree(body), term);
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Sejm API JSON: " + e.getMessage(), ListSource.PL_SEJM, e);
        }
    }

    /**
     * Builds the entities from the member list.
     *
     * @param root the {@code /sejm/term{n}/MP} answer
     * @param term the term number
     * @return one entity per living member of the term
     */
    static List<SanctionedEntity> parse(JsonNode root, int term) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode m : root) {
            String id = text(m, "id");
            String given = text(m, "firstName");
            String family = text(m, "lastName");
            if (id == null || given == null || family == null || !seen.add(id)) {
                continue;
            }
            if ("Zgon".equalsIgnoreCase(text(m, "inactiveCause"))) {
                continue;
            }
            String middle = text(m, "secondName");
            String primary = given + " " + family;
            List<NameInfo> aliases = new ArrayList<>();
            if (middle != null) {
                aliases.add(
                        name(
                                given + " " + middle + " " + family,
                                given,
                                family,
                                middle,
                                NameType.AKA));
            }
            LocalDate born = date(text(m, "birthDate"));
            LocalDate oath = date(text(m, "oathDate"));
            LocalDate end = date(text(m, "mandateExpiryDate"));
            String place = text(m, "birthLocation");
            StringBuilder role =
                    new StringBuilder("Member of the Sejm of the Republic of Poland (term ")
                            .append(term)
                            .append(')');
            String district = text(m, "districtName");
            if (district != null) {
                role.append(" for ").append(district);
                String num = text(m, "districtNum");
                if (num != null) {
                    role.append(" (district ").append(num).append(')');
                }
            }
            String club = text(m, "club");
            if (club != null) {
                role.append("; club: ").append(club);
            }
            if (oath != null) {
                role.append("; since ").append(oath);
            }
            if (end != null) {
                role.append("; until ").append(end);
            }
            entities.add(
                    new SanctionedEntity(
                            "pl-mp-" + term + "-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.PL_SEJM,
                            name(primary, given, family, null, NameType.PRIMARY),
                            aliases,
                            List.of(),
                            List.of(),
                            List.of("PL"),
                            List.of(),
                            born == null ? List.of() : List.of(born),
                            place == null ? List.of() : List.of(place),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "PL-SEJM",
                                            "Member of the Sejm of the Republic of Poland",
                                            ListSource.PL_SEJM)),
                            oath == null ? null : oath.atStartOfDay(ZoneOffset.UTC).toInstant(),
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Sejm API answered no members; the API changed", ListSource.PL_SEJM);
        }
        return entities;
    }

    private static NameInfo name(
            String full, String given, String family, String middle, NameType type) {
        return new NameInfo(
                full, given, family, middle, null, type, NameStrength.STRONG, ScriptType.LATIN);
    }

    private static LocalDate date(String s) {
        if (s == null || s.length() < 10) {
            return null;
        }
        try {
            return LocalDate.parse(s.substring(0, 10));
        } catch (DateTimeParseException e) {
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
