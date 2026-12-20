package dev.sieve.ingest.nzparliament;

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
import dev.sieve.ingest.CsvRows;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Fetches the sitting members of the New Zealand House of Representatives from the Parliamentary
 * Service's member terms file on data.govt.nz, as politically exposed persons.
 *
 * <p>The file lists every term of every member since 1853: member id, name (family name in
 * capitals, comma, title and given name), Parliament number, party, date elected, how, date vacated
 * and electorate or "List". A member sits when they hold a term in the latest Parliament in the
 * file that has no vacated date; a member with several such rows (a change of affiliation) is read
 * from the most recent. The file is as current as the Parliamentary Service last made it, and gives
 * no dates of birth. Ids are {@code nz-mp-} plus the member id. Tagged {@link RiskTopic#PEP}, so
 * the public site does not publish these records.
 *
 * @see <a href="https://catalogue.data.govt.nz/dataset/members-of-parliament">Members of Parliament
 *     on data.govt.nz</a>
 */
public final class NzParliamentProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://catalogue.data.govt.nz/dataset/f0f878d5-e2da-477d-85a0-4d2006f8b558/resource/"
                    + "9767376e-ead0-468d-8b55-a65dfb629b54/download/member-terms.csv";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d/M/yyyy");
    private static final Set<String> TITLES = Set.of("Rt", "Hon", "Dr", "Sir", "Dame");

    /** Creates a provider that reads the member terms file. */
    public NzParliamentProvider() {
        super(ListSource.NZ_PARLIAMENT, URI.create(DEFAULT_URL), "text/csv");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the file URL
     * @param httpClient the HTTP client to use
     */
    public NzParliamentProvider(URI uri, HttpClient httpClient) {
        super(ListSource.NZ_PARLIAMENT, uri, "text/csv", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the member terms file.
     *
     * @param csv the file
     * @return one entity per sitting member
     * @throws ListIngestionException if the file lacks its columns or holds no sitting member
     */
    static List<SanctionedEntity> parse(String csv) throws ListIngestionException {
        List<List<String>> rows = CsvRows.parse(csv);
        if (rows.isEmpty()) {
            throw new ListIngestionException(
                    "Member terms file was empty", ListSource.NZ_PARLIAMENT);
        }
        Map<String, Integer> col = new HashMap<>();
        List<String> header = rows.get(0);
        for (int i = 0; i < header.size(); i++) {
            col.put(header.get(i).strip(), i);
        }
        for (String needed :
                List.of(
                        "MemberID",
                        "Name",
                        "Parliament",
                        "Party",
                        "Date_Elected",
                        "Date_Vacated",
                        "Electorate_List")) {
            if (!col.containsKey(needed)) {
                throw new ListIngestionException(
                        "Member terms file has no " + needed + " column; the file changed",
                        ListSource.NZ_PARLIAMENT);
            }
        }
        int latest = 0;
        for (List<String> row : rows.subList(1, rows.size())) {
            latest = Math.max(latest, number(cell(row, col, "Parliament")));
        }
        Map<String, List<String>> sitting = new LinkedHashMap<>();
        Map<String, LocalDate> since = new HashMap<>();
        for (List<String> row : rows.subList(1, rows.size())) {
            String id = cell(row, col, "MemberID");
            if (id == null || number(cell(row, col, "Parliament")) != latest) {
                continue;
            }
            LocalDate elected = date(cell(row, col, "Date_Elected"));
            if (elected != null) {
                since.merge(id, elected, (a, b) -> a.isBefore(b) ? a : b);
            }
            if (cell(row, col, "Date_Vacated") != null) {
                continue;
            }
            List<String> previous = sitting.get(id);
            LocalDate previousElected =
                    previous == null ? null : date(cell(previous, col, "Date_Elected"));
            if (previous == null
                    || (elected != null
                            && (previousElected == null || !elected.isBefore(previousElected)))) {
                sitting.put(id, row);
            }
        }
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Map.Entry<String, List<String>> e : sitting.entrySet()) {
            SanctionedEntity entity =
                    entity(e.getKey(), e.getValue(), col, latest, since.get(e.getKey()));
            if (entity != null) {
                entities.add(entity);
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Member terms file had no sitting members; the file changed",
                    ListSource.NZ_PARLIAMENT);
        }
        return entities;
    }

    private static SanctionedEntity entity(
            String id,
            List<String> row,
            Map<String, Integer> col,
            int parliament,
            LocalDate since) {
        String published = cell(row, col, "Name");
        if (published == null) {
            return null;
        }
        int comma = published.indexOf(',');
        String family = (comma < 0 ? published : published.substring(0, comma)).strip();
        List<String> titles = new ArrayList<>();
        List<String> givenParts = new ArrayList<>();
        if (comma >= 0) {
            for (String part : published.substring(comma + 1).strip().split("\\s+")) {
                if (givenParts.isEmpty() && TITLES.contains(part)) {
                    titles.add(part);
                } else if (!part.isEmpty()) {
                    givenParts.add(part);
                }
            }
        }
        String given = givenParts.isEmpty() ? null : String.join(" ", givenParts);
        String title = titles.isEmpty() ? null : String.join(" ", titles);
        StringBuilder role = new StringBuilder("Member of the New Zealand Parliament");
        String seat = cell(row, col, "Electorate_List");
        if (seat != null && !"List".equalsIgnoreCase(seat)) {
            role.append(" for ").append(seat);
        } else if (seat != null) {
            role.append(" (list member)");
        }
        role.append(", ").append(ordinal(parliament)).append(" Parliament");
        String party = cell(row, col, "Party");
        if (party != null) {
            role.append("; party: ").append(party);
        }
        if (since != null) {
            role.append("; in this Parliament since ").append(since);
        }
        return new SanctionedEntity(
                "nz-mp-" + id,
                EntityType.INDIVIDUAL,
                ListSource.NZ_PARLIAMENT,
                new NameInfo(
                        given == null ? family : given + " " + family,
                        given,
                        family,
                        null,
                        title,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        ScriptType.LATIN),
                List.of(),
                List.of(),
                List.of(),
                List.of("NZ"),
                List.of(),
                List.of(),
                List.of(),
                role.toString(),
                List.of(
                        new SanctionsProgram(
                                "NZ-PARLIAMENT",
                                "Member of the New Zealand Parliament",
                                ListSource.NZ_PARLIAMENT)),
                null,
                Instant.now(),
                Set.of(RiskTopic.PEP),
                List.of());
    }

    private static String ordinal(int n) {
        int mod100 = n % 100;
        String suffix =
                mod100 >= 11 && mod100 <= 13
                        ? "th"
                        : switch (n % 10) {
                            case 1 -> "st";
                            case 2 -> "nd";
                            case 3 -> "rd";
                            default -> "th";
                        };
        return n + suffix;
    }

    private static int number(String s) {
        if (s == null) {
            return -1;
        }
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static LocalDate date(String s) {
        if (s == null) {
            return null;
        }
        try {
            return LocalDate.parse(s, DAY);
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static String cell(List<String> row, Map<String, Integer> col, String name) {
        Integer i = col.get(name);
        if (i == null || i >= row.size()) {
            return null;
        }
        String s = row.get(i).strip();
        return s.isEmpty() ? null : s;
    }
}
