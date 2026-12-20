package dev.sieve.ingest.usmedicaid;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.StableIds;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;

/**
 * Fetches the list of suspended or excluded MassHealth providers: people and businesses the
 * Massachusetts Executive Office of Health and Human Services has suspended or excluded from
 * MassHealth (Massachusetts Medicaid).
 *
 * <p>The mass.gov page links the monthly list as a PDF and as a workbook under addresses that
 * change each month, so the page is read first and the link marked "Open XLSX file" is downloaded.
 * The first sheet has a title row, then provider name, provider type, NPI, unique id (for personal
 * care attendants, who have no NPI), reason and effective date; the second sheet lists reinstated
 * providers and is not read. Names are written "FIRST M LAST"; a name that reads as a business, or
 * whose provider type is an organisation, is kept whole. Ids are {@code us-ma-med-} plus a hash of
 * the name, NPI or unique id, and date. Records are tagged {@link RiskTopic#DEBARMENT}.
 *
 * @see <a
 *     href="https://www.mass.gov/info-details/learn-about-suspended-or-excluded-masshealth-providers">mass.gov:
 *     suspended or excluded MassHealth providers</a>
 */
public final class UsMaMassHealthExclusionsProvider extends AbstractListProvider {

    private static final String DEFAULT_PAGE =
            "https://www.mass.gov/info-details/learn-about-suspended-or-excluded-masshealth-providers";
    private static final SanctionsProgram PROGRAM =
            new SanctionsProgram(
                    "US-MA-MASSHEALTH-EXCLUSION",
                    "MassHealth suspended or excluded provider",
                    ListSource.US_MA_MASSHEALTH_EXCLUSIONS);
    private static final DataFormatter FORMAT = new DataFormatter(Locale.ROOT);
    private static final Pattern XLSX_LINK =
            Pattern.compile(
                    "href=\"([^\"]+/download)\">[^<]*<span class=\"ma__visually-hidden\">, Open XLSX",
                    Pattern.CASE_INSENSITIVE);
    private static final Pattern ORGANISATION_TYPE =
            Pattern.compile(
                    "AGENCY|ORGANIZATION|LABORATORY|HOSPICE|PHARMACY|CENTER|HOME|TRANSPORTATION"
                            + "|EQUIPMENT|PROGRAMS|FOSTER|PROSTHETICS");

    private final URI pageUri;

    /** Creates a provider that reads the mass.gov page and the workbook it links. */
    public UsMaMassHealthExclusionsProvider() {
        super(ListSource.US_MA_MASSHEALTH_EXCLUSIONS, URI.create(DEFAULT_PAGE), "*/*");
        this.pageUri = URI.create(DEFAULT_PAGE);
    }

    /**
     * Creates a provider with a custom page URI and HTTP client (for testing).
     *
     * @param pageUri the page that links the workbook
     * @param httpClient the HTTP client to use
     */
    public UsMaMassHealthExclusionsProvider(URI pageUri, HttpClient httpClient) {
        super(
                ListSource.US_MA_MASSHEALTH_EXCLUSIONS,
                pageUri,
                "*/*",
                httpClient,
                Duration.ofSeconds(120));
        this.pageUri = pageUri;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        HttpResponse<byte[]> page =
                client.send(
                        HttpRequest.newBuilder(pageUri)
                                .timeout(Duration.ofSeconds(60))
                                .header("Accept", "text/html")
                                .header("User-Agent", "sieve-aml/1.0")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (page.statusCode() != 200) {
            throw new IOException(
                    "mass.gov MassHealth exclusions page failed [status="
                            + page.statusCode()
                            + "]");
        }
        String link = listLink(new String(page.body(), StandardCharsets.UTF_8));
        if (link == null) {
            throw new IOException("mass.gov MassHealth exclusions page no longer links a workbook");
        }
        URI file = pageUri.resolve(link);
        log.info("MassHealth exclusions file [uri={}]", file);
        return HttpRequest.newBuilder(file)
                .timeout(Duration.ofSeconds(90))
                .header("User-Agent", "sieve-aml/1.0")
                .header("Accept", "*/*")
                .GET()
                .build();
    }

    /** The link marked "Open XLSX file" on the page, or {@code null}. */
    static String listLink(String html) {
        Matcher m = XLSX_LINK.matcher(html);
        return m.find() ? m.group(1) : null;
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        StableIds ids = new StableIds("us-ma-med-");
        Instant now = Instant.now();
        List<SanctionedEntity> entities = new ArrayList<>();
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(body))) {
            Sheet sheet = workbook.getSheetAt(0);
            Map<String, Integer> columns = null;
            for (Row row : sheet) {
                if (columns == null) {
                    Map<String, Integer> header = header(row);
                    if (header.containsKey("provider name")) {
                        columns = header;
                    }
                    continue;
                }
                String listed = MedicaidRecords.text(row, columns.get("provider name"));
                if (listed == null) {
                    continue;
                }
                String type = MedicaidRecords.text(row, columns.get("provider type"));
                String npi = MedicaidRecords.text(row, column(columns, "(npi)"));
                String unique = MedicaidRecords.text(row, columns.get("unique id"));
                String reason = MedicaidRecords.text(row, column(columns, "reason"));
                LocalDate date = MedicaidRecords.date(row, column(columns, "effective date"));
                entities.add(toEntity(listed, type, npi, unique, reason, date, ids, now));
            }
            if (columns == null) {
                throw new ListIngestionException(
                        "MassHealth workbook has no Provider Name header; the file changed",
                        ListSource.US_MA_MASSHEALTH_EXCLUSIONS);
            }
        } catch (ListIngestionException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new ListIngestionException(
                    "Failed to read MassHealth exclusions workbook: " + e.getMessage(),
                    ListSource.US_MA_MASSHEALTH_EXCLUSIONS,
                    e);
        }
        return entities;
    }

    private static SanctionedEntity toEntity(
            String listed,
            String type,
            String npi,
            String unique,
            String reason,
            LocalDate date,
            StableIds ids,
            Instant now) {
        boolean person =
                !MedicaidRecords.isCompany(listed)
                        && (type == null || !ORGANISATION_TYPE.matcher(type).find());
        NameInfo name =
                person
                        ? MedicaidRecords.firstLast(listed)
                        : MedicaidRecords.whole(listed, NameType.PRIMARY);
        List<Identifier> identifiers = new ArrayList<>(MedicaidRecords.npis(npi));
        identifiers.addAll(MedicaidRecords.identifiers(unique, "MassHealth unique id"));
        StringBuilder remarks = new StringBuilder("Suspended or excluded from MassHealth");
        if (date != null) {
            remarks.append(" from ").append(date);
        }
        if (reason != null) {
            remarks.append("; reason: ").append(reason);
        }
        if (type != null) {
            remarks.append("; provider type: ").append(type);
        }
        return MedicaidRecords.entity(
                ids.next(listed, npi == null ? unique : npi, date == null ? null : date.toString()),
                person,
                ListSource.US_MA_MASSHEALTH_EXCLUSIONS,
                name,
                List.of(),
                List.of(),
                identifiers,
                List.of(),
                remarks.toString(),
                PROGRAM,
                date,
                now);
    }

    private static Integer column(Map<String, Integer> columns, String contains) {
        for (Map.Entry<String, Integer> e : columns.entrySet()) {
            if (e.getKey().contains(contains)) {
                return e.getValue();
            }
        }
        return null;
    }

    private static Map<String, Integer> header(Row row) {
        Map<String, Integer> header = new HashMap<>();
        for (Cell cell : row) {
            String value = FORMAT.formatCellValue(cell).strip().toLowerCase(Locale.ROOT);
            if (!value.isEmpty()) {
                header.putIfAbsent(value, cell.getColumnIndex());
            }
        }
        return header;
    }
}
