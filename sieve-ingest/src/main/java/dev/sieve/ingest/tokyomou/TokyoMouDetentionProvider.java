package dev.sieve.ingest.tokyomou;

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

/**
 * Fetches the detention list of the Tokyo Memorandum of Understanding on Port State Control in the
 * Asia-Pacific Region: ships detained in the ports of its member Authorities.
 *
 * <p>The Tokyo MoU publishes its detentions month by month through the APCIS public interface,
 * whose "Save excel" button posts a plain form (MoU, month, year, all Authorities) and receives the
 * month's list as an HTML table: IMO number, ship name, flag, year of build, gross tonnage, ship
 * type, classification society, related ROs, company, place and dates of detention and release, and
 * the deficiencies found. This provider posts the same form for the current month and the {@value
 * PscDetentions#MONTHS} minus one months before it, and keeps one {@link
 * dev.sieve.core.model.EntityType#VESSEL} record per IMO number with each detention as a listing
 * reason; ids are {@code tokyo-mou-} plus the IMO number. Records are tagged {@link
 * dev.sieve.core.model.RiskTopic#REGULATORY}.
 *
 * <p>The site refuses GitHub's cloud runners, so this list is fetched by the Blocked sources
 * workflow on the project's own runner.
 *
 * @see <a href="https://www.tokyo-mou.org/inspections-detentions/detention-list/">Tokyo MOU:
 *     Detention List</a>
 */
public final class TokyoMouDetentionProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://apcis.tmou.org/isss/public_apcis.php?Mode=DetList";
    private static final SanctionsProgram PROGRAM =
            new SanctionsProgram(
                    "TOKYO-MOU-DETENTION",
                    "Tokyo MoU port State control detention",
                    ListSource.TOKYO_MOU_DETENTION);

    private final Clock clock;
    private volatile List<byte[]> laterPages = List.of();

    /** Creates a provider that reads the APCIS detention lists. */
    public TokyoMouDetentionProvider() {
        this(URI.create(DEFAULT_URL), null, Clock.systemUTC());
    }

    /**
     * Creates a provider with a custom URL, HTTP client and clock (for testing).
     *
     * @param uri the APCIS detention-list form
     * @param httpClient the HTTP client to use, or {@code null} for the default
     * @param clock the clock that decides which months are read
     */
    public TokyoMouDetentionProvider(URI uri, HttpClient httpClient, Clock clock) {
        super(
                ListSource.TOKYO_MOU_DETENTION,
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
                        "Tokyo MoU detention list "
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
     * Returns the form the "Save excel" button posts for one month and all Authorities.
     *
     * @param month the month
     * @return the URL-encoded form
     */
    static String form(YearMonth month) {
        return "Mode=SaveDetList&MOU=TMOU&Auth=&Src=online&Type=Auth&Month="
                + String.format(Locale.ROOT, "%02d", month.getMonthValue())
                + "&Year="
                + month.getYear()
                + "&SaveFile=1";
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
                        detentions, ListSource.TOKYO_MOU_DETENTION, "tokyo-mou-", PROGRAM);
        log.info(
                "Parsed Tokyo MoU detentions [months={}, detentions={}, ships={}]",
                pages.size(),
                detentions.size(),
                entities.size());
        return entities;
    }

    /**
     * Reads the rows of one month's list.
     *
     * @param html the month's table, as the site sends it (without a closing table tag)
     * @return the detentions in the table
     * @throws ListIngestionException when the table does not have the expected columns
     */
    static List<Detention> detentions(String html) throws ListIngestionException {
        String table = html.contains("</table>") ? html : html + "</table>";
        List<List<List<String>>> tables = HtmlTables.tables(table);
        if (tables.isEmpty() || tables.get(0).isEmpty()) {
            throw new ListIngestionException(
                    "Tokyo MoU detention list has no table", ListSource.TOKYO_MOU_DETENTION);
        }
        List<List<String>> rows = tables.get(0);
        List<String> header = rows.get(0).stream().map(HtmlTables::text).toList();
        if (header.size() < 13
                || !header.get(0).startsWith("IMO")
                || !header.get(10).startsWith("Date of detention")) {
            throw new ListIngestionException(
                    "Tokyo MoU detention list columns changed: " + header,
                    ListSource.TOKYO_MOU_DETENTION);
        }
        List<Detention> detentions = new ArrayList<>();
        for (List<String> row : rows.subList(1, rows.size())) {
            if (row.size() < 13) {
                continue;
            }
            String imo = HtmlTables.text(row.get(0));
            String name = HtmlTables.text(row.get(1));
            if (!imo.matches("\\d{7}") || name.isEmpty()) {
                continue;
            }
            String company = blank(HtmlTables.text(row.get(8)));
            if ("UNKNOW".equalsIgnoreCase(company) || "UNKNOWN".equalsIgnoreCase(company)) {
                company = null;
            }
            detentions.add(
                    new Detention(
                            imo,
                            name,
                            blank(HtmlTables.text(row.get(2))),
                            blank(HtmlTables.text(row.get(3))),
                            PscDetentions.number(HtmlTables.text(row.get(4))),
                            blank(HtmlTables.text(row.get(5))),
                            blank(HtmlTables.text(row.get(6))),
                            company,
                            blank(HtmlTables.text(row.get(9))),
                            PscDetentions.date(HtmlTables.text(row.get(10))),
                            PscDetentions.date(HtmlTables.text(row.get(11))),
                            HtmlTables.lines(row.get(12)).size()));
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
