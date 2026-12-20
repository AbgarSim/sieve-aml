package dev.sieve.ingest.bsmou;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.HtmlTables;
import dev.sieve.ingest.HttpClientFactory;
import dev.sieve.ingest.PscDetentions;
import dev.sieve.ingest.PscDetentions.Detention;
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
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Fetches the detention list of the Memorandum of Understanding on Port State Control in the Black
 * Sea Region: ships detained in the ports of Bulgaria, Georgia, Romania, the Russian Federation,
 * Turkiye and Ukraine.
 *
 * <p>The Black Sea MoU publishes its detentions month by month on the public detention page of its
 * information system, which posts a plain form (year, month, all Authorities) and receives the
 * month's list as an XHTML table: IMO number, name, flag code, year of build, tonnage, type, class,
 * ROs, company, place, dates of detention and release, and the deficiencies found. This provider
 * posts the same form for the current month and the {@value PscDetentions#MONTHS} minus one months
 * before it, and keeps one {@link dev.sieve.core.model.EntityType#VESSEL} record per IMO number
 * with each detention as a listing reason; ids are {@code black-sea-mou-} plus the IMO number.
 * Records are tagged {@link dev.sieve.core.model.RiskTopic#REGULATORY}.
 *
 * <p>The site refuses GitHub's cloud runners, so this list is fetched by the Blocked sources
 * workflow on the project's own runner.
 *
 * @see <a href="https://bsis.bsmou.org/public_det/?action=getinspections">Black Sea MoU: detention
 *     list</a>
 */
public final class BlackSeaMouDetentionProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://bsis.bsmou.org/public_det/?action=getinspections";
    private static final SanctionsProgram PROGRAM =
            new SanctionsProgram(
                    "BLACK-SEA-MOU-DETENTION",
                    "Black Sea MoU port State control detention",
                    ListSource.BLACK_SEA_MOU_DETENTION);

    private static final Pattern EMPTY_CELL =
            Pattern.compile("<(td|th)(\\b[^>]*?)\\s*/>", Pattern.CASE_INSENSITIVE);

    private final Clock clock;
    private volatile List<byte[]> laterPages = List.of();

    /** Creates a provider that reads the Black Sea MoU detention lists. */
    public BlackSeaMouDetentionProvider() {
        this(URI.create(DEFAULT_URL), null, Clock.systemUTC());
    }

    /**
     * Creates a provider with a custom URL, HTTP client and clock (for testing).
     *
     * @param uri the detention-list form
     * @param httpClient the HTTP client to use, or {@code null} for the default
     * @param clock the clock that decides which months are read
     */
    public BlackSeaMouDetentionProvider(URI uri, HttpClient httpClient, Clock clock) {
        super(
                ListSource.BLACK_SEA_MOU_DETENTION,
                uri,
                "text/html",
                httpClient == null
                        ? HttpClientFactory.createTrustAllClient(Duration.ofSeconds(30))
                        : httpClient,
                Duration.ofSeconds(120));
        this.clock = clock;
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        List<YearMonth> months = PscDetentions.months(LocalDate.now(clock));
        List<byte[]> pages = new ArrayList<>();
        for (YearMonth month : months.subList(1, months.size())) {
            HttpResponse<byte[]> response =
                    client.send(
                            HttpRequest.newBuilder(sourceUri())
                                    .timeout(Duration.ofSeconds(120))
                                    .header("Accept", "text/html")
                                    .header("User-Agent", "sieve-aml/1.0")
                                    .header("Content-Type", "application/x-www-form-urlencoded")
                                    .POST(HttpRequest.BodyPublishers.ofString(form(month)))
                                    .build(),
                            HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                throw new IOException(
                        "Black Sea MoU detention list "
                                + month
                                + " failed [status="
                                + response.statusCode()
                                + "]");
            }
            pages.add(response.body());
        }
        laterPages = pages;
        return builder.header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form(months.get(0))))
                .build();
    }

    /**
     * Returns the form the detention page posts for one month and all Authorities.
     *
     * @param month the month
     * @return the URL-encoded form
     */
    static String form(YearMonth month) {
        return "year="
                + month.getYear()
                + "&month="
                + String.format(Locale.ROOT, "%02d", month.getMonthValue())
                + "&authority=0&held=0";
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<byte[]> pages = new ArrayList<>();
        pages.add(body);
        pages.addAll(laterPages);
        List<Detention> detentions = new ArrayList<>();
        for (byte[] page : pages) {
            detentions.addAll(detentions(decode(page)));
        }
        List<SanctionedEntity> entities =
                PscDetentions.toEntities(
                        detentions, ListSource.BLACK_SEA_MOU_DETENTION, "black-sea-mou-", PROGRAM);
        log.info(
                "Parsed Black Sea MoU detentions [months={}, detentions={}, ships={}]",
                pages.size(),
                detentions.size(),
                entities.size());
        return entities;
    }

    /**
     * Reads the rows of one month's list.
     *
     * @param html the month's page, as the site sends it (XHTML, with empty cells written as {@code
     *     <td/>})
     * @return the detentions in the table
     * @throws ListIngestionException when no table has the expected columns
     */
    static List<Detention> detentions(String html) throws ListIngestionException {
        String page = EMPTY_CELL.matcher(html).replaceAll("<$1$2></$1>");
        List<List<String>> rows = null;
        for (List<List<String>> table : HtmlTables.tables(page)) {
            if (!table.isEmpty()
                    && HtmlTables.text(String.join(" ", table.get(0))).contains("IMO")) {
                rows = table;
                break;
            }
        }
        if (rows == null) {
            throw new ListIngestionException(
                    "Black Sea MoU detention page has no detention table",
                    ListSource.BLACK_SEA_MOU_DETENTION);
        }
        List<String> header = rows.get(0).stream().map(HtmlTables::text).toList();
        if (header.size() < 14
                || !header.get(1).startsWith("IMO")
                || !header.get(11).startsWith("Date of detention")) {
            throw new ListIngestionException(
                    "Black Sea MoU detention list columns changed: " + header,
                    ListSource.BLACK_SEA_MOU_DETENTION);
        }
        List<Detention> detentions = new ArrayList<>();
        for (List<String> row : rows.subList(1, rows.size())) {
            if (row.size() < 14) {
                continue;
            }
            String imo = HtmlTables.text(row.get(1));
            String name = HtmlTables.text(row.get(2));
            if (!imo.matches("\\d{7}") || name.isEmpty()) {
                continue;
            }
            detentions.add(
                    new Detention(
                            imo,
                            name,
                            blank(HtmlTables.text(row.get(3))),
                            blank(HtmlTables.text(row.get(4))),
                            PscDetentions.number(HtmlTables.text(row.get(5))),
                            blank(HtmlTables.text(row.get(6))),
                            blank(HtmlTables.text(row.get(7))),
                            blank(HtmlTables.text(row.get(9))),
                            blank(HtmlTables.text(row.get(10)).replace(" )", ")")),
                            PscDetentions.date(HtmlTables.text(row.get(11))),
                            PscDetentions.date(HtmlTables.text(row.get(12))),
                            HtmlTables.lines(row.get(13)).size()));
        }
        return detentions;
    }

    /** Reads a page as UTF-8, or as Windows-1252 when it is not valid UTF-8. */
    private static String decode(byte[] body) {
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

    private static String blank(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
