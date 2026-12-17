package dev.sieve.ingest.au;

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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the terrorist organisations Australia lists under Division 102 of the Criminal Code Act
 * 1995, from the Department of Home Affairs' national security page.
 *
 * <p>The page has one table: organisation, date the listing took effect, and re-listing dates. A
 * bracketed acronym after the name becomes an alias; a date cell that says the organisation was
 * "formerly listed as" another name adds that name as an alias. Ids are {@code au-terror-} followed
 * by a hash of the name.
 *
 * @see <a
 *     href="https://www.nationalsecurity.gov.au/what-australia-is-doing/terrorist-organisations/listed-terrorist-organisations">Listed
 *     terrorist organisations</a>
 */
public final class AuListedTerroristsProvider extends AbstractListProvider {

    /** The national security page that lists the organisations. */
    public static final String DEFAULT_URL =
            "https://www.nationalsecurity.gov.au/what-australia-is-doing/terrorist-organisations/"
                    + "listed-terrorist-organisations";

    private static final Pattern DATE = Pattern.compile("(\\d{1,2} [A-Z][a-z]+ \\d{4})");
    private static final Pattern FORMERLY =
            Pattern.compile("(?i)formerly listed as\\s+(.+?)\\s+on\\s+\\d");
    private static final Pattern ACRONYM = Pattern.compile("\\(([^()]+)\\)\\s*$");
    private static final DateTimeFormatter FORMAT =
            DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.ENGLISH);

    /** Creates a provider that reads the national security page. */
    public AuListedTerroristsProvider() {
        super(ListSource.AU_LISTED_TERRORISTS, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom source URI and HTTP client (for testing).
     *
     * @param sourceUri the URI to fetch the page from
     * @param httpClient the HTTP client to use for requests
     */
    public AuListedTerroristsProvider(URI sourceUri, HttpClient httpClient) {
        super(
                ListSource.AU_LISTED_TERRORISTS,
                sourceUri,
                "text/html",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        List<List<List<String>>> tables =
                HtmlTables.tables(new String(responseBody, StandardCharsets.UTF_8));
        List<SanctionedEntity> entities = new ArrayList<>();
        StableIds ids = new StableIds("au-terror-");
        Instant now = Instant.now();
        for (List<List<String>> table : tables) {
            for (List<String> row : table) {
                if (row.size() < 2) {
                    continue;
                }
                String name = HtmlTables.text(row.get(0)).replaceAll("[.\\s]+$", "");
                String when = HtmlTables.text(row.get(1));
                if (name.isEmpty()
                        || name.toLowerCase(Locale.ROOT).startsWith("terrorist organisation")) {
                    continue;
                }
                entities.add(toEntity(name, when, ids, now));
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "The listed terrorist organisations page has no table rows",
                    ListSource.AU_LISTED_TERRORISTS);
        }
        return entities;
    }

    private static SanctionedEntity toEntity(String name, String when, StableIds ids, Instant now) {
        String primary = name;
        List<NameInfo> aliases = new ArrayList<>();
        Matcher acronym = ACRONYM.matcher(name);
        if (acronym.find()) {
            primary = name.substring(0, acronym.start()).strip();
            aliases.add(alias(acronym.group(1).strip()));
        }
        Matcher formerly = FORMERLY.matcher(when);
        boolean renamed = formerly.find();
        if (renamed) {
            aliases.add(alias(formerly.group(1).strip()));
        }
        Matcher date = DATE.matcher(when);
        LocalDate listed = null;
        if (date.find()) {
            try {
                listed = LocalDate.parse(date.group(1), FORMAT);
            } catch (DateTimeParseException e) {
                listed = null;
            }
        }
        return new SanctionedEntity(
                ids.next(primary),
                EntityType.ORGANIZATION,
                ListSource.AU_LISTED_TERRORISTS,
                new NameInfo(
                        primary,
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
                renamed ? when : null,
                List.of(
                        new SanctionsProgram(
                                "AU Criminal Code Div. 102",
                                "Listed terrorist organisation under the Criminal Code Act 1995",
                                ListSource.AU_LISTED_TERRORISTS)),
                listed == null ? null : listed.atStartOfDay(ZoneOffset.UTC).toInstant(),
                now,
                Set.of(RiskTopic.SANCTION),
                List.of());
    }

    private static NameInfo alias(String name) {
        return new NameInfo(name, null, null, null, null, NameType.AKA, null, null);
    }
}
