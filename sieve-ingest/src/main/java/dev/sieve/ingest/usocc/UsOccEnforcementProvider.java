package dev.sieve.ingest.usocc;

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
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the enforcement actions of the U.S. Office of the Comptroller of the Currency (OCC)
 * against national banks, federal savings associations, their affiliated people and companies.
 *
 * <p>The OCC's enforcement action search exports every action it holds as one JSON array. Each
 * action names either a person ({@code Individual}, written "Last, First"), a company ({@code
 * Company}) or only the bank ({@code Institution}). The actions of one subject become one record: a
 * person or company is keyed by its name and the bank's charter number, a bank by its charter
 * number. Each action goes into the remarks with its type, start and termination dates, penalty,
 * docket number and the OCC document numbers. Terminated actions are kept, as the OCC keeps them,
 * and say so. Ids are {@code us-occ-} plus a hash of the subject key. Records are tagged {@link
 * RiskTopic#REGULATORY}.
 *
 * @see <a href="https://apps.occ.gov/EASearch/">OCC: enforcement action search</a>
 */
public final class UsOccEnforcementProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://apps.occ.gov/EASearch/Search/ExportToJSON?Search=&StartDateMinimum="
                    + "&StartDateMaximum=&TerminationDateMinimum=&TerminationDateMaximum="
                    + "&ShowIndividualActionsOnly=false&ShowInstitutionActionsOnly=false"
                    + "&ShowTerminatedActionsOnly=false&ShowActiveOnly=false&Category=&Sort=BankName"
                    + "&AutoCompleteSelection=&CurrentPageIndex=0&ItemsPerPage=10&view=Table"
                    + "&IsAdvanced=true";
    private static final String PROGRAM = "US-OCC-ENFORCEMENT";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern DATE = Pattern.compile("(\\d{1,2})/(\\d{1,2})/(\\d{4})");
    private static final Pattern CITY_STATE = Pattern.compile("^(.+),\\s*([A-Z]{2})$");

    /** Creates a provider that reads the OCC's JSON export. */
    public UsOccEnforcementProvider() {
        super(ListSource.US_OCC_ENFORCEMENT, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the export URL
     * @param httpClient the HTTP client to use
     */
    public UsOccEnforcementProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.US_OCC_ENFORCEMENT,
                uri,
                "application/json",
                httpClient,
                Duration.ofSeconds(180));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        JsonNode actions;
        try {
            actions = MAPPER.readTree(body);
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse OCC enforcement actions JSON: " + e.getMessage(),
                    ListSource.US_OCC_ENFORCEMENT,
                    e);
        }
        if (!actions.isArray() || actions.isEmpty()) {
            throw new ListIngestionException(
                    "OCC enforcement export holds no actions; the export changed",
                    ListSource.US_OCC_ENFORCEMENT);
        }
        Map<String, Subject> subjects = new LinkedHashMap<>();
        for (JsonNode node : actions) {
            Action action = Action.of(node);
            if (action == null) {
                continue;
            }
            subjects.computeIfAbsent(action.subjectKey(), k -> new Subject(action))
                    .actions()
                    .add(action);
        }
        StableIds ids = new StableIds("us-occ-");
        List<SanctionedEntity> entities = new ArrayList<>(subjects.size());
        for (Map.Entry<String, Subject> e : subjects.entrySet()) {
            entities.add(e.getValue().toEntity(ids.next(e.getKey())));
        }
        return entities;
    }

    /** What the OCC calls the subject of an action. */
    private enum Kind {
        PERSON,
        COMPANY,
        BANK
    }

    private record Action(
            Kind kind,
            String individual,
            String company,
            String institution,
            String charter,
            String location,
            String type,
            BigDecimal amount,
            LocalDate start,
            String termination,
            List<String> documents,
            String docket,
            List<String> matters) {

        static Action of(JsonNode n) {
            String individual = text(n, "Individual");
            String company = text(n, "Company");
            String institution = text(n, "Institution");
            Kind kind;
            if (individual != null) {
                kind = Kind.PERSON;
            } else if (company != null) {
                kind = Kind.COMPANY;
            } else if (institution != null) {
                kind = Kind.BANK;
            } else {
                return null;
            }
            String type = text(n, "TypeDescription");
            if (type == null) {
                type = text(n, "TypeCode");
            }
            BigDecimal amount = null;
            String raw = text(n, "Amount");
            if (raw != null) {
                try {
                    amount = new BigDecimal(raw.replace(",", ""));
                } catch (NumberFormatException e) {
                    amount = null;
                }
            }
            return new Action(
                    kind,
                    individual,
                    company,
                    institution,
                    text(n, "CharterNumber"),
                    text(n, "Location"),
                    type,
                    amount,
                    date(text(n, "StartDate")),
                    text(n, "TerminationDate"),
                    texts(n.get("StartDocuments")),
                    text(n, "DocketNumber"),
                    texts(n.get("SubjectMatters")));
        }

        String subjectKey() {
            return switch (kind) {
                case PERSON -> "person|" + individual + "|" + nullToEmpty(charter);
                case COMPANY -> "company|" + company + "|" + nullToEmpty(charter);
                case BANK -> "bank|" + (charter != null ? charter : institution);
            };
        }

        String describe() {
            StringBuilder s = new StringBuilder();
            s.append(start == null ? "Undated" : start.toString()).append(": ").append(type);
            if (kind != Kind.BANK && institution != null) {
                s.append(" (").append(institution).append(')');
            }
            if (kind == Kind.PERSON && company != null) {
                s.append(", affiliated with ").append(company);
            }
            if (amount != null && amount.signum() > 0) {
                s.append(", penalty $").append(String.format(Locale.ROOT, "%,.2f", amount));
            }
            if (docket != null) {
                s.append(", docket ").append(docket);
            }
            if (!documents.isEmpty()) {
                s.append(", document ").append(String.join(", ", documents));
            }
            LocalDate ended = date(termination);
            if (ended != null) {
                s.append(", terminated ").append(ended);
            }
            if (!matters.isEmpty()) {
                s.append(". Subject matters: ").append(String.join("; ", matters));
            }
            return s.toString();
        }
    }

    private record Subject(Action first, List<Action> actions) {

        Subject(Action first) {
            this(first, new ArrayList<>());
        }

        SanctionedEntity toEntity(String id) {
            NameInfo name;
            List<NameInfo> aliases = new ArrayList<>();
            EntityType type;
            switch (first.kind()) {
                case PERSON -> {
                    type = EntityType.INDIVIDUAL;
                    name = personName(first.individual());
                }
                case COMPANY -> {
                    type = EntityType.ENTITY;
                    name = orgName(first.company(), NameType.PRIMARY);
                }
                default -> {
                    type = EntityType.ENTITY;
                    name = orgName(first.institution(), NameType.PRIMARY);
                    for (Action a : actions) {
                        if (!a.institution().equalsIgnoreCase(name.fullName())
                                && aliases.stream()
                                        .noneMatch(
                                                n ->
                                                        n.fullName()
                                                                .equalsIgnoreCase(
                                                                        a.institution()))) {
                            aliases.add(orgName(a.institution(), NameType.AKA));
                        }
                    }
                }
            }

            List<Address> addresses = new ArrayList<>();
            for (Action a : actions) {
                Address address = address(a.location());
                if (address != null && !addresses.contains(address)) {
                    addresses.add(address);
                }
            }
            List<Identifier> identifiers = new ArrayList<>();
            if (first.kind() == Kind.BANK && first.charter() != null) {
                identifiers.add(
                        new Identifier(
                                IdentifierType.REGISTRATION_NUMBER,
                                first.charter(),
                                "US",
                                "OCC charter number"));
            }

            List<Action> sorted = new ArrayList<>(actions);
            sorted.sort(
                    Comparator.comparing(
                            Action::start, Comparator.nullsLast(Comparator.reverseOrder())));
            List<String> remarks = new ArrayList<>();
            for (Action a : sorted) {
                remarks.add(a.describe());
            }
            LocalDate earliest =
                    actions.stream()
                            .map(Action::start)
                            .filter(d -> d != null)
                            .min(Comparator.naturalOrder())
                            .orElse(null);

            return new SanctionedEntity(
                    id,
                    type,
                    ListSource.US_OCC_ENFORCEMENT,
                    name,
                    aliases,
                    addresses,
                    identifiers,
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    String.join("\n", remarks),
                    List.of(
                            new SanctionsProgram(
                                    PROGRAM,
                                    "OCC enforcement actions",
                                    ListSource.US_OCC_ENFORCEMENT)),
                    earliest == null ? null : earliest.atStartOfDay(ZoneOffset.UTC).toInstant(),
                    Instant.now(),
                    Set.of(RiskTopic.REGULATORY),
                    List.of());
        }
    }

    /**
     * Turns the OCC's "Last, First" (or "Last, Jr., First") into "First Last Jr." with its parts.
     */
    static NameInfo personName(String raw) {
        String[] parts = raw.split("\\s*,\\s*");
        if (parts.length < 2) {
            return new NameInfo(
                    raw,
                    null,
                    null,
                    null,
                    null,
                    NameType.PRIMARY,
                    NameStrength.STRONG,
                    ScriptType.LATIN);
        }
        String family = parts[0];
        String given = parts[parts.length - 1];
        StringBuilder full = new StringBuilder(given).append(' ').append(family);
        for (int i = 1; i < parts.length - 1; i++) {
            full.append(' ').append(parts[i]);
        }
        return new NameInfo(
                full.toString(),
                given,
                family,
                null,
                null,
                NameType.PRIMARY,
                NameStrength.STRONG,
                ScriptType.LATIN);
    }

    private static NameInfo orgName(String full, NameType type) {
        return new NameInfo(
                full, null, null, null, null, type, NameStrength.STRONG, ScriptType.LATIN);
    }

    private static Address address(String location) {
        if (location == null) {
            return null;
        }
        Matcher m = CITY_STATE.matcher(location);
        if (m.matches()) {
            return new Address(null, m.group(1).strip(), m.group(2), null, "US", location);
        }
        return new Address(null, null, null, null, "US", location);
    }

    private static LocalDate date(String value) {
        if (value == null) {
            return null;
        }
        Matcher m = DATE.matcher(value);
        if (!m.find()) {
            return null;
        }
        try {
            return LocalDate.of(
                    Integer.parseInt(m.group(3)),
                    Integer.parseInt(m.group(1)),
                    Integer.parseInt(m.group(2)));
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    private static List<String> texts(JsonNode array) {
        List<String> out = new ArrayList<>();
        if (array != null && array.isArray()) {
            for (JsonNode v : array) {
                String s = v.asText().strip();
                if (!s.isEmpty() && !"N/A".equalsIgnoreCase(s)) {
                    out.add(s);
                }
            }
        }
        return out;
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull()) {
            return null;
        }
        String s = v.asText().strip();
        return s.isEmpty() || "N/A".equalsIgnoreCase(s) ? null : s;
    }
}
