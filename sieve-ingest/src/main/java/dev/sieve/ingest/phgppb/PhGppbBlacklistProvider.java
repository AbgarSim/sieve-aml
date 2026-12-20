package dev.sieve.ingest.phgppb;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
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
import dev.sieve.core.model.ScriptType;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.StableIds;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Fetches the consolidated blacklist of the Philippines' Government Procurement Policy Board
 * (GPPB): contractors, suppliers and consultants blacklisted by a procuring entity under the
 * Government Procurement Reform Act and barred from public procurement while the blacklisting runs.
 *
 * <p>The Online Blacklisting Portal's public API answers one JSON array with one element per
 * blacklisting order: the blacklisted entity, its PhilGEPS registration number, managing officer
 * and address, the procuring entity, the project, the offences (a map of offence number to text),
 * the sanction (one- or two-year blacklisting) and its start and end dates. A contractor
 * blacklisted for several projects appears several times; its orders become one record, keyed by
 * the PhilGEPS registration number (or the name when it has none), with each order in the remarks.
 * Orders that have ended or that the system marked as removed are left out. Ids are {@code
 * ph-gppb-} plus a hash of the registration number or name. Records are typed as entities and
 * tagged {@link RiskTopic#DEBARMENT}.
 *
 * @see <a href="https://onlineblacklistingportal.gppb.gov.ph/">GPPB Online Blacklisting Portal</a>
 */
public final class PhGppbBlacklistProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://onlineblacklistingportal.gppb.gov.ph/obp-backend/cbr/cbr_public/";
    private static final String PROGRAM = "PH-GPPB-BLACKLIST";
    private static final String PROGRAM_NAME =
            "GPPB consolidated blacklist (Government Procurement Reform Act)";
    private static final ZoneId MANILA = ZoneId.of("Asia/Manila");
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern LIST_NUMBER = Pattern.compile("^\\d+\\.\\s+");

    /** Creates a provider that reads the portal's public API. */
    public PhGppbBlacklistProvider() {
        super(ListSource.PH_GPPB_BLACKLIST, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the API URL
     * @param httpClient the HTTP client to use
     */
    public PhGppbBlacklistProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.PH_GPPB_BLACKLIST,
                uri,
                "application/json",
                httpClient,
                Duration.ofSeconds(120));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(body, LocalDate.now(MANILA));
    }

    /**
     * Turns the API answer into one record per blacklisted contractor, keeping orders in force on
     * the given day.
     *
     * @param body the API answer
     * @param today the day that decides whether an order has ended
     * @return the contractors
     * @throws ListIngestionException if the answer cannot be read or holds no orders
     */
    static List<SanctionedEntity> parse(byte[] body, LocalDate today)
            throws ListIngestionException {
        JsonNode root;
        try {
            root = MAPPER.readTree(body);
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse GPPB blacklist JSON: " + e.getMessage(),
                    ListSource.PH_GPPB_BLACKLIST,
                    e);
        }
        if (root == null || !root.isArray() || root.isEmpty()) {
            throw new ListIngestionException(
                    "GPPB blacklist answer is not a non-empty array; the API changed",
                    ListSource.PH_GPPB_BLACKLIST);
        }
        Map<String, Contractor> contractors = new LinkedHashMap<>();
        for (JsonNode r : root) {
            String name = text(r, "blacklisted_entity");
            if (name == null) {
                continue;
            }
            name = LIST_NUMBER.matcher(name).replaceFirst("").strip();
            if (r.path("is_removed_by_system").asBoolean(false)) {
                continue;
            }
            LocalDate end = date(text(r, "end_date"));
            if (end != null && end.isBefore(today)) {
                continue;
            }
            String regNo = text(r, "philgeps_reg_no");
            if (regNo != null) {
                regNo = regNo.replaceAll("\\s+", "");
            }
            String key = regNo != null ? "reg|" + regNo : "name|" + name.toLowerCase(Locale.ROOT);
            String finalName = name;
            String finalRegNo = regNo;
            Contractor c =
                    contractors.computeIfAbsent(
                            key,
                            k ->
                                    new Contractor(
                                            finalName,
                                            finalRegNo,
                                            person(text(r, "managing_officer")),
                                            text(r, "address")));
            LocalDate start = date(text(r, "start_date"));
            if (start != null && (c.earliest == null || start.isBefore(c.earliest))) {
                c.earliest = start;
            }
            c.orders.add(order(r, start, end));
        }
        StableIds ids = new StableIds("ph-gppb-");
        List<SanctionedEntity> entities = new ArrayList<>(contractors.size());
        for (Contractor c : contractors.values()) {
            entities.add(c.toEntity(ids.next(c.regNo != null ? c.regNo : c.name)));
        }
        return entities;
    }

    private static String order(JsonNode r, LocalDate start, LocalDate end) {
        String sanction = text(r, "saction_imposed");
        StringBuilder s =
                new StringBuilder(
                        sanction == null
                                ? "Blacklisted"
                                : capitalise(sanction.replace('_', ' ').toLowerCase(Locale.ROOT)));
        String procuring = text(r, "procuring_entity");
        if (procuring != null) {
            s.append(" by ").append(procuring);
        }
        if (start != null) {
            s.append(" from ").append(start);
        }
        if (end != null) {
            s.append(" to ").append(end);
        }
        String project = text(r, "project");
        if (project != null) {
            s.append("; project: ").append(project.replaceAll("\\s+", " "));
        }
        List<String> offences = new ArrayList<>();
        Iterator<JsonNode> it = r.path("offenses").elements();
        while (it.hasNext()) {
            JsonNode o = it.next();
            String t = o.isValueNode() ? o.asText().replaceAll("\\s+", " ").strip() : "";
            if (!t.isEmpty()) {
                offences.add(t);
            }
        }
        if (!offences.isEmpty()) {
            s.append("; offences: ").append(String.join(" | ", offences));
        }
        return s.toString();
    }

    private static String capitalise(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** Returns the managing officer, or {@code null} for the "-" placeholder. */
    private static String person(String officer) {
        if (officer == null || officer.chars().noneMatch(Character::isLetter)) {
            return null;
        }
        return officer.replaceAll("\\s+", " ");
    }

    private static final class Contractor {
        private final String name;
        private final String regNo;
        private final String officer;
        private final String address;
        private final Set<String> orders = new LinkedHashSet<>();
        private LocalDate earliest;

        Contractor(String name, String regNo, String officer, String address) {
            this.name = name;
            this.regNo = regNo;
            this.officer = officer;
            this.address = address;
        }

        SanctionedEntity toEntity(String id) {
            List<Identifier> identifiers =
                    regNo == null
                            ? List.of()
                            : List.of(
                                    new Identifier(
                                            IdentifierType.REGISTRATION_NUMBER,
                                            regNo,
                                            "PH",
                                            "PhilGEPS registration number"));
            List<Address> addresses =
                    address == null
                            ? List.of()
                            : List.of(
                                    new Address(
                                            null,
                                            null,
                                            null,
                                            null,
                                            "PH",
                                            address.replaceAll("\\s+", " ")));
            List<String> remarks = new ArrayList<>(orders);
            if (officer != null) {
                remarks.add("Managing officer: " + officer);
            }
            return new SanctionedEntity(
                    id,
                    EntityType.ENTITY,
                    ListSource.PH_GPPB_BLACKLIST,
                    new NameInfo(
                            name,
                            null,
                            null,
                            null,
                            null,
                            NameType.PRIMARY,
                            NameStrength.STRONG,
                            ScriptType.LATIN),
                    List.of(),
                    addresses,
                    identifiers,
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    String.join("\n", remarks),
                    List.of(
                            new SanctionsProgram(
                                    PROGRAM, PROGRAM_NAME, ListSource.PH_GPPB_BLACKLIST)),
                    earliest == null ? null : earliest.atStartOfDay(ZoneOffset.UTC).toInstant(),
                    Instant.now(),
                    Set.of(RiskTopic.DEBARMENT),
                    List.of());
        }
    }

    private static LocalDate date(String value) {
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node == null ? null : node.get(field);
        if (v == null || v.isNull() || v.isContainerNode()) {
            return null;
        }
        String s = v.asText().strip();
        return s.isEmpty() ? null : s;
    }
}
