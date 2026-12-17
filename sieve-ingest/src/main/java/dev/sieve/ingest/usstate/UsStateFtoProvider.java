package dev.sieve.ingest.usstate;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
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
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.StringJoiner;

/**
 * Fetches the Foreign Terrorist Organizations the U.S. Department of State designates under section
 * 219 of the Immigration and Nationality Act.
 *
 * <p>The State Department page has two tables: designated organisations, with the date each
 * designation took effect, and delisted ones. Only the first is read. In a name cell the first line
 * names the organisation ("aka" names and bracketed acronyms become aliases) and further lines
 * record amendments, kept as remarks. Ids are {@code us-fto-} followed by a hash of the name.
 *
 * @see <a href="https://www.state.gov/foreign-terrorist-organizations/">Foreign Terrorist
 *     Organizations</a>
 */
public final class UsStateFtoProvider extends AbstractListProvider {

    /** The State Department page listing designated and delisted organisations. */
    public static final String DEFAULT_URL =
            "https://www.state.gov/foreign-terrorist-organizations/";

    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("MMMM d, uuuu", Locale.US);

    /** Creates a provider that reads the State Department page. */
    public UsStateFtoProvider() {
        super(ListSource.US_STATE_FTO, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom source URI and HTTP client (for testing).
     *
     * @param sourceUri the URI to fetch the page from
     * @param httpClient the HTTP client to use for requests
     */
    public UsStateFtoProvider(URI sourceUri, HttpClient httpClient) {
        super(ListSource.US_STATE_FTO, sourceUri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        String html = new String(responseBody, StandardCharsets.UTF_8);
        List<List<List<String>>> tables = HtmlTables.tables(html);
        if (tables.isEmpty()) {
            throw new ListIngestionException("The FTO page has no table", ListSource.US_STATE_FTO);
        }
        List<SanctionedEntity> entities = new ArrayList<>();
        StableIds ids = new StableIds("us-fto-");
        Instant now = Instant.now();
        for (List<String> row : tables.get(0)) {
            if (row.size() < 2) {
                continue;
            }
            LocalDate designated = date(HtmlTables.text(row.get(0)));
            List<String> lines = HtmlTables.lines(row.get(1));
            if (designated == null || lines.isEmpty()) {
                continue;
            }
            StateNames names = StateNames.parse(lines.get(0));
            if (names == null) {
                continue;
            }
            StringJoiner remarks = new StringJoiner("\n");
            names.notes().forEach(remarks::add);
            for (String line : lines.subList(1, lines.size())) {
                remarks.add(line.replaceFirst("^[—–-]\\s*", ""));
            }
            entities.add(
                    entity(names, designated, remarks.toString(), ids.next(names.primary()), now));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "The FTO table has no designations", ListSource.US_STATE_FTO);
        }
        return entities;
    }

    private static SanctionedEntity entity(
            StateNames names, LocalDate designated, String remarks, String id, Instant now) {
        List<NameInfo> aliases = new ArrayList<>();
        for (String alias : names.aliases()) {
            aliases.add(new NameInfo(alias, null, null, null, null, NameType.AKA, null, null));
        }
        return new SanctionedEntity(
                id,
                EntityType.ORGANIZATION,
                ListSource.US_STATE_FTO,
                new NameInfo(
                        names.primary(),
                        null,
                        null,
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        null),
                aliases,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                remarks.isEmpty() ? null : remarks,
                List.of(
                        new SanctionsProgram(
                                "FTO",
                                "Foreign Terrorist Organization (INA section 219)",
                                ListSource.US_STATE_FTO)),
                designated.atStartOfDay(ZoneOffset.UTC).toInstant(),
                now,
                Set.of(RiskTopic.SANCTION),
                List.of());
    }

    /**
     * Reads a date written as "November 16, 2026".
     *
     * @param text the cell text
     * @return the date, or {@code null} when the cell holds none
     */
    static LocalDate date(String text) {
        try {
            return LocalDate.parse(text.replaceAll("\\s+", " ").strip(), DATE);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
