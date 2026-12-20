package dev.sieve.ingest.ps;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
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
import java.net.URI;
import java.net.http.HttpClient;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;

/**
 * Fetches Palestine's national list of terrorist designations under UN Security Council resolution
 * 1373, published by the Committee for the Implementation of UN Security Council Resolutions as an
 * Excel 97 workbook in Arabic.
 *
 * <p>The workbook has a sheet of individuals and a sheet of entities; the header row is found by
 * its labels. A name cell holds the Arabic name and, after "بالعبرية" (in Hebrew) or "بالإنجليزية"
 * (in English), the same name in that language; those and the nicknames the cell or the nickname
 * column gives become aliases. Individuals carry gender, date of birth, identity document,
 * nationality, address and the group they are linked to; entities a description. The names of
 * parents are left out. Ids are {@code ps-nt-} plus a hash of the sheet and the Arabic name,
 * because the row numbers are not filled in for every row.
 *
 * @see <a href="https://sanction.pgp.ps/ar/SanctionFiles_arb">لجنة تنفيذ قرارات مجلس الامن الدولي:
 *     قوائم الحظر</a>
 */
public final class PsTerroristsProvider extends AbstractListProvider {

    /** The download link of the national list (1373) on the Committee's sanctions page. */
    public static final String DEFAULT_URL = "https://sanction.pgp.ps/UNSanction/DownloadLink";

    private static final Pattern LANGUAGE = Pattern.compile("،?\\s*(بالعبرية|بالإنجليزية)\\s*:?");
    private static final Pattern NICKNAME = Pattern.compile("^(?:ملقب|اسم الشهرة)\\s*");
    private static final Pattern DATE = Pattern.compile("(\\d{4})[/-](\\d{1,2})[/-](\\d{1,2})");
    private static final String QUOTES = "\"“”";
    private static final DataFormatter FORMAT = new DataFormatter(Locale.ROOT);
    private static final SanctionsProgram PROGRAM =
            new SanctionsProgram(
                    "PS-1373",
                    "Palestine national terrorist designations (UNSCR 1373)",
                    ListSource.PS_TERRORISTS);

    /** Creates a provider that reads the published workbook. */
    public PsTerroristsProvider() {
        super(ListSource.PS_TERRORISTS, URI.create(DEFAULT_URL), "*/*");
    }

    /**
     * Creates a provider with a custom source URI and HTTP client (for testing).
     *
     * @param sourceUri the URI to fetch the workbook from
     * @param httpClient the HTTP client to use for requests
     */
    public PsTerroristsProvider(URI sourceUri, HttpClient httpClient) {
        super(ListSource.PS_TERRORISTS, sourceUri, "*/*", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        List<SanctionedEntity> entities = new ArrayList<>();
        StableIds ids = new StableIds("ps-nt-");
        Instant now = Instant.now();
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(responseBody))) {
            for (Sheet sheet : workbook) {
                Map<String, Integer> columns = null;
                EntityType type = null;
                for (Row row : sheet) {
                    if (columns == null) {
                        Map<String, Integer> header = header(row);
                        if (header.containsKey("الإسم")) {
                            type = EntityType.INDIVIDUAL;
                            columns = header;
                        } else if (header.containsKey("الإسم الكيان")) {
                            type = EntityType.ORGANIZATION;
                            columns = header;
                        }
                        continue;
                    }
                    SanctionedEntity entity = toEntity(new Cells(row, columns), type, ids, now);
                    if (entity != null) {
                        entities.add(entity);
                    }
                }
            }
        } catch (Exception e) {
            throw new ListIngestionException(
                    "Failed to read the Palestine national list workbook: " + e.getMessage(),
                    ListSource.PS_TERRORISTS,
                    e);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "The Palestine national list workbook has no rows", ListSource.PS_TERRORISTS);
        }
        return entities;
    }

    private static Map<String, Integer> header(Row row) {
        Map<String, Integer> columns = new HashMap<>();
        for (Cell cell : row) {
            String label = text(cell);
            if (label != null) {
                columns.putIfAbsent(label.replaceAll("\\s+", " ").strip(), cell.getColumnIndex());
            }
        }
        return columns;
    }

    private static SanctionedEntity toEntity(Cells c, EntityType type, StableIds ids, Instant now) {
        boolean person = type == EntityType.INDIVIDUAL;
        String cell = c.text(person ? "الإسم" : "الإسم الكيان");
        if (cell == null) {
            return null;
        }
        Names names = names(cell);
        if (names.primary().isEmpty()) {
            return null;
        }
        Set<String> aliasNames = new LinkedHashSet<>(names.aliases());
        String nickname = c.text("الكنية");
        if (nickname != null) {
            aliasNames.add(nickname);
        }
        aliasNames.remove(names.primary());
        List<NameInfo> aliases = new ArrayList<>();
        for (String alias : aliasNames) {
            aliases.add(
                    new NameInfo(alias, null, null, null, null, NameType.AKA, null, script(alias)));
        }

        StringJoiner remarks = new StringJoiner("\n");
        List<Identifier> identifiers = new ArrayList<>();
        List<Address> addresses = new ArrayList<>();
        List<LocalDate> dobs = new ArrayList<>();
        List<String> nationalities = new ArrayList<>();
        Gender gender = null;
        if (person) {
            String linked = c.text("الكيان المرتبط");
            if (linked != null) {
                remarks.add("Linked to: " + linked);
            }
            LocalDate dob = c.date("تاريخ الميلاد");
            if (dob != null) {
                dobs.add(dob);
            }
            String docType = c.text("الوثيقة الشخصية");
            String number = c.text("رقم الوثيقة");
            if (number != null) {
                identifiers.add(
                        new Identifier(
                                IdentifierType.NATIONAL_ID,
                                number,
                                docType != null && israeli(docType) ? "IL" : null,
                                docType));
            }
            String nationality = c.text("الجنسية");
            if (nationality != null) {
                if (israeli(nationality)) {
                    nationalities.add("IL");
                }
                remarks.add("Nationality: " + nationality);
            }
            String address = c.text("العنوان");
            if (address != null) {
                addresses.add(new Address(null, null, null, null, null, address));
            }
            String g = c.text("الجنس");
            if (g != null) {
                gender =
                        g.startsWith("ذكر")
                                ? Gender.MALE
                                : g.contains("نثى") ? Gender.FEMALE : null;
            }
            String change = c.text("مضمون آخر تعديل");
            if (change != null) {
                remarks.add("Last amendment: " + change);
            }
        } else {
            String description = c.text("الوصف");
            if (description != null) {
                remarks.add(description);
            }
            String change = c.text("آخر تعديل");
            if (change != null) {
                remarks.add("Last amendment: " + change);
            }
        }
        LocalDate listed = c.date("تاريخ الإدراج");

        SanctionedEntity entity =
                new SanctionedEntity(
                        ids.next(type.name(), names.primary()),
                        type,
                        ListSource.PS_TERRORISTS,
                        new NameInfo(
                                names.primary(),
                                null,
                                null,
                                null,
                                null,
                                NameType.PRIMARY,
                                NameStrength.STRONG,
                                ScriptType.ARABIC),
                        aliases,
                        addresses,
                        identifiers,
                        nationalities,
                        List.of(),
                        dobs,
                        List.of(),
                        remarks.length() == 0 ? null : remarks.toString(),
                        List.of(PROGRAM),
                        listed == null ? null : listed.atStartOfDay(ZoneOffset.UTC).toInstant(),
                        now,
                        Set.of(RiskTopic.SANCTION),
                        List.of());
        return gender == null ? entity : entity.withGender(gender);
    }

    /**
     * Splits a name cell into the Arabic name and its aliases: the Hebrew or English spelling that
     * follows "بالعبرية" or "بالإنجليزية", and nicknames after an Arabic comma.
     *
     * @param cell the name cell
     * @return the primary name and the aliases, in order
     */
    static Names names(String cell) {
        String[] parts = LANGUAGE.split(cell.replace('\u00a0', ' '));
        List<String> aliases = new ArrayList<>();
        String[] arabic = parts[0].split("،");
        String primary = tidy(arabic[0]);
        for (int i = 1; i < arabic.length; i++) {
            String alias = tidy(NICKNAME.matcher(tidy(arabic[i])).replaceFirst(""));
            if (!alias.isEmpty()) {
                aliases.add(alias);
            }
        }
        for (int i = 1; i < parts.length; i++) {
            String alias = tidy(parts[i]);
            if (!alias.isEmpty()) {
                aliases.add(alias);
            }
        }
        return new Names(primary, aliases);
    }

    private static String tidy(String s) {
        String t = s.replaceAll("\\s+", " ").strip().replaceAll("[،,:]+$", "").strip();
        if (t.length() > 1
                && ((t.startsWith("(") && t.endsWith(")") && t.indexOf('(', 1) < 0)
                        || (QUOTES.indexOf(t.charAt(0)) >= 0
                                && QUOTES.indexOf(t.charAt(t.length() - 1)) >= 0))) {
            t = t.substring(1, t.length() - 1).strip();
        }
        return t;
    }

    private static boolean israeli(String s) {
        return s.contains("سرائيل");
    }

    private static ScriptType script(String name) {
        for (int i = 0; i < name.length(); i++) {
            Character.UnicodeScript s = Character.UnicodeScript.of(name.charAt(i));
            if (s == Character.UnicodeScript.ARABIC) {
                return ScriptType.ARABIC;
            }
            if (s == Character.UnicodeScript.LATIN) {
                return ScriptType.LATIN;
            }
            if (s == Character.UnicodeScript.HEBREW) {
                return ScriptType.OTHER;
            }
        }
        return null;
    }

    private static String text(Cell cell) {
        if (cell == null) {
            return null;
        }
        String value = FORMAT.formatCellValue(cell).replace('\u00a0', ' ').strip();
        return value.isEmpty() || value.equals("-") ? null : value;
    }

    /**
     * A name cell read into its parts.
     *
     * @param primary the Arabic name
     * @param aliases the other spellings and nicknames
     */
    record Names(String primary, List<String> aliases) {}

    /** One sheet row read by header label. */
    private record Cells(Row row, Map<String, Integer> columns) {
        String text(String label) {
            Integer index = columns.get(label);
            return index == null ? null : PsTerroristsProvider.text(row.getCell(index));
        }

        LocalDate date(String label) {
            Integer index = columns.get(label);
            Cell cell = index == null ? null : row.getCell(index);
            if (cell == null) {
                return null;
            }
            if (cell.getCellType() == CellType.NUMERIC) {
                return DateUtil.isValidExcelDate(cell.getNumericCellValue())
                        ? cell.getLocalDateTimeCellValue().toLocalDate()
                        : null;
            }
            String value = PsTerroristsProvider.text(cell);
            Matcher m = value == null ? null : DATE.matcher(value);
            if (m == null || !m.find()) {
                return null;
            }
            try {
                return LocalDate.of(
                        Integer.parseInt(m.group(1)),
                        Integer.parseInt(m.group(2)),
                        Integer.parseInt(m.group(3)));
            } catch (DateTimeException e) {
                return null;
            }
        }
    }
}
