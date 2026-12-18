package dev.sieve.ingest.ukparl;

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
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Fetches the current members of the UK Parliament, House of Commons and House of Lords, from the
 * Parliament Members API, as politically exposed persons.
 *
 * <p>The search endpoint ({@code /api/Members/Search?IsCurrentMember=true}) answers 20 members a
 * page with the display name, list name, full title, gender, party and latest house membership
 * (constituency or kind of peerage, and start date). The provider pages through all of them. The
 * display name without a courtesy title ({@code Mr}, {@code Ms}, {@code Dr}) is the primary name,
 * and the full title is an alias; peers are listed under their title, as Parliament lists them. Ids
 * are {@code uk-parl-} plus the member id. Tagged {@link RiskTopic#PEP}, so the public site does
 * not publish these records.
 *
 * @see <a href="https://members-api.parliament.uk/">UK Parliament Members API</a>
 */
public final class UkParliamentProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://members-api.parliament.uk/api/Members/Search?IsCurrentMember=true";
    private static final int PAGE_SIZE = 20;
    private static final int MAX_PAGES = 200;
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern COURTESY =
            Pattern.compile("^(?:Mr|Mrs|Ms|Miss|Dr|Sir|Dame|Rt Hon|Prof)\\.?\\s+");

    private volatile List<JsonNode> members = List.of();

    /** Creates a provider that reads the Parliament Members API. */
    public UkParliamentProvider() {
        super(ListSource.UK_PARLIAMENT, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the member search endpoint, with its filter
     * @param httpClient the HTTP client to use
     */
    public UkParliamentProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.UK_PARLIAMENT,
                uri,
                "application/json",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        List<JsonNode> all = new ArrayList<>();
        int total = Integer.MAX_VALUE;
        for (int page = 0; page < MAX_PAGES && all.size() < total; page++) {
            JsonNode answer = get(client, page(page * PAGE_SIZE));
            total = answer.path("totalResults").asInt(0);
            JsonNode items = answer.path("items");
            if (!items.isArray() || items.isEmpty()) {
                break;
            }
            items.forEach(all::add);
        }
        log.info("UK Parliament members fetched [members={}]", all.size());
        members = all;
        return builder.uri(page(0)).GET().build();
    }

    private URI page(int skip) {
        return URI.create(sourceUri() + "&skip=" + skip + "&take=" + PAGE_SIZE);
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
                    "UK Parliament Members API failed [uri="
                            + uri
                            + ", status="
                            + r.statusCode()
                            + "]");
        }
        return MAPPER.readTree(r.body());
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<JsonNode> items = members;
        if (items.isEmpty()) {
            try {
                items = new ArrayList<>();
                MAPPER.readTree(body).path("items").forEach(items::add);
            } catch (IOException e) {
                throw new ListIngestionException(
                        "Failed to parse UK Parliament members JSON: " + e.getMessage(),
                        ListSource.UK_PARLIAMENT,
                        e);
            }
        }
        return parse(items);
    }

    /**
     * Builds the entities from the search items.
     *
     * @param items the items of every page
     * @return one entity per member
     */
    static List<SanctionedEntity> parse(List<JsonNode> items) {
        Set<Integer> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode item : items) {
            JsonNode v = item.path("value");
            int id = v.path("id").asInt(-1);
            if (id < 0 || !seen.add(id)) {
                continue;
            }
            SanctionedEntity e = entity(id, v);
            if (e != null) {
                entities.add(e);
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "UK Parliament Members API answered no members; the API changed",
                    ListSource.UK_PARLIAMENT);
        }
        return entities;
    }

    private static SanctionedEntity entity(int id, JsonNode v) {
        String display = text(v, "nameDisplayAs");
        if (display == null) {
            return null;
        }
        String primary = COURTESY.matcher(display).replaceFirst("").strip();
        List<NameInfo> aliases = new ArrayList<>();
        String full = text(v, "nameFullTitle");
        if (full != null && !full.equalsIgnoreCase(primary)) {
            aliases.add(name(full, NameType.AKA));
        }

        JsonNode m = v.path("latestHouseMembership");
        int house = m.path("house").asInt(0);
        String from = text(m, "membershipFrom");
        String party = text(v.path("latestParty"), "name");
        LocalDate since = date(text(m, "membershipStartDate"));
        StringBuilder role = new StringBuilder();
        if (house == 1) {
            role.append("Member of Parliament (House of Commons)");
            if (from != null) {
                role.append(" for ").append(from);
            }
        } else if (house == 2) {
            role.append("Member of the House of Lords");
            if (from != null) {
                role.append(" (").append(from).append(')');
            }
        } else {
            role.append("Member of the UK Parliament");
        }
        if (party != null) {
            role.append("; party: ").append(party);
        }
        if (since != null) {
            role.append("; since ").append(since);
        }

        SanctionedEntity entity =
                new SanctionedEntity(
                        "uk-parl-" + id,
                        EntityType.INDIVIDUAL,
                        ListSource.UK_PARLIAMENT,
                        name(primary, NameType.PRIMARY),
                        aliases,
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        role.toString(),
                        List.of(
                                new SanctionsProgram(
                                        house == 2 ? "UK-LORDS" : "UK-COMMONS",
                                        house == 2
                                                ? "Member of the House of Lords"
                                                : "Member of Parliament (House of Commons)",
                                        ListSource.UK_PARLIAMENT)),
                        since == null ? null : since.atStartOfDay(ZoneOffset.UTC).toInstant(),
                        Instant.now(),
                        Set.of(RiskTopic.PEP),
                        List.of());
        String gender = text(v, "gender");
        if ("M".equals(gender)) {
            return entity.withGender(Gender.MALE);
        }
        if ("F".equals(gender)) {
            return entity.withGender(Gender.FEMALE);
        }
        return entity;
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

    private static NameInfo name(String full, NameType type) {
        return new NameInfo(
                full, null, null, null, null, type, NameStrength.STRONG, ScriptType.LATIN);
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
