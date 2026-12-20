package dev.sieve.ingest.usbisoac;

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
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the Requester List of the U.S. Bureau of Industry and Security's Office of Antiboycott
 * Compliance (OAC): companies and other parties that U.S. persons have reported to BIS, on a
 * boycott request report form under section 760.5 of the Export Administration Regulations, as
 * having made a boycott-related request in a transaction.
 *
 * <p>The OAC page links the list as PDF and CSV; the file name carries the month of the update, so
 * the provider reads the page first and follows the CSV link. The CSV holds a title block, a header
 * row ({@code REQUESTER}, {@code LOCATION OF REQUESTER}, {@code DATE LISTED}) and one row per
 * requester and country; the same name in two countries is two records. The location becomes the
 * record's country and the month listed its listing date. BIS states that the list is not
 * exhaustive. Ids are {@code us-bis-oac-} plus a hash of the name and location. Records are typed
 * as entities and tagged {@link RiskTopic#REGULATORY}.
 *
 * @see <a href="https://www.bis.gov/about-bis/bis-leadership-and-offices/OAC">BIS: Office of
 *     Antiboycott Compliance</a>
 */
public final class BisRequesterListProvider extends AbstractListProvider {

    private static final String DEFAULT_PAGE =
            "https://www.bis.gov/about-bis/bis-leadership-and-offices/OAC";

    private static final SanctionsProgram PROGRAM =
            new SanctionsProgram(
                    "US-BIS-OAC-REQUESTER",
                    "BIS Office of Antiboycott Compliance Requester List",
                    ListSource.US_BIS_REQUESTERS);

    private static final Pattern CSV_LINK =
            Pattern.compile("(?i)href=\"([^\"]*requester[^\"]*\\.csv)\"");
    private static final DateTimeFormatter MONTH_YEAR =
            new DateTimeFormatterBuilder()
                    .parseCaseInsensitive()
                    .appendPattern("MMMM yyyy")
                    .toFormatter(Locale.US);

    private final URI pageUri;

    /** Creates a provider that reads the OAC page. */
    public BisRequesterListProvider() {
        super(ListSource.US_BIS_REQUESTERS, URI.create(DEFAULT_PAGE), "*/*");
        this.pageUri = URI.create(DEFAULT_PAGE);
    }

    /**
     * Creates a provider with a custom page URI and HTTP client (for testing).
     *
     * @param pageUri the page that links the CSV file
     * @param httpClient the HTTP client to use
     */
    public BisRequesterListProvider(URI pageUri, HttpClient httpClient) {
        super(ListSource.US_BIS_REQUESTERS, pageUri, "*/*", httpClient, Duration.ofSeconds(60));
        this.pageUri = pageUri;
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        HttpResponse<byte[]> page =
                client.send(
                        HttpRequest.newBuilder(pageUri)
                                .timeout(Duration.ofSeconds(60))
                                .header("User-Agent", "sieve-aml/1.0")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (page.statusCode() != 200) {
            throw new IOException("BIS OAC page failed [status=" + page.statusCode() + "]");
        }
        String link = csvLink(new String(page.body(), StandardCharsets.UTF_8));
        if (link == null) {
            throw new IOException("BIS OAC page no longer links a Requester List CSV");
        }
        URI file = pageUri.resolve(link.replace(" ", "%20"));
        log.info("BIS Requester List file [uri={}]", file);
        return HttpRequest.newBuilder(file)
                .timeout(Duration.ofSeconds(60))
                .header("User-Agent", "sieve-aml/1.0")
                .header("Accept", "text/csv, */*")
                .GET()
                .build();
    }

    /** The first link to a Requester List CSV on the OAC page, or {@code null}. */
    static String csvLink(String html) {
        Matcher m = CSV_LINK.matcher(html);
        return m.find() ? m.group(1) : null;
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        List<List<String>> rows = CsvRows.parse(decode(responseBody));
        int header = -1;
        for (int i = 0; i < rows.size(); i++) {
            String first = CsvRows.field(rows.get(i), 0);
            if (first != null && first.equalsIgnoreCase("REQUESTER")) {
                header = i;
                break;
            }
        }
        if (header < 0) {
            throw new ListIngestionException(
                    "BIS Requester List CSV has no REQUESTER header row; the layout changed",
                    ListSource.US_BIS_REQUESTERS);
        }
        StableIds ids = new StableIds("us-bis-oac-");
        Instant now = Instant.now();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (List<String> row : rows.subList(header + 1, rows.size())) {
            String name = clean(CsvRows.field(row, 0));
            String location = clean(CsvRows.field(row, 1));
            if (name == null || location == null) {
                continue;
            }
            String listed = clean(CsvRows.field(row, 2));
            entities.add(toEntity(ids.next(name, location), name, location, listed, now));
        }
        return entities;
    }

    private static SanctionedEntity toEntity(
            String id, String name, String location, String listed, Instant now) {
        YearMonth month = month(listed);
        String remarks =
                "Reported to BIS by a U.S. person as having made a boycott-related request"
                        + (listed == null ? "" : "; listed " + listed);
        return new SanctionedEntity(
                id,
                EntityType.ENTITY,
                ListSource.US_BIS_REQUESTERS,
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
                List.of(new Address(null, null, null, null, location, location)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                remarks,
                List.of(PROGRAM),
                month == null ? null : month.atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant(),
                now,
                Set.of(RiskTopic.REGULATORY),
                List.of());
    }

    /** Reads the file as UTF-8, or as Windows-1252 when it is not valid UTF-8. */
    static String decode(byte[] body) {
        try {
            return StandardCharsets.UTF_8
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(body))
                    .toString();
        } catch (CharacterCodingException e) {
            return new String(body, Charset.forName("windows-1252"));
        }
    }

    static YearMonth month(String value) {
        if (value == null) {
            return null;
        }
        try {
            return YearMonth.parse(value.replaceAll("\\s+", " ").strip(), MONTH_YEAR);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String clean(String value) {
        if (value == null) {
            return null;
        }
        String text = value.replace('\u00a0', ' ').replaceAll("\\s+", " ").strip();
        return text.isEmpty() ? null : text;
    }
}
