package dev.sieve.ingest.parismou;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.core.model.VesselDetails;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.DebarmentNames;
import dev.sieve.ingest.HttpClientFactory;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Fetches the ships currently refused access to (banned from) the ports and anchorages of the Paris
 * Memorandum of Understanding on Port State Control region, after multiple detentions, a jumped
 * detention, a failure to call at the indicated repair yard or no valid ISM certificate.
 *
 * <p>The Paris MoU's "Current Banning" page is filled from a JSON service on EMSA's portal, which
 * returns every banning order: ship name and IMO number, flag, ISM company, ban date, banning
 * State, minimum duration, reason, occurrence (first, second, third) and status. Only orders with
 * status {@code VALIDATED} are in force; {@code LIFTED} orders are left out. Each ship is one
 * {@link EntityType#VESSEL} record with its IMO number as identifier and every order in force as a
 * listing reason; ids are {@code paris-mou-} plus the IMO number. Records are tagged {@link
 * RiskTopic#REGULATORY}.
 *
 * <p>The site refuses GitHub's cloud runners, so this list is fetched by the Blocked sources
 * workflow on the project's own runner.
 *
 * @see <a href="https://parismou.org/banning/">Paris MoU: Current Banning</a>
 */
public final class ParisMouBannedProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://portal.emsa.europa.eu/o/portlet-public/rest/ban/getBanShips.json";

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/uuuu");
    private static final SanctionsProgram PROGRAM =
            new SanctionsProgram(
                    "PARIS-MOU-BAN",
                    "Paris MoU refusal of access (banning)",
                    ListSource.PARIS_MOU_BANNED);

    /** Creates a provider that reads EMSA's banned-ships service. */
    public ParisMouBannedProvider() {
        this(URI.create(DEFAULT_URL), null);
    }

    /**
     * Creates a provider with a custom URL and HTTP client (for testing).
     *
     * @param uri the banned-ships JSON service
     * @param httpClient the HTTP client to use, or {@code null} for the default
     */
    public ParisMouBannedProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.PARIS_MOU_BANNED,
                uri,
                "application/json",
                httpClient == null
                        ? HttpClientFactory.createTrustAllClient(Duration.ofSeconds(30))
                        : httpClient,
                Duration.ofSeconds(120));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        JsonNode results;
        try {
            JsonNode root = MAPPER.readTree(body);
            results = root.path("results");
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Paris MoU banned-ships response is not JSON", ListSource.PARIS_MOU_BANNED, e);
        }
        if (!results.isArray()) {
            throw new ListIngestionException(
                    "Paris MoU banned-ships response has no results array; the format changed",
                    ListSource.PARIS_MOU_BANNED);
        }
        Map<String, List<JsonNode>> byImo = new LinkedHashMap<>();
        for (JsonNode ban : results) {
            String imo = text(ban.path("imoNumber"));
            String name = text(ban.path("shipName"));
            if (imo == null
                    || name == null
                    || !"VALIDATED".equals(text(ban.path("banOrderStatus").path("type")))) {
                continue;
            }
            byImo.computeIfAbsent(imo, k -> new ArrayList<>()).add(ban);
        }
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Map.Entry<String, List<JsonNode>> e : byImo.entrySet()) {
            entities.add(toEntity(e.getKey(), e.getValue()));
        }
        log.info(
                "Parsed Paris MoU bannings [orders={}, ships={}]", results.size(), entities.size());
        return entities;
    }

    private static SanctionedEntity toEntity(String imo, List<JsonNode> bans) {
        JsonNode latest = bans.get(0);
        LocalDate first = null;
        List<String> reasons = new ArrayList<>();
        List<String> remarks = new ArrayList<>();
        List<String> aliases = new ArrayList<>();
        String name = text(latest.path("shipName"));
        for (JsonNode ban : bans) {
            LocalDate date = date(text(ban.path("banDate")));
            if (date != null && (first == null || date.isBefore(first))) {
                first = date;
            }
            reasons.add(reason(ban, date));
            String other = text(ban.path("shipName"));
            if (!other.equalsIgnoreCase(name) && !aliases.contains(other)) {
                aliases.add(other);
            }
            String company = company(ban.path("ismCompany"));
            if (company != null && !remarks.contains(company)) {
                remarks.add(company);
            }
        }
        String flag = text(latest.path("flag").path("description"));
        List<NameInfo> aliasNames = new ArrayList<>();
        for (String alias : aliases) {
            aliasNames.add(DebarmentNames.alias(alias));
        }
        return new SanctionedEntity(
                        "paris-mou-" + imo,
                        EntityType.VESSEL,
                        ListSource.PARIS_MOU_BANNED,
                        new NameInfo(
                                name,
                                null,
                                null,
                                null,
                                null,
                                NameType.PRIMARY,
                                NameStrength.STRONG,
                                DebarmentNames.script(name)),
                        aliasNames,
                        List.of(),
                        List.of(new Identifier(IdentifierType.IMO_NUMBER, imo, null, null)),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        String.join("\n", remarks),
                        List.of(PROGRAM),
                        first == null ? null : first.atStartOfDay(ZoneOffset.UTC).toInstant(),
                        Instant.now(),
                        Set.of(RiskTopic.REGULATORY),
                        List.of())
                .withListingReasons(reasons)
                .withVessel(new VesselDetails(flag, null, null, null, null));
    }

    /** One order as a sentence: who banned the ship, when, why, and for how long at least. */
    private static String reason(JsonNode ban, LocalDate date) {
        StringBuilder s = new StringBuilder("Banned");
        String by = text(ban.path("banningAuthority").path("description"));
        if (by != null) {
            s.append(" by ").append(by);
        }
        if (date != null) {
            s.append(" on ").append(date);
        }
        String why = text(ban.path("banReason").path("description"));
        if (why != null) {
            s.append(": ").append(why);
        }
        List<String> details = new ArrayList<>();
        String occurrence = text(ban.path("banOccurrence"));
        if (occurrence != null) {
            details.add(occurrence.toLowerCase(Locale.ROOT) + " ban");
        }
        String duration = text(ban.path("minimumDuration").path("message"));
        if (duration != null && !"any".equalsIgnoreCase(duration)) {
            details.add("minimum " + duration.toLowerCase(Locale.ROOT));
        }
        if (!details.isEmpty()) {
            s.append(" (").append(String.join(", ", details)).append(')');
        }
        return s.toString();
    }

    /** The ship's ISM company as a remark, or {@code null} when the order names none. */
    private static String company(JsonNode ism) {
        String name = text(ism.path("name"));
        if (name == null) {
            return null;
        }
        StringBuilder s = new StringBuilder("ISM company: ").append(name);
        String number = text(ism.path("imoNumber"));
        if (number != null) {
            s.append(" (IMO company number ").append(number).append(')');
        }
        List<String> place = new ArrayList<>();
        for (String part :
                new String[] {
                    text(ism.path("address")),
                    text(ism.path("city")),
                    text(ism.path("countryDescription"))
                }) {
            if (part != null) {
                place.add(part);
            }
        }
        if (!place.isEmpty()) {
            s.append(", ").append(String.join(", ", place));
        }
        return s.toString();
    }

    private static LocalDate date(String value) {
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(value, DAY);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String text(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        String value = node.asText().strip();
        return value.isEmpty() ? null : value;
    }
}
