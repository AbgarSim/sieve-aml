package dev.sieve.ingest.usmedicaid;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.core.model.ScriptType;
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
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;

/**
 * Fetches the Ohio Medicaid Provider Exclusion and Suspension List: people and organisations the
 * Ohio Department of Medicaid has excluded, suspended or terminated.
 *
 * <p>The department's page links a workbook whose name carries its date
 * ("ExclusionSuspensionList_12_18_2026.xlsx"), so the page is read first and that link is
 * downloaded. The workbook has a sheet of individuals (last, first and middle name, date of birth,
 * NPIs, Medicaid provider ids, status, action date, date added, provider type) and a sheet of
 * organisations (NPI, name, address, provider ids, status, dates, provider type); sheets are told
 * apart by their headers. A former surname in brackets ("Batenburg (Kamzelski)") or after "aka"
 * becomes an alias, as does an organisation's name after "dba". Ids are {@code us-oh-med-} plus a
 * hash of the name, date of birth or address, and provider ids. Records are tagged {@link
 * RiskTopic#DEBARMENT}.
 *
 * @see <a
 *     href="https://medicaid.ohio.gov/resources-for-providers/enrollment-and-support/provider-enrollment/provider-exclusion-and-suspension-list">Ohio
 *     Department of Medicaid: provider exclusion and suspension list</a>
 */
public final class UsOhMedicaidExclusionsProvider extends AbstractListProvider {

    private static final String DEFAULT_PAGE =
            "https://medicaid.ohio.gov/resources-for-providers/enrollment-and-support/"
                    + "provider-enrollment/provider-exclusion-and-suspension-list";
    private static final SanctionsProgram PROGRAM =
            new SanctionsProgram(
                    "US-OH-MEDICAID-EXCLUSION",
                    "Ohio Medicaid excluded or suspended provider",
                    ListSource.US_OH_MEDICAID_EXCLUSIONS);
    private static final DataFormatter FORMAT = new DataFormatter(Locale.ROOT);
    private static final Pattern LIST_LINK =
            Pattern.compile(
                    "href=\"([^\"]*ExclusionSuspensionList[^\"]*\\.xlsx)\"",
                    Pattern.CASE_INSENSITIVE);
    private static final Pattern FORMER = Pattern.compile("^(.*?)\\s*\\(([^)]*)\\)\\s*$");
    private static final Pattern AKA =
            Pattern.compile("^(.*?)\\s+(?:aka|a\\.k\\.a\\.?)\\s+(.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern DBA =
            Pattern.compile("^(.*?),?\\s+(?:dba|d/b/a)\\s+(.+)$", Pattern.CASE_INSENSITIVE);

    private final URI pageUri;

    /** Creates a provider that reads the department's page and the workbook it links. */
    public UsOhMedicaidExclusionsProvider() {
        super(ListSource.US_OH_MEDICAID_EXCLUSIONS, URI.create(DEFAULT_PAGE), "*/*");
        this.pageUri = URI.create(DEFAULT_PAGE);
    }

    /**
     * Creates a provider with a custom page URI and HTTP client (for testing).
     *
     * @param pageUri the page that links the workbook
     * @param httpClient the HTTP client to use
     */
    public UsOhMedicaidExclusionsProvider(URI pageUri, HttpClient httpClient) {
        super(
                ListSource.US_OH_MEDICAID_EXCLUSIONS,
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
                    "Ohio Medicaid exclusion page failed [status=" + page.statusCode() + "]");
        }
        String link = listLink(new String(page.body(), StandardCharsets.UTF_8));
        if (link == null) {
            throw new IOException("Ohio Medicaid exclusion page no longer links the workbook");
        }
        URI file = pageUri.resolve(link.replace(" ", "%20"));
        log.info("Ohio Medicaid exclusion file [uri={}]", file);
        return HttpRequest.newBuilder(file)
                .timeout(Duration.ofSeconds(90))
                .header("User-Agent", "sieve-aml/1.0")
                .header("Accept", "*/*")
                .GET()
                .build();
    }

    /** The first exclusion-list workbook link on the page, or {@code null}. */
    static String listLink(String html) {
        Matcher m = LIST_LINK.matcher(html);
        return m.find() ? m.group(1) : null;
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        StableIds ids = new StableIds("us-oh-med-");
        Instant now = Instant.now();
        List<SanctionedEntity> entities = new ArrayList<>();
        boolean found = false;
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(body))) {
            for (Sheet sheet : workbook) {
                Map<String, Integer> columns = null;
                boolean people = false;
                for (Row row : sheet) {
                    if (columns == null) {
                        Map<String, Integer> header = header(row);
                        if (header.containsKey("last name")) {
                            columns = header;
                            people = true;
                        } else if (header.containsKey("organization name")) {
                            columns = header;
                        }
                        continue;
                    }
                    SanctionedEntity e =
                            people
                                    ? person(row, columns, ids, now)
                                    : organisation(row, columns, ids, now);
                    if (e != null) {
                        entities.add(e);
                    }
                }
                found |= columns != null;
            }
        } catch (IOException | RuntimeException e) {
            throw new ListIngestionException(
                    "Failed to read Ohio Medicaid exclusion workbook: " + e.getMessage(),
                    ListSource.US_OH_MEDICAID_EXCLUSIONS,
                    e);
        }
        if (!found) {
            throw new ListIngestionException(
                    "Ohio Medicaid exclusion workbook has no Last Name or Organization Name header;"
                            + " the file changed",
                    ListSource.US_OH_MEDICAID_EXCLUSIONS);
        }
        return entities;
    }

    private static SanctionedEntity person(
            Row row, Map<String, Integer> columns, StableIds ids, Instant now) {
        String last = MedicaidRecords.text(row, columns.get("last name"));
        String first = MedicaidRecords.text(row, columns.get("first name"));
        if (last == null) {
            return null;
        }
        String middle = MedicaidRecords.text(row, columns.get("middle name"));
        List<String> otherSurnames = new ArrayList<>();
        Matcher former = FORMER.matcher(last);
        if (former.matches() && !former.group(1).isBlank()) {
            last = former.group(1);
            otherSurnames.add(former.group(2).strip());
        }
        Matcher aka = AKA.matcher(last);
        if (aka.matches()) {
            last = aka.group(1);
            otherSurnames.add(aka.group(2).strip());
        }
        NameInfo name = MedicaidRecords.person(first, middle, last);
        List<NameInfo> aliases = new ArrayList<>();
        for (String other : otherSurnames) {
            NameInfo alt = MedicaidRecords.person(first, middle, other);
            aliases.add(
                    new NameInfo(
                            alt.fullName(),
                            alt.givenName(),
                            alt.familyName(),
                            alt.middleName(),
                            null,
                            NameType.AKA,
                            NameStrength.STRONG,
                            ScriptType.LATIN));
        }
        LocalDate dob = MedicaidRecords.date(row, columns.get("dob"));
        String providerIds = MedicaidRecords.text(row, columns.get("provider id"));
        List<Identifier> identifiers =
                new ArrayList<>(
                        MedicaidRecords.npis(MedicaidRecords.text(row, columns.get("npi"))));
        identifiers.addAll(MedicaidRecords.identifiers(providerIds, "Ohio Medicaid provider id"));
        LocalDate action = MedicaidRecords.date(row, columns.get("action date"));
        return MedicaidRecords.entity(
                ids.next(name.fullName(), dob == null ? null : dob.toString(), providerIds),
                true,
                ListSource.US_OH_MEDICAID_EXCLUSIONS,
                name,
                aliases,
                List.of(),
                identifiers,
                dob == null ? List.of() : List.of(dob),
                remarks(row, columns, action),
                PROGRAM,
                action,
                now);
    }

    private static SanctionedEntity organisation(
            Row row, Map<String, Integer> columns, StableIds ids, Instant now) {
        String listed = MedicaidRecords.text(row, columns.get("organization name"));
        if (listed == null) {
            return null;
        }
        String primary = listed;
        List<NameInfo> aliases = new ArrayList<>();
        Matcher dba = DBA.matcher(listed);
        if (dba.matches() && !dba.group(1).isBlank()) {
            primary = dba.group(1).strip();
            aliases.add(MedicaidRecords.whole(dba.group(2).strip(), NameType.AKA));
        }
        String street1 = MedicaidRecords.text(row, columns.get("address 1"));
        String street2 = MedicaidRecords.text(row, columns.get("address 2"));
        String city = MedicaidRecords.text(row, columns.get("city"));
        String state = MedicaidRecords.text(row, columns.get("state"));
        String zip = MedicaidRecords.text(row, columns.get("zip code"));
        StringJoiner street = new StringJoiner(", ");
        if (street1 != null) {
            street.add(street1);
        }
        if (street2 != null) {
            street.add(street2);
        }
        StringJoiner full = new StringJoiner(", ");
        for (String part : new String[] {street.toString(), city, state, zip}) {
            if (part != null && !part.isEmpty()) {
                full.add(part);
            }
        }
        List<Address> addresses =
                full.length() == 0
                        ? List.of()
                        : List.of(
                                new Address(
                                        street.length() == 0 ? null : street.toString(),
                                        city,
                                        state,
                                        zip,
                                        "US",
                                        full.toString()));
        String providerIds = MedicaidRecords.text(row, columns.get("provider id"));
        List<Identifier> identifiers =
                new ArrayList<>(
                        MedicaidRecords.npis(MedicaidRecords.text(row, columns.get("npi"))));
        identifiers.addAll(MedicaidRecords.identifiers(providerIds, "Ohio Medicaid provider id"));
        LocalDate action = MedicaidRecords.date(row, columns.get("action date"));
        return MedicaidRecords.entity(
                ids.next(listed, full.toString(), providerIds),
                false,
                ListSource.US_OH_MEDICAID_EXCLUSIONS,
                MedicaidRecords.whole(primary, NameType.PRIMARY),
                aliases,
                addresses,
                identifiers,
                List.of(),
                remarks(row, columns, action),
                PROGRAM,
                action,
                now);
    }

    private static String remarks(Row row, Map<String, Integer> columns, LocalDate action) {
        String status = MedicaidRecords.text(row, columns.get("status"));
        String type = MedicaidRecords.text(row, columns.get("provider type"));
        StringBuilder remarks = new StringBuilder("Ohio Medicaid provider");
        if (status != null) {
            remarks.append(" ").append(status.toLowerCase(Locale.ROOT));
        }
        if (action != null) {
            remarks.append("; action date ").append(action);
        }
        if (type != null) {
            remarks.append("; provider type: ").append(type);
        }
        return remarks.toString();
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
