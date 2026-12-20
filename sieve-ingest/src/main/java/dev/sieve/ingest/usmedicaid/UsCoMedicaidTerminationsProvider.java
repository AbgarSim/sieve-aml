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
 * Fetches the Colorado Terminated Provider List: people and businesses whose participation in
 * Health First Colorado (Colorado's Medicaid program) the Department of Health Care Policy and
 * Financing (HCPF) has terminated for cause.
 *
 * <p>HCPF's provider-termination page links a workbook whose name carries the date it runs to
 * ("Terminations for cause ef. 12.2.26.xlsx"), so the page is read first and its terminations link
 * is downloaded. The sheet has provider name, "doing business as" name, NPI ("N/A" when there is
 * none), termination authority (the rule cited) and effective date. Names written "LAST, FIRST" are
 * people (a credential after the surname, "BERKE MD", is dropped); names that read as businesses
 * are kept whole, and a person named in brackets after a business is kept in the remarks. A "doing
 * business as" name becomes an alias. The reinstated-provider list on the same page is not read.
 * Ids are {@code us-co-med-} plus a hash of the name, NPI and date. Records are tagged {@link
 * RiskTopic#DEBARMENT}.
 *
 * @see <a href="https://hcpf.colorado.gov/provider-termination">HCPF: provider termination and
 *     reinstatements</a>
 */
public final class UsCoMedicaidTerminationsProvider extends AbstractListProvider {

    private static final String DEFAULT_PAGE = "https://hcpf.colorado.gov/provider-termination";
    private static final SanctionsProgram PROGRAM =
            new SanctionsProgram(
                    "US-CO-MEDICAID-TERMINATION",
                    "Health First Colorado provider terminated for cause",
                    ListSource.US_CO_MEDICAID_TERMINATIONS);
    private static final DataFormatter FORMAT = new DataFormatter(Locale.ROOT);
    private static final Pattern LIST_LINK =
            Pattern.compile(
                    "href=\"([^\"]*/Terminations[^\"]*\\.xlsx)\"", Pattern.CASE_INSENSITIVE);
    private static final Pattern BRACKETED = Pattern.compile("^(.*?)\\s*\\(([^)]*)\\)\\s*$");

    private final URI pageUri;

    /** Creates a provider that reads HCPF's provider-termination page and the workbook it links. */
    public UsCoMedicaidTerminationsProvider() {
        super(ListSource.US_CO_MEDICAID_TERMINATIONS, URI.create(DEFAULT_PAGE), "*/*");
        this.pageUri = URI.create(DEFAULT_PAGE);
    }

    /**
     * Creates a provider with a custom page URI and HTTP client (for testing).
     *
     * @param pageUri the page that links the workbook
     * @param httpClient the HTTP client to use
     */
    public UsCoMedicaidTerminationsProvider(URI pageUri, HttpClient httpClient) {
        super(
                ListSource.US_CO_MEDICAID_TERMINATIONS,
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
                    "HCPF provider-termination page failed [status=" + page.statusCode() + "]");
        }
        String link = listLink(new String(page.body(), StandardCharsets.UTF_8));
        if (link == null) {
            throw new IOException(
                    "HCPF provider-termination page no longer links a terminations list");
        }
        URI file = pageUri.resolve(link.replace(" ", "%20"));
        log.info("HCPF terminations file [uri={}]", file);
        return HttpRequest.newBuilder(file)
                .timeout(Duration.ofSeconds(90))
                .header("User-Agent", "sieve-aml/1.0")
                .header("Accept", "*/*")
                .GET()
                .build();
    }

    /** The first terminations workbook link on the page, or {@code null}. */
    static String listLink(String html) {
        Matcher m = LIST_LINK.matcher(html);
        return m.find() ? m.group(1) : null;
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        StableIds ids = new StableIds("us-co-med-");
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
                String npi = MedicaidRecords.text(row, columns.get("npi"));
                String dba = MedicaidRecords.text(row, column(columns, "doing business as"));
                String authority = MedicaidRecords.text(row, columns.get("termination authority"));
                LocalDate date =
                        MedicaidRecords.date(row, column(columns, "termination effective date"));
                entities.add(toEntity(listed, dba, npi, authority, date, ids, now));
            }
            if (columns == null) {
                throw new ListIngestionException(
                        "HCPF terminations workbook has no Provider Name header; the file changed",
                        ListSource.US_CO_MEDICAID_TERMINATIONS);
            }
        } catch (ListIngestionException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new ListIngestionException(
                    "Failed to read HCPF terminations workbook: " + e.getMessage(),
                    ListSource.US_CO_MEDICAID_TERMINATIONS,
                    e);
        }
        return entities;
    }

    private static SanctionedEntity toEntity(
            String listed,
            String dba,
            String npi,
            String authority,
            LocalDate date,
            StableIds ids,
            Instant now) {
        String primary = listed;
        String bracketed = null;
        Matcher b = BRACKETED.matcher(listed);
        if (b.matches() && !b.group(1).isBlank()) {
            primary = b.group(1);
            bracketed = b.group(2).strip();
        }
        boolean person = !MedicaidRecords.isCompany(primary) && primary.contains(",");
        NameInfo name =
                person
                        ? MedicaidRecords.lastFirst(primary)
                        : MedicaidRecords.whole(primary, NameType.PRIMARY);
        List<NameInfo> aliases =
                dba == null ? List.of() : List.of(MedicaidRecords.whole(dba, NameType.AKA));
        List<Identifier> identifiers = MedicaidRecords.npis(npi);
        StringBuilder remarks =
                new StringBuilder("Terminated for cause from Health First Colorado (Medicaid)");
        if (date != null) {
            remarks.append(" from ").append(date);
        }
        if (authority != null) {
            remarks.append("; authority: ").append(authority);
        }
        if (bracketed != null) {
            remarks.append("; listed with: ").append(bracketed);
        }
        return MedicaidRecords.entity(
                ids.next(listed, npi, date == null ? null : date.toString()),
                person,
                ListSource.US_CO_MEDICAID_TERMINATIONS,
                name,
                aliases,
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
