package dev.sieve.ingest.usdc;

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
import dev.sieve.ingest.HtmlTables;
import dev.sieve.ingest.StableIds;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the District of Columbia's Excluded Parties List: individuals and companies that the
 * Chief Procurement Officer has suspended or debarred under D.C. Code § 2-359.07, with whom the
 * District will not solicit offers, award, renew or extend contracts, or consent to subcontracts.
 *
 * <p>The Office of Contracting and Procurement (OCP) publishes the list as HTML tables on one page:
 * the current list by individual and by company (name, principal address, action date, expiration
 * date, the agency that took the action and the reason), then the past list under the heading "PAST
 * EXCLUDED PARTIES LIST", which is not read. Ids are {@code us-dc-ocp-} plus a hash of the kind of
 * party and its name. Records are tagged {@link RiskTopic#DEBARMENT}.
 *
 * @see <a href="https://ocp.dc.gov/page/excluded-parties-list">OCP: Excluded Parties List</a>
 */
public final class UsDcExcludedPartiesProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://ocp.dc.gov/page/excluded-parties-list";
    private static final String PAST_MARKER = "PAST EXCLUDED PARTIES LIST";
    private static final String PROGRAM = "US-DC-EPL";
    private static final String PROGRAM_NAME =
            "District of Columbia Excluded Parties List (D.C. Code § 2-359.07)";
    private static final Pattern DATE = Pattern.compile("[A-Z][a-z]+\\.? \\d{1,2}, \\d{4}");
    private static final DateTimeFormatter LONG_DATE =
            DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.US);

    /** Creates a provider that reads the OCP page. */
    public UsDcExcludedPartiesProvider() {
        super(ListSource.US_DC_EXCLUDED_PARTIES, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the page URL
     * @param httpClient the HTTP client to use
     */
    public UsDcExcludedPartiesProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.US_DC_EXCLUDED_PARTIES,
                uri,
                "text/html",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        String html = new String(body, StandardCharsets.UTF_8);
        int past = html.indexOf(PAST_MARKER);
        String current = past < 0 ? html : html.substring(0, past);
        StableIds ids = new StableIds("us-dc-ocp-");
        List<SanctionedEntity> entities = new ArrayList<>();
        boolean found = false;
        for (List<List<String>> table : HtmlTables.tables(current)) {
            if (table.isEmpty()) {
                continue;
            }
            Map<String, Integer> columns = header(table.get(0));
            String first = HtmlTables.text(table.get(0).get(0)).toLowerCase(Locale.ROOT);
            boolean individual = first.contains("individual");
            if (!individual && !first.contains("company")) {
                continue;
            }
            found = true;
            for (List<String> row : table.subList(1, table.size())) {
                String name = cell(row, 0);
                if (name == null) {
                    continue;
                }
                entities.add(toEntity(row, columns, name, individual, ids));
            }
        }
        if (!found) {
            throw new ListIngestionException(
                    "DC Excluded Parties List page has no current individual or company table;"
                            + " the page changed",
                    ListSource.US_DC_EXCLUDED_PARTIES);
        }
        return entities;
    }

    private static SanctionedEntity toEntity(
            List<String> row,
            Map<String, Integer> columns,
            String name,
            boolean individual,
            StableIds ids) {
        LocalDate action = date(column(row, columns, "action date"));
        LocalDate expiration = date(column(row, columns, "expiration date"));
        String agency = column(row, columns, "agency instituting the action");
        String reason = column(row, columns, "reason for the action");
        Integer addressIndex = columns.get("principal address");
        List<Address> addresses = new ArrayList<>();
        if (addressIndex != null && addressIndex < row.size()) {
            List<String> lines = HtmlTables.lines(row.get(addressIndex));
            if (!lines.isEmpty()) {
                addresses.add(new Address(null, null, null, null, "US", String.join(", ", lines)));
            }
        }
        StringBuilder remarks = new StringBuilder("Excluded from District of Columbia contracts");
        if (action != null) {
            remarks.append(" from ").append(action);
        }
        if (expiration != null) {
            remarks.append(" until ").append(expiration);
        }
        if (agency != null) {
            remarks.append("; action by ").append(agency);
        }
        if (reason != null) {
            remarks.append("; reason: ").append(reason);
        }
        return new SanctionedEntity(
                ids.next(individual ? "individual" : "company", name),
                individual ? EntityType.INDIVIDUAL : EntityType.ENTITY,
                ListSource.US_DC_EXCLUDED_PARTIES,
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
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                remarks.toString(),
                List.of(
                        new SanctionsProgram(
                                PROGRAM, PROGRAM_NAME, ListSource.US_DC_EXCLUDED_PARTIES)),
                action == null ? null : action.atStartOfDay(ZoneOffset.UTC).toInstant(),
                Instant.now(),
                Set.of(RiskTopic.DEBARMENT),
                List.of());
    }

    private static Map<String, Integer> header(List<String> row) {
        Map<String, Integer> header = new HashMap<>();
        for (int i = 0; i < row.size(); i++) {
            String value =
                    HtmlTables.text(row.get(i))
                            .replace("\ufeff", "")
                            .strip()
                            .toLowerCase(Locale.ROOT);
            if (!value.isEmpty()) {
                header.putIfAbsent(value, i);
            }
        }
        return header;
    }

    private static String column(List<String> row, Map<String, Integer> columns, String name) {
        Integer index = columns.get(name);
        return index == null ? null : cell(row, index);
    }

    private static String cell(List<String> row, int index) {
        if (index >= row.size()) {
            return null;
        }
        String value = HtmlTables.text(row.get(index)).replace("\ufeff", "").strip();
        return value.isEmpty() ? null : value;
    }

    /** Reads the first "Month d, yyyy" date of a cell such as "May 28, 2009 and June 14, 2010". */
    static LocalDate date(String value) {
        if (value == null) {
            return null;
        }
        Matcher m = DATE.matcher(value);
        if (!m.find()) {
            return null;
        }
        try {
            return LocalDate.parse(m.group().replace(".", ""), LONG_DATE);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
