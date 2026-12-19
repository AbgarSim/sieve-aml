package dev.sieve.ingest.si;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityLink;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.LinkKind;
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
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Fetches the business restrictions that Slovenia's Commission for the Prevention of Corruption
 * (KPK) publishes under Article 35 of the Integrity and Prevention of Corruption Act (ZIntPK): the
 * companies, sole traders and farm holdings with which a public-sector body may not do business, or
 * only under conditions, because one of its officials or an official's family member has a stake in
 * them.
 *
 * <p>The commission's page links the list to its Erar application, whose API ({@code
 * /app/api/omejitve/filtri}) answers every restriction in one JSON page when asked for a large page
 * size: the restricting body, the subject's name and registration number, the kind of subject, the
 * start and end of the restriction and the number of transactions recorded while it applied. The
 * commission's own register ({@code registri.kpk-rs.si}) answered 403 when this provider was
 * written (December 2026). Restrictions that have ended are left out. The restrictions of one
 * subject become one record, keyed by its registration number (or by its name when it has none),
 * with each restricting body in the remarks. Ids are {@code si-kpk-} plus the registration number,
 * or a hash of the name. Records are typed as entities and tagged {@link RiskTopic#REGULATORY}.
 *
 * <p>This list is fetched by the Blocked sources workflow on the project's own runner, as the
 * commission's sites refuse GitHub's cloud runners.
 *
 * @see <a href="https://www.kpk-rs.si/sl/instituti/omejitve-poslovanja">KPK: Omejitve
 *     poslovanja</a>
 */
public final class SiBusinessRestrictionsProvider extends AbstractListProvider {

    /** Restrictions asked for in one page; the API held 5,108 in December 2026. */
    static final int PAGE_SIZE = 50_000;

    private static final String DEFAULT_URL =
            "https://erar.si/app/api/omejitve/filtri?placniki_group=vsi_podatki"
                    + "&prejemniki_group=vsi_podatki&page_number=1&page_size="
                    + PAGE_SIZE
                    + "&sort_by=trajanje_od&descending=true";
    private static final String LIST_PAGE = "https://erar.si/omejitve-poslovanja";
    private static final String PROGRAM = "SI-KPK-ZINTPK-35";
    private static final String PROGRAM_NAME =
            "KPK business restrictions under Article 35 of the Integrity and Prevention of"
                    + " Corruption Act";
    private static final ZoneId LJUBLJANA = ZoneId.of("Europe/Ljubljana");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Creates a provider that reads the Erar API. */
    public SiBusinessRestrictionsProvider() {
        super(ListSource.SI_BUSINESS_RESTRICTIONS, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the API URL with its query
     * @param httpClient the HTTP client to use
     */
    public SiBusinessRestrictionsProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.SI_BUSINESS_RESTRICTIONS,
                uri,
                "application/json",
                httpClient,
                Duration.ofSeconds(120));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(body, LocalDate.now(LJUBLJANA));
    }

    /**
     * Turns the API answer into one record per restricted subject, keeping restrictions in force on
     * the given day.
     *
     * @param body the API answer
     * @param today the day that decides whether a restriction has ended
     * @return the subjects
     * @throws ListIngestionException if the answer cannot be read or holds only part of the list
     */
    static List<SanctionedEntity> parse(byte[] body, LocalDate today)
            throws ListIngestionException {
        JsonNode root;
        try {
            root = MAPPER.readTree(body);
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse KPK business restrictions JSON: " + e.getMessage(),
                    ListSource.SI_BUSINESS_RESTRICTIONS,
                    e);
        }
        JsonNode results = root.path("results");
        if (!results.isArray() || results.isEmpty()) {
            throw new ListIngestionException(
                    "KPK business restrictions answer holds no results; the API changed",
                    ListSource.SI_BUSINESS_RESTRICTIONS);
        }
        String next = text(root, "next");
        if (next != null || root.path("count").asInt(0) > results.size()) {
            throw new ListIngestionException(
                    "KPK business restrictions answer holds only "
                            + results.size()
                            + " of "
                            + root.path("count").asInt(0)
                            + " restrictions; raise the page size",
                    ListSource.SI_BUSINESS_RESTRICTIONS);
        }

        Map<String, Subject> subjects = new LinkedHashMap<>();
        for (JsonNode r : results) {
            String name = text(r, "subjekt_naziv");
            if (name == null) {
                name = text(r.path("subjekt"), "ime");
            }
            if (name == null) {
                continue;
            }
            LocalDate from = date(text(r, "trajanje_od"));
            LocalDate until = date(text(r, "trajanje_do"));
            if (until != null && until.isBefore(today)) {
                continue;
            }
            String number = text(r, "subjekt_maticna");
            if (number == null) {
                number = text(r.path("subjekt"), "maticna_stevilka");
            }
            String key = number != null ? "mat|" + number : "name|" + name.toLowerCase(Locale.ROOT);
            String finalName = name;
            String finalNumber = number;
            subjects.computeIfAbsent(key, k -> new Subject(finalName, finalNumber))
                    .restrictions
                    .add(
                            new Restriction(
                                    text(r.path("organizacija"), "ime"),
                                    text(r, "omejitev_do"),
                                    from,
                                    until,
                                    r.path("st_nedovoljenih_transakcij").asInt(0)));
        }

        StableIds ids = new StableIds("si-kpk-");
        List<SanctionedEntity> entities = new ArrayList<>(subjects.size());
        for (Subject s : subjects.values()) {
            String id = s.number != null ? "si-kpk-" + s.number : ids.next(s.name);
            entities.add(s.toEntity(id));
        }
        return entities;
    }

    private record Restriction(
            String body, String kind, LocalDate from, LocalDate until, int transactions) {}

    private static final class Subject {
        private final String name;
        private final String number;
        private final List<Restriction> restrictions = new ArrayList<>();

        Subject(String name, String number) {
            this.name = name;
            this.number = number;
        }

        SanctionedEntity toEntity(String id) {
            List<Restriction> sorted = new ArrayList<>(restrictions);
            sorted.sort(
                    Comparator.comparing(
                            Restriction::from, Comparator.nullsLast(Comparator.reverseOrder())));
            List<String> remarks = new ArrayList<>();
            for (Restriction r : sorted) {
                StringBuilder s = new StringBuilder("Business restriction with ");
                s.append(r.body() == null ? "an undisclosed public body" : r.body());
                if (r.from() != null) {
                    s.append(" from ").append(r.from());
                }
                if (r.until() != null) {
                    s.append(" until ").append(r.until());
                }
                if (r.kind() != null) {
                    s.append(" (").append(r.kind()).append(')');
                }
                if (r.transactions() > 0) {
                    s.append("; ")
                            .append(r.transactions())
                            .append(
                                    r.transactions() == 1
                                            ? " transaction recorded"
                                            : " transactions recorded")
                            .append(" while it applied");
                }
                remarks.add(s.toString());
            }
            LocalDate earliest =
                    restrictions.stream()
                            .map(Restriction::from)
                            .filter(d -> d != null)
                            .min(Comparator.naturalOrder())
                            .orElse(null);
            List<Identifier> identifiers =
                    number == null
                            ? List.of()
                            : List.of(
                                    new Identifier(
                                            IdentifierType.BUSINESS_REGISTRATION,
                                            number,
                                            "SI",
                                            "Matična številka"));
            return new SanctionedEntity(
                            id,
                            EntityType.ENTITY,
                            ListSource.SI_BUSINESS_RESTRICTIONS,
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
                            List.of(),
                            identifiers,
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of(),
                            String.join("\n", remarks),
                            List.of(
                                    new SanctionsProgram(
                                            PROGRAM,
                                            PROGRAM_NAME,
                                            ListSource.SI_BUSINESS_RESTRICTIONS)),
                            earliest == null
                                    ? null
                                    : earliest.atStartOfDay(ZoneOffset.UTC).toInstant(),
                            Instant.now(),
                            Set.of(RiskTopic.REGULATORY),
                            List.of())
                    .withLinks(
                            List.of(
                                    new EntityLink(
                                            LIST_PAGE,
                                            "Erar: Omejitve poslovanja",
                                            LinkKind.SOURCE_PAGE,
                                            null)));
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
