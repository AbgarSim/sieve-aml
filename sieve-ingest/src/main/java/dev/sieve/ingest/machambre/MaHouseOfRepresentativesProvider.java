package dev.sieve.ingest.machambre;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Gender;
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
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;

/**
 * Fetches the members of Morocco's House of Representatives (Chambre des Représentants) from the
 * workbook published on the national open data portal, data.gov.ma, as politically exposed persons.
 *
 * <p>The workbook has an Arabic sheet ({@code ar}) and a French sheet ({@code fr}) with one row per
 * deputy: constituency type (local or regional), region, prefecture or province, constituency, full
 * name, party, gender and parliamentary group. The two sheets are not in the same order, so only
 * the French sheet is read. The file gives no ids; ids are {@code ma-hor-} plus a hash of the name
 * and constituency. Tagged {@link RiskTopic#PEP}, so the public site does not publish these
 * records.
 *
 * @see <a
 *     href="https://data.gov.ma/data/fr/dataset/cc2ed3f0-218b-4cd7-99ce-7f0d99cd5aff">data.gov.ma:
 *     list of deputies</a>
 */
public final class MaHouseOfRepresentativesProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://data.gov.ma/data/fr/dataset/cc2ed3f0-218b-4cd7-99ce-7f0d99cd5aff/resource/"
                    + "31a247d0-5c34-48e3-8c47-8df8dd30bf0c/download/opendata-liste-dep-v2.xlsx";
    private static final DataFormatter FORMAT = new DataFormatter(Locale.ROOT);
    private static final String NAME_COLUMN = "prénom et nom";
    private static final int MAX_COLUMNS = 20;

    /** Creates a provider that reads the published workbook. */
    public MaHouseOfRepresentativesProvider() {
        super(ListSource.MA_HOUSE_OF_REPRESENTATIVES, URI.create(DEFAULT_URL), "*/*");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the workbook URL
     * @param httpClient the HTTP client to use
     */
    public MaHouseOfRepresentativesProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.MA_HOUSE_OF_REPRESENTATIVES,
                uri,
                "*/*",
                httpClient,
                Duration.ofSeconds(120));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<SanctionedEntity> entities = new ArrayList<>();
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(body))) {
            Sheet sheet = workbook.getSheet("fr");
            if (sheet == null) {
                throw new ListIngestionException(
                        "Moroccan deputies workbook has no 'fr' sheet; the file changed",
                        ListSource.MA_HOUSE_OF_REPRESENTATIVES);
            }
            StableIds ids = new StableIds("ma-hor-");
            Map<String, Integer> columns = null;
            for (Row row : sheet) {
                if (columns == null) {
                    Map<String, Integer> header = header(row);
                    if (header.containsKey(NAME_COLUMN)) {
                        columns = header;
                    }
                    continue;
                }
                String name = text(row, columns, NAME_COLUMN);
                if (name == null) {
                    continue;
                }
                String constituency = text(row, columns, "nom de la circonscription");
                entities.add(
                        toEntity(ids.next(name, constituency), name, constituency, row, columns));
            }
            if (columns == null) {
                throw new ListIngestionException(
                        "Moroccan deputies workbook has no 'Prénom et Nom' header; the file"
                                + " changed",
                        ListSource.MA_HOUSE_OF_REPRESENTATIVES);
            }
        } catch (ListIngestionException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new ListIngestionException(
                    "Failed to read Moroccan deputies workbook: " + e.getMessage(),
                    ListSource.MA_HOUSE_OF_REPRESENTATIVES,
                    e);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Moroccan deputies workbook had no deputies; the file changed",
                    ListSource.MA_HOUSE_OF_REPRESENTATIVES);
        }
        return entities;
    }

    private static SanctionedEntity toEntity(
            String id, String name, String constituency, Row row, Map<String, Integer> columns) {
        StringBuilder role = new StringBuilder("Member of the House of Representatives (Morocco)");
        if (constituency != null) {
            String type = text(row, columns, "type de circonscription");
            role.append(
                            "régionale".equalsIgnoreCase(type)
                                    ? "; regional list: "
                                    : "; constituency: ")
                    .append(constituency);
        }
        String party = text(row, columns, "appartenance politique");
        if (party != null) {
            role.append("; party: ").append(party);
        }
        String group = text(row, columns, "groupe ou groupement parlementaire");
        if (group != null) {
            role.append("; ").append(group);
        }
        SanctionedEntity entity =
                new SanctionedEntity(
                        id,
                        EntityType.INDIVIDUAL,
                        ListSource.MA_HOUSE_OF_REPRESENTATIVES,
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
                        List.of(),
                        List.of(),
                        List.of("MA"),
                        List.of(),
                        List.of(),
                        List.of(),
                        role.toString(),
                        List.of(
                                new SanctionsProgram(
                                        "MA-HOUSE-OF-REPRESENTATIVES",
                                        "Member of the House of Representatives of Morocco",
                                        ListSource.MA_HOUSE_OF_REPRESENTATIVES)),
                        null,
                        Instant.now(),
                        Set.of(RiskTopic.PEP),
                        List.of());
        String gender = text(row, columns, "genre");
        if ("Homme".equalsIgnoreCase(gender)) {
            return entity.withGender(Gender.MALE);
        }
        return "Femme".equalsIgnoreCase(gender) ? entity.withGender(Gender.FEMALE) : entity;
    }

    private static Map<String, Integer> header(Row row) {
        Map<String, Integer> header = new HashMap<>();
        for (Cell cell : row) {
            if (cell.getColumnIndex() >= MAX_COLUMNS) {
                break;
            }
            String value = FORMAT.formatCellValue(cell).strip().toLowerCase(Locale.ROOT);
            if (!value.isEmpty()) {
                header.putIfAbsent(value, cell.getColumnIndex());
            }
        }
        return header;
    }

    private static String text(Row row, Map<String, Integer> columns, String column) {
        Integer index = columns.get(column);
        if (index == null) {
            return null;
        }
        Cell cell = row.getCell(index);
        if (cell == null) {
            return null;
        }
        String s = FORMAT.formatCellValue(cell).strip().replaceAll("\\s+", " ");
        return s.isEmpty() ? null : s;
    }
}
