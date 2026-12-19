package dev.sieve.ingest.usmedicaid;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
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
import dev.sieve.ingest.CsvRows;
import dev.sieve.ingest.StableIds;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;

/**
 * Fetches the Arkansas Department of Human Services Excluded Provider List: people and facilities
 * excluded from doing business with the department, Medicaid included.
 *
 * <p>The list's public search page offers the whole list as a CSV file with the excluding division,
 * the facility name, the provider's name ("Last, First Middle"), city, state and ZIP code. A row
 * names a person, a facility or a person at a facility; each person and each facility becomes a
 * record, and rows repeating a person in the same city (under another facility, for example) are
 * merged. The file gives no dates. Ids are {@code us-ar-med-} plus a hash of the name and city.
 * Records are tagged {@link RiskTopic#DEBARMENT}.
 *
 * @see <a href="https://dhs.arkansas.gov/dhs/portal/Exclusions/PublicSearch/">Arkansas DHS:
 *     Excluded Provider List</a>
 */
public final class UsArMedicaidExclusionsProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://dhs.arkansas.gov/dhs/portal/exclusions/publicsearch/Download";
    private static final String PROGRAM = "US-AR-DHS-EXCLUSION";

    /** Creates a provider that reads the list's CSV download. */
    public UsArMedicaidExclusionsProvider() {
        super(ListSource.US_AR_MEDICAID_EXCLUSIONS, URI.create(DEFAULT_URL), "*/*");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the CSV URL
     * @param httpClient the HTTP client to use
     */
    public UsArMedicaidExclusionsProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.US_AR_MEDICAID_EXCLUSIONS,
                uri,
                "*/*",
                httpClient,
                Duration.ofSeconds(120));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<List<String>> rows = CsvRows.parse(new String(body, StandardCharsets.UTF_8));
        if (rows.size() < 2) {
            throw new ListIngestionException(
                    "Arkansas excluded provider CSV holds no rows; the download changed",
                    ListSource.US_AR_MEDICAID_EXCLUSIONS);
        }
        List<String> header =
                rows.get(0).stream().map(s -> s.strip().replace("\uFEFF", "")).toList();
        int division = header.indexOf("Division");
        int facility = header.indexOf("Facility Name");
        int provider = header.indexOf("Provider Name");
        int city = header.indexOf("City");
        int state = header.indexOf("State");
        int zip = header.indexOf("Zip");
        if (facility < 0 || provider < 0) {
            throw new ListIngestionException(
                    "Arkansas excluded provider CSV header changed: " + header,
                    ListSource.US_AR_MEDICAID_EXCLUSIONS);
        }
        Map<String, Subject> subjects = new LinkedHashMap<>();
        for (List<String> row : rows.subList(1, rows.size())) {
            String listed = clean(CsvRows.field(row, provider));
            String person =
                    listed != null
                                    && UsPaMedicheckProvider.turnRound(listed)
                                            .chars()
                                            .anyMatch(Character::isLetter)
                            ? listed
                            : null;
            String place = clean(CsvRows.field(row, facility));
            Address address =
                    address(
                            clean(CsvRows.field(row, city)),
                            clean(CsvRows.field(row, state)),
                            clean(CsvRows.field(row, zip)));
            String cityName = address == null ? "" : nullToEmpty(address.city());
            String div = clean(CsvRows.field(row, division));
            if (person != null) {
                Subject s =
                        subjects.computeIfAbsent(
                                key("person", person, cityName),
                                k -> new Subject(EntityType.INDIVIDUAL, person, address));
                s.note(div, place);
            }
            if (place != null) {
                Subject s =
                        subjects.computeIfAbsent(
                                key("facility", place, cityName),
                                k -> new Subject(EntityType.ENTITY, place, address));
                s.note(div, null);
                if (person != null) {
                    s.people.add(UsPaMedicheckProvider.turnRound(person));
                }
            }
        }
        StableIds ids = new StableIds("us-ar-med-");
        List<SanctionedEntity> entities = new ArrayList<>(subjects.size());
        for (Map.Entry<String, Subject> e : subjects.entrySet()) {
            entities.add(e.getValue().toEntity(ids.next(e.getKey())));
        }
        return entities;
    }

    private static final class Subject {
        private final EntityType type;
        private final String name;
        private final Address address;
        private final Set<String> divisions = new LinkedHashSet<>();
        private final Set<String> facilities = new LinkedHashSet<>();
        private final Set<String> people = new LinkedHashSet<>();

        Subject(EntityType type, String name, Address address) {
            this.type = type;
            this.name = name;
            this.address = address;
        }

        void note(String division, String facility) {
            if (division != null) {
                divisions.add(division);
            }
            if (facility != null) {
                facilities.add(facility);
            }
        }

        SanctionedEntity toEntity(String id) {
            NameInfo primary;
            if (type == EntityType.INDIVIDUAL) {
                int comma = name.indexOf(',');
                String family = comma > 0 ? name.substring(0, comma).strip() : null;
                String given =
                        comma > 0 && comma < name.length() - 1
                                ? name.substring(comma + 1).strip()
                                : null;
                primary =
                        new NameInfo(
                                UsPaMedicheckProvider.turnRound(name),
                                given,
                                family,
                                null,
                                null,
                                NameType.PRIMARY,
                                NameStrength.STRONG,
                                ScriptType.LATIN);
            } else {
                primary =
                        new NameInfo(
                                name,
                                null,
                                null,
                                null,
                                null,
                                NameType.PRIMARY,
                                NameStrength.STRONG,
                                ScriptType.LATIN);
            }
            StringJoiner remarks = new StringJoiner("\n");
            if (!divisions.isEmpty()) {
                remarks.add("Excluding division: " + String.join(", ", divisions));
            }
            if (!facilities.isEmpty()) {
                remarks.add("Facility: " + String.join("; ", facilities));
            }
            if (!people.isEmpty()) {
                remarks.add("Excluded people listed with it: " + String.join("; ", people));
            }
            return new SanctionedEntity(
                    id,
                    type,
                    ListSource.US_AR_MEDICAID_EXCLUSIONS,
                    primary,
                    List.of(),
                    address == null ? List.of() : List.of(address),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    remarks.toString(),
                    List.of(
                            new SanctionsProgram(
                                    PROGRAM,
                                    "Arkansas DHS Excluded Provider List",
                                    ListSource.US_AR_MEDICAID_EXCLUSIONS)),
                    null,
                    Instant.now(),
                    Set.of(RiskTopic.DEBARMENT),
                    List.of());
        }
    }

    private static Address address(String city, String state, String zip) {
        if (city == null && state == null && zip == null) {
            return null;
        }
        StringJoiner full = new StringJoiner(", ");
        for (String part : new String[] {city, state, zip}) {
            if (part != null) {
                full.add(part);
            }
        }
        return new Address(null, city, state, zip, "US", full.toString());
    }

    private static String key(String kind, String name, String city) {
        return (kind + "|" + name + "|" + city).toLowerCase(Locale.ROOT);
    }

    private static String clean(String s) {
        if (s == null) {
            return null;
        }
        String c = s.replaceAll("\\s+", " ").replaceAll("\\s+,", ",").strip();
        return c.chars().anyMatch(Character::isLetterOrDigit) ? c : null;
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }
}
