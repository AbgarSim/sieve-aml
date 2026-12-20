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
 * Fetches the Kansas Medicaid Termination List: providers the Kansas Department of Health and
 * Environment (KDHE) has terminated from the Kansas Medical Assistance Program (KMAP).
 *
 * <p>KDHE publishes one workbook whose first row carries the revision date and whose second row is
 * the header: termination date, D/B/A business name, name, provider type, KMAP provider numbers,
 * NPIs and comments (the reason). The name column holds a person written "First M. Last" or, for
 * some rows, a business. A person's D/B/A business becomes a record of its own (two businesses may
 * be joined with " / "); a business's D/B/A name, or a name in brackets after it, becomes an alias.
 * Ids are {@code us-ks-med-} plus a hash of the name, date and KMAP number. Records are tagged
 * {@link RiskTopic#DEBARMENT}.
 *
 * @see <a href="https://www.kdhe.ks.gov/172/Medicaid">KDHE: Medicaid program integrity</a>
 */
public final class UsKsMedicaidTerminationsProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.kdhe.ks.gov/DocumentCenter/View/517/Termination-List-XLSX";
    private static final SanctionsProgram PROGRAM =
            new SanctionsProgram(
                    "US-KS-MEDICAID-TERMINATION",
                    "Kansas Medicaid (KMAP) terminated provider",
                    ListSource.US_KS_MEDICAID_TERMINATIONS);
    private static final DataFormatter FORMAT = new DataFormatter(Locale.ROOT);
    private static final Pattern BRACKETED = Pattern.compile("^(.*?)\\s*\\(([^)]*)\\)\\s*$");

    /** Creates a provider that reads KDHE's termination workbook. */
    public UsKsMedicaidTerminationsProvider() {
        super(ListSource.US_KS_MEDICAID_TERMINATIONS, URI.create(DEFAULT_URL), "*/*");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the workbook URL
     * @param httpClient the HTTP client to use
     */
    public UsKsMedicaidTerminationsProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.US_KS_MEDICAID_TERMINATIONS,
                uri,
                "*/*",
                httpClient,
                Duration.ofSeconds(90));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        StableIds ids = new StableIds("us-ks-med-");
        Instant now = Instant.now();
        List<SanctionedEntity> entities = new ArrayList<>();
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(body))) {
            Sheet sheet = workbook.getSheetAt(0);
            Map<String, Integer> columns = null;
            for (Row row : sheet) {
                if (columns == null) {
                    Map<String, Integer> header = header(row);
                    if (header.containsKey("name") && header.containsKey("termination date")) {
                        columns = header;
                    }
                    continue;
                }
                String listed = MedicaidRecords.text(row, columns.get("name"));
                String dba = MedicaidRecords.text(row, columns.get("d/b/a business name"));
                if (listed == null && dba == null) {
                    continue;
                }
                Listing l =
                        new Listing(
                                listed,
                                dba,
                                MedicaidRecords.date(row, columns.get("termination date")),
                                MedicaidRecords.text(row, columns.get("provider type")),
                                MedicaidRecords.text(row, columns.get("kmap provider #")),
                                MedicaidRecords.text(row, columns.get("npi #")),
                                MedicaidRecords.text(row, columns.get("comments")));
                addEntities(l, ids, now, entities);
            }
            if (columns == null) {
                throw new ListIngestionException(
                        "KDHE termination workbook has no Name header; the file changed",
                        ListSource.US_KS_MEDICAID_TERMINATIONS);
            }
        } catch (ListIngestionException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new ListIngestionException(
                    "Failed to read KDHE termination workbook: " + e.getMessage(),
                    ListSource.US_KS_MEDICAID_TERMINATIONS,
                    e);
        }
        return entities;
    }

    private record Listing(
            String name,
            String dba,
            LocalDate date,
            String type,
            String kmap,
            String npi,
            String reason) {}

    private static void addEntities(
            Listing l, StableIds ids, Instant now, List<SanctionedEntity> out) {
        List<Identifier> identifiers = new ArrayList<>();
        identifiers.addAll(MedicaidRecords.identifiers(l.kmap(), "KMAP provider number"));
        identifiers.addAll(MedicaidRecords.npis(l.npi()));
        String date = l.date() == null ? null : l.date().toString();
        boolean person = l.name() != null && !MedicaidRecords.isCompany(l.name());
        if (l.name() != null && person) {
            NameInfo name = MedicaidRecords.firstLast(l.name());
            String remarks =
                    remarks(l) + (l.dba() == null ? "" : "; doing business as: " + l.dba());
            out.add(
                    MedicaidRecords.entity(
                            ids.next(l.name(), date, l.kmap()),
                            true,
                            ListSource.US_KS_MEDICAID_TERMINATIONS,
                            name,
                            List.of(),
                            List.of(),
                            identifiers,
                            List.of(),
                            remarks,
                            PROGRAM,
                            l.date(),
                            now));
            if (l.dba() != null) {
                for (String business : l.dba().split("\\s+/\\s+")) {
                    out.add(
                            MedicaidRecords.entity(
                                    ids.next(business, date, l.kmap()),
                                    false,
                                    ListSource.US_KS_MEDICAID_TERMINATIONS,
                                    MedicaidRecords.whole(business.strip(), NameType.PRIMARY),
                                    List.of(),
                                    List.of(),
                                    identifiers,
                                    List.of(),
                                    remarks(l) + "; business of: " + name.fullName(),
                                    PROGRAM,
                                    l.date(),
                                    now));
                }
            }
            return;
        }
        String listed = l.name() != null ? l.name() : l.dba();
        String primary = listed;
        List<NameInfo> aliases = new ArrayList<>();
        Matcher b = BRACKETED.matcher(listed);
        if (b.matches() && !b.group(1).isBlank()) {
            primary = b.group(1);
            aliases.add(MedicaidRecords.whole(b.group(2).strip(), NameType.AKA));
        }
        if (l.name() != null && l.dba() != null) {
            aliases.add(MedicaidRecords.whole(l.dba(), NameType.AKA));
        }
        out.add(
                MedicaidRecords.entity(
                        ids.next(listed, date, l.kmap()),
                        false,
                        ListSource.US_KS_MEDICAID_TERMINATIONS,
                        MedicaidRecords.whole(primary, NameType.PRIMARY),
                        aliases,
                        List.of(),
                        identifiers,
                        List.of(),
                        remarks(l),
                        PROGRAM,
                        l.date(),
                        now));
    }

    private static String remarks(Listing l) {
        StringBuilder remarks = new StringBuilder("Terminated from Kansas Medicaid (KMAP)");
        if (l.date() != null) {
            remarks.append(" from ").append(l.date());
        }
        if (l.reason() != null) {
            remarks.append("; reason: ").append(l.reason());
        }
        if (l.type() != null) {
            remarks.append("; provider type: ").append(l.type());
        }
        return remarks.toString();
    }

    private static Map<String, Integer> header(Row row) {
        Map<String, Integer> header = new HashMap<>();
        for (Cell cell : row) {
            String value =
                    FORMAT.formatCellValue(cell)
                            .strip()
                            .replaceAll(":$", "")
                            .strip()
                            .toLowerCase(Locale.ROOT);
            if (!value.isEmpty()) {
                header.putIfAbsent(value, cell.getColumnIndex());
            }
        }
        return header;
    }
}
