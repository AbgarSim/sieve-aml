package dev.sieve.ingest.ggdq;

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
 * Fetches the Guernsey Registry's list of company directors disqualified by the Court.
 *
 * <p>The Registry publishes the disqualifications on one page as a table with the date of
 * disqualification, the applicant (the Guernsey Financial Services Commission or the Registrar of
 * Companies), the director's name, the period and the end of the period. Each row becomes one
 * individual tagged {@link RiskTopic#DEBARMENT}, as for the UK register; the date of
 * disqualification is the listing date and the rest goes into the remarks. Ids are {@code gg-dq-}
 * plus a hash of the name and the date of disqualification.
 *
 * @see <a href="https://www.guernseyregistry.com/article/4036/Disqualified-Directors">Disqualified
 *     Directors</a>
 */
public final class GgDisqualifiedDirectorsProvider extends AbstractListProvider {

    /** The Registry page that carries the table. */
    public static final String DEFAULT_URL =
            "https://www.guernseyregistry.com/article/4036/Disqualified-Directors";

    private static final SanctionsProgram PROGRAM =
            new SanctionsProgram(
                    "GG Disqualified Directors",
                    "Disqualified by the Court from being appointed or holding office as a company"
                            + " director in Guernsey",
                    ListSource.GG_DISQUALIFIED_DIRECTORS);

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.uuuu");

    /** Creates a provider that reads the Guernsey Registry page. */
    public GgDisqualifiedDirectorsProvider() {
        super(ListSource.GG_DISQUALIFIED_DIRECTORS, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom page URI and HTTP client (for testing).
     *
     * @param pageUri the page with the table
     * @param httpClient the HTTP client to use for requests
     */
    public GgDisqualifiedDirectorsProvider(URI pageUri, HttpClient httpClient) {
        super(
                ListSource.GG_DISQUALIFIED_DIRECTORS,
                pageUri,
                "text/html",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        String html = new String(responseBody, StandardCharsets.UTF_8);
        List<List<String>> table = null;
        for (List<List<String>> candidate : HtmlTables.tables(html)) {
            if (!candidate.isEmpty() && isHeader(candidate.get(0))) {
                table = candidate;
                break;
            }
        }
        if (table == null) {
            throw new ListIngestionException(
                    "Guernsey disqualified directors table not found; the page layout may have"
                            + " changed",
                    ListSource.GG_DISQUALIFIED_DIRECTORS);
        }
        Instant now = Instant.now();
        StableIds ids = new StableIds("gg-dq-");
        List<SanctionedEntity> entities = new ArrayList<>();
        for (List<String> row : table.subList(1, table.size())) {
            if (row.size() < 5) {
                continue;
            }
            String from = HtmlTables.text(row.get(0));
            String applicant = HtmlTables.text(row.get(1));
            String name = HtmlTables.text(row.get(2));
            String period = HtmlTables.text(row.get(3));
            String until = HtmlTables.text(row.get(4));
            if (name.isEmpty()) {
                continue;
            }
            LocalDate since = date(from);
            StringJoiner remarks = new StringJoiner("; ");
            if (!from.isEmpty()) {
                remarks.add("Disqualified on " + from);
            }
            if (!period.isEmpty()) {
                remarks.add("Period: " + period);
            }
            if (!until.isEmpty()) {
                remarks.add("Ends: " + until);
            }
            if (!applicant.isEmpty()) {
                remarks.add("Applicant: " + applicant);
            }
            entities.add(
                    new SanctionedEntity(
                            ids.next(name, from),
                            EntityType.INDIVIDUAL,
                            ListSource.GG_DISQUALIFIED_DIRECTORS,
                            new NameInfo(
                                    name,
                                    null,
                                    null,
                                    null,
                                    null,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    null),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of(),
                            remarks.length() == 0 ? null : remarks.toString(),
                            List.of(PROGRAM),
                            since == null ? null : since.atStartOfDay(ZoneOffset.UTC).toInstant(),
                            now,
                            Set.of(RiskTopic.DEBARMENT),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "No disqualified directors found on the Guernsey Registry page",
                    ListSource.GG_DISQUALIFIED_DIRECTORS);
        }
        return entities;
    }

    private static boolean isHeader(List<String> row) {
        String text = HtmlTables.text(String.join(" ", row)).toLowerCase(Locale.ROOT);
        return text.contains("name of disqualified director");
    }

    static LocalDate date(String text) {
        try {
            return LocalDate.parse(text.strip(), DATE);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
