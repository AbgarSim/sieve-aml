package dev.sieve.ingest.usmedicaid;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
import dev.sieve.core.model.EntityType;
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
import java.awt.geom.Point2D;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.PDFGraphicsStreamEngine;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

/**
 * Fetches the Wyoming Medicaid Provider Exclusion List: people and businesses the Wyoming
 * Department of Health has excluded from its Medicaid program.
 *
 * <p>The department's Medicaid page links a PDF whose path and name carry the date of the list
 * (".../2026/12/2026_12_01_-Wyoming-Medicaid-Exclusion-List.pdf"), so the page is read first and
 * its exclusion-list link is downloaded. The PDF is a spreadsheet printed as a table with last
 * name, first name, business name, provider type, provider number, city, state and exclusion date.
 * Cells wrap over several lines and are centred on their row, and not every row has a border, so
 * each line of text is placed in the column whose borders hold it and joined to the row whose
 * exclusion date is nearest, within the borders drawn around it. Rows with a last or first name are
 * people; the rest are businesses. Former surnames in brackets ("Abrams (McLagan)") and names after
 * "aka" become aliases; another business name is kept in the remarks. A ten-digit number in the
 * provider number column is also read as the NPI; a suffix after the surname ("Caton JR") moves to
 * the end of the name. A person listed twice with two businesses is one record. Ids are {@code
 * us-wy-med-} plus a hash of the name and date. Records are tagged {@link RiskTopic#DEBARMENT}.
 *
 * @see <a href="https://health.wyo.gov/healthcarefin/medicaid/">Wyoming Department of Health:
 *     Wyoming Medicaid</a>
 */
public final class UsWyMedicaidExclusionsProvider extends AbstractListProvider {

    private static final String DEFAULT_PAGE = "https://health.wyo.gov/healthcarefin/medicaid/";
    private static final String PROGRAM = "US-WY-MEDICAID-EXCLUSION";
    private static final int COLUMNS = 8;
    private static final Pattern LIST_LINK =
            Pattern.compile(
                    "href=\"([^\"]*Exclusion-List[^\"]*\\.pdf)\"", Pattern.CASE_INSENSITIVE);
    private static final Pattern DATE = Pattern.compile("\\d{1,2}/\\d{1,2}/\\d{4}");
    private static final DateTimeFormatter US_DATE = DateTimeFormatter.ofPattern("M/d/yyyy");
    private static final Pattern AKA =
            Pattern.compile(
                    "^\\(?\\s*(?:aka|a\\.k\\.a\\.?)\\s*[-:]?\\s*", Pattern.CASE_INSENSITIVE);
    private static final Pattern INLINE_AKA =
            Pattern.compile("\\s+(?:aka|a\\.k\\.a\\.?)\\s*[-:]?\\s*", Pattern.CASE_INSENSITIVE);
    private static final Pattern BRACKETS = Pattern.compile("\\s*\\(([^)]*)\\)\\s*");
    private static final Pattern NPI = Pattern.compile("(?<!\\d)(\\d{10})(?!\\d)");
    private static final Set<String> SUFFIXES = Set.of("JR", "SR", "II", "III", "IV");

    private final URI pageUri;

    /** Creates a provider that reads the Wyoming Medicaid page and the PDF it links. */
    public UsWyMedicaidExclusionsProvider() {
        super(ListSource.US_WY_MEDICAID_EXCLUSIONS, URI.create(DEFAULT_PAGE), "*/*");
        this.pageUri = URI.create(DEFAULT_PAGE);
    }

    /**
     * Creates a provider with a custom page URI and HTTP client (for testing).
     *
     * @param pageUri the page that links the PDF
     * @param httpClient the HTTP client to use
     */
    public UsWyMedicaidExclusionsProvider(URI pageUri, HttpClient httpClient) {
        super(
                ListSource.US_WY_MEDICAID_EXCLUSIONS,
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
                                .header("User-Agent", "sieve-aml/1.0")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (page.statusCode() != 200) {
            throw new IOException(
                    "Wyoming Medicaid page failed [status=" + page.statusCode() + "]");
        }
        String link = listLink(new String(page.body(), StandardCharsets.UTF_8));
        if (link == null) {
            throw new IOException("Wyoming Medicaid page no longer links an exclusion list");
        }
        URI file = pageUri.resolve(link.replace(" ", "%20"));
        log.info("Wyoming Medicaid exclusion list file [uri={}]", file);
        return HttpRequest.newBuilder(file)
                .timeout(Duration.ofSeconds(90))
                .header("User-Agent", "sieve-aml/1.0")
                .header("Accept", "*/*")
                .GET()
                .build();
    }

    /** The first exclusion-list PDF link on the page, or {@code null}. */
    static String listLink(String html) {
        Matcher m = LIST_LINK.matcher(html);
        return m.find() ? m.group(1) : null;
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<List<String>> rows;
        try {
            rows = rows(body);
        } catch (IOException | RuntimeException e) {
            throw new ListIngestionException(
                    "Failed to read the Wyoming Medicaid exclusion list PDF: " + e.getMessage(),
                    ListSource.US_WY_MEDICAID_EXCLUSIONS,
                    e);
        }
        if (rows.isEmpty()) {
            throw new ListIngestionException(
                    "No dated rows in the Wyoming Medicaid exclusion list PDF; the layout changed",
                    ListSource.US_WY_MEDICAID_EXCLUSIONS);
        }
        Map<String, Listed> byKey = new LinkedHashMap<>();
        for (List<String> row : rows) {
            Listed l = listed(row);
            if (l == null) {
                continue;
            }
            Listed existing = byKey.get(l.key());
            if (existing == null) {
                byKey.put(l.key(), l);
            } else {
                existing.businesses().addAll(l.businesses());
                existing.types().addAll(l.types());
                existing.numbers().addAll(l.numbers());
            }
        }
        StableIds ids = new StableIds("us-wy-med-");
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Listed l : byKey.values()) {
            entities.add(toEntity(l, ids));
        }
        return entities;
    }

    private record Listed(
            String key,
            NameInfo name,
            List<NameInfo> aliases,
            boolean person,
            Set<String> businesses,
            Set<String> types,
            Set<String> numbers,
            String city,
            String state,
            LocalDate date) {}

    /** Reads one table row: last, first, business, type, number, city, state, date. */
    private static Listed listed(List<String> row) {
        String last = row.get(0);
        String first = row.get(1);
        String business = row.get(2);
        LocalDate date;
        try {
            date = LocalDate.parse(row.get(7), US_DATE);
        } catch (DateTimeParseException e) {
            return null;
        }
        List<NameInfo> aliases = new ArrayList<>();
        Set<String> businesses = new LinkedHashSet<>();
        NameInfo name;
        boolean person = !last.isEmpty() || !first.isEmpty();
        if (person) {
            String family = BRACKETS.matcher(last).replaceAll(" ").strip();
            String given = first;
            String inlineAlias = null;
            Matcher inline = INLINE_AKA.matcher(given);
            if (inline.find()) {
                inlineAlias = given.substring(inline.end()).strip();
                given = given.substring(0, inline.start()).strip();
            }
            List<String> givenBrackets = new ArrayList<>();
            Matcher gb = BRACKETS.matcher(given);
            while (gb.find()) {
                givenBrackets.add(gb.group(1));
            }
            given = BRACKETS.matcher(given).replaceAll(" ").strip();
            if (family.isEmpty()) {
                // A row whose name sits one column to the right: "Larson | Regina M".
                family = given;
                given = AKA.matcher(business).find() ? "" : business;
                if (!given.isEmpty()) {
                    business = "";
                }
            }
            name = person(given, family, NameType.PRIMARY);
            int space = family.lastIndexOf(' ');
            if (space > 0
                    && SUFFIXES.contains(
                            family.substring(space + 1)
                                    .toUpperCase(Locale.ROOT)
                                    .replace(".", ""))) {
                String suffix = family.substring(space + 1);
                family = family.substring(0, space).strip();
                name =
                        new NameInfo(
                                (given.isEmpty() ? "" : given + " ") + family + " " + suffix,
                                given.isEmpty() ? null : given,
                                family,
                                null,
                                suffix,
                                NameType.PRIMARY,
                                NameStrength.STRONG,
                                ScriptType.LATIN);
            }
            Matcher lb = BRACKETS.matcher(last);
            while (lb.find()) {
                otherNames(lb.group(1), given, family, aliases);
            }
            for (String inside : givenBrackets) {
                otherNames(inside, given, family, aliases);
            }
            if (inlineAlias != null && !inlineAlias.isEmpty()) {
                if (inlineAlias.contains(" ")) {
                    aliases.add(plain(inlineAlias, NameType.AKA));
                } else {
                    aliases.add(person(inlineAlias, family, NameType.AKA));
                }
            }
            if (AKA.matcher(business).find()) {
                otherNames(business, given, family, aliases);
            } else if (!business.isEmpty()) {
                businesses.add(business);
            }
        } else if (!business.isEmpty()) {
            name = plain(business, NameType.PRIMARY);
        } else {
            return null;
        }
        Set<String> types = new LinkedHashSet<>();
        if (!row.get(3).isEmpty()) {
            types.add(row.get(3));
        }
        Set<String> numbers = new LinkedHashSet<>();
        String number = row.get(4);
        if (!number.isEmpty() && !number.equalsIgnoreCase("N/A")) {
            numbers.add(number);
        }
        return new Listed(
                name.fullName().toUpperCase(Locale.ROOT) + "|" + date,
                name,
                aliases,
                person,
                businesses,
                types,
                numbers,
                row.get(5).isEmpty() ? null : row.get(5),
                row.get(6).isEmpty() ? null : row.get(6),
                date);
    }

    /**
     * Adds the names in an "aka" note or bracket: a full name ("Lyn Voss"), "Last, First" ("Croft,
     * Jessica E") or a list of other surnames ("McLagan", "Casey, Asset").
     */
    static void otherNames(String note, String given, String family, List<NameInfo> aliases) {
        String text = AKA.matcher(note.strip()).replaceFirst("").replace(")", "").strip();
        if (text.isEmpty()) {
            return;
        }
        String[] parts = text.split(",");
        boolean surnames = true;
        for (String part : parts) {
            if (part.strip().contains(" ") || part.isBlank()) {
                surnames = false;
            }
        }
        if (surnames) {
            for (String surname : parts) {
                aliases.add(person(given, surname.strip(), NameType.AKA));
            }
        } else if (parts.length == 2) {
            aliases.add(person(parts[1].strip(), parts[0].strip(), NameType.AKA));
        } else {
            aliases.add(plain(text, NameType.AKA));
        }
    }

    private static NameInfo person(String given, String family, NameType type) {
        String g = given == null || given.isBlank() ? null : given.strip();
        return new NameInfo(
                g == null ? family : g + " " + family,
                g,
                family,
                null,
                null,
                type,
                NameStrength.STRONG,
                ScriptType.LATIN);
    }

    private static NameInfo plain(String name, NameType type) {
        return new NameInfo(
                name, null, null, null, null, type, NameStrength.STRONG, ScriptType.LATIN);
    }

    private static SanctionedEntity toEntity(Listed l, StableIds ids) {
        List<Identifier> identifiers = new ArrayList<>();
        for (String number : l.numbers()) {
            Matcher npi = NPI.matcher(number);
            boolean found = false;
            while (npi.find()) {
                found = true;
                identifiers.add(
                        new Identifier(
                                IdentifierType.OTHER,
                                npi.group(1),
                                "US",
                                "National Provider Identifier (NPI)"));
            }
            if (!found || !number.matches("(?:NPI:?\\s*)?\\d{10}(?:\\s*NPI)?")) {
                identifiers.add(
                        new Identifier(
                                IdentifierType.OTHER,
                                number,
                                "US",
                                "Wyoming Medicaid provider number or licence (as listed)"));
            }
        }
        List<Address> addresses = new ArrayList<>();
        if (l.city() != null || l.state() != null) {
            String full =
                    l.city() == null
                            ? l.state()
                            : l.state() == null ? l.city() : l.city() + ", " + l.state();
            addresses.add(new Address(null, l.city(), l.state(), null, "US", full));
        }
        StringBuilder remarks =
                new StringBuilder("Excluded by Wyoming Medicaid from ").append(l.date());
        if (!l.types().isEmpty()) {
            remarks.append("; provider type: ").append(String.join(", ", l.types()));
        }
        if (!l.businesses().isEmpty()) {
            remarks.append("; business: ").append(String.join(", ", l.businesses()));
        }
        return new SanctionedEntity(
                ids.next(l.name().fullName(), String.valueOf(l.date())),
                l.person() ? EntityType.INDIVIDUAL : EntityType.ENTITY,
                ListSource.US_WY_MEDICAID_EXCLUSIONS,
                l.name(),
                l.aliases(),
                addresses,
                identifiers,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                remarks.toString(),
                List.of(
                        new SanctionsProgram(
                                PROGRAM,
                                "Wyoming Medicaid excluded provider",
                                ListSource.US_WY_MEDICAID_EXCLUSIONS)),
                l.date().atStartOfDay(ZoneOffset.UTC).toInstant(),
                Instant.now(),
                Set.of(RiskTopic.DEBARMENT),
                List.of());
    }

    /**
     * Reads the table rows of the PDF.
     *
     * @param pdf the PDF bytes
     * @return per row, the eight cells' text, one row per exclusion date
     * @throws IOException if the PDF cannot be read
     */
    static List<List<String>> rows(byte[] pdf) throws IOException {
        List<List<String>> rows = new ArrayList<>();
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            Glyphs glyphs = new Glyphs();
            glyphs.setSortByPosition(true);
            for (int p = 0; p < doc.getNumberOfPages(); p++) {
                PDPage page = doc.getPage(p);
                Borders borders = new Borders(page);
                borders.processPage(page);
                glyphs.glyphs.clear();
                glyphs.setStartPage(p + 1);
                glyphs.setEndPage(p + 1);
                glyphs.getText(doc);
                rows.addAll(borders.rows(glyphs.glyphs));
            }
        }
        return rows;
    }

    /** One line of text in one column. */
    private record Fragment(int column, float y, String text) {}

    /** Collects every glyph of a page with its position. */
    private static final class Glyphs extends PDFTextStripper {
        final List<TextPosition> glyphs = new ArrayList<>();

        Glyphs() {
            super();
        }

        @Override
        protected void processTextPosition(TextPosition text) {
            glyphs.add(text);
        }
    }

    /** Collects a page's thin filled rectangles: the table's cell borders. */
    private static final class Borders extends PDFGraphicsStreamEngine {
        private final float pageHeight;
        private final TreeSet<Float> rowLines = new TreeSet<>();
        private final TreeSet<Float> columns = new TreeSet<>();
        private final Point2D.Float current = new Point2D.Float();

        Borders(PDPage page) {
            super(page);
            this.pageHeight = page.getCropBox().getHeight() + page.getCropBox().getLowerLeftY();
        }

        @Override
        public void appendRectangle(Point2D p0, Point2D p1, Point2D p2, Point2D p3) {
            double minX = Math.min(Math.min(p0.getX(), p1.getX()), Math.min(p2.getX(), p3.getX()));
            double maxX = Math.max(Math.max(p0.getX(), p1.getX()), Math.max(p2.getX(), p3.getX()));
            double minY = Math.min(Math.min(p0.getY(), p1.getY()), Math.min(p2.getY(), p3.getY()));
            double maxY = Math.max(Math.max(p0.getY(), p1.getY()), Math.max(p2.getY(), p3.getY()));
            double width = maxX - minX;
            double height = maxY - minY;
            if (height < 2.5 && width > 200) {
                rowLines.add((float) (pageHeight - (minY + maxY) / 2));
            } else if (width < 2.5 && height > 5) {
                columns.add((float) ((minX + maxX) / 2));
            }
        }

        /**
         * Places the page's lines of text in columns and rows.
         *
         * @param glyphs the page's glyphs
         * @return the page's rows, each with its eight cells
         */
        List<List<String>> rows(List<TextPosition> glyphs) {
            List<Float> xs = dedupe(columns);
            List<Float> ys = dedupe(rowLines);
            List<List<String>> out = new ArrayList<>();
            if (xs.size() != COLUMNS + 1 || ys.size() < 2) {
                return out;
            }
            float top = ys.get(0);
            float bottom = ys.get(ys.size() - 1);
            List<Fragment> fragments = fragments(glyphs, xs, top, bottom);
            List<Float> anchors = new ArrayList<>();
            for (Fragment f : fragments) {
                if (f.column() == COLUMNS - 1 && DATE.matcher(f.text()).matches()) {
                    anchors.add(f.y());
                }
            }
            List<List<List<String>>> cells = new ArrayList<>();
            for (int i = 0; i < anchors.size(); i++) {
                List<List<String>> row = new ArrayList<>();
                for (int c = 0; c < COLUMNS; c++) {
                    row.add(new ArrayList<>());
                }
                cells.add(row);
            }
            for (Fragment f : fragments) {
                int band = band(ys, f.y());
                int best = -1;
                float distance = Float.MAX_VALUE;
                for (int i = 0; i < anchors.size(); i++) {
                    if (band(ys, anchors.get(i)) != band) {
                        continue;
                    }
                    float d = Math.abs(anchors.get(i) - f.y());
                    if (d < distance) {
                        distance = d;
                        best = i;
                    }
                }
                if (best >= 0) {
                    cells.get(best).get(f.column()).add(f.text());
                }
            }
            for (List<List<String>> row : cells) {
                List<String> joined = new ArrayList<>();
                for (List<String> cell : row) {
                    joined.add(String.join(" ", cell).replaceAll("\\s+", " ").strip());
                }
                out.add(joined);
            }
            return out;
        }

        /** The index of the band between two border lines that holds {@code y}. */
        private static int band(List<Float> ys, float y) {
            for (int i = 0; i + 1 < ys.size(); i++) {
                if (y >= ys.get(i) && y < ys.get(i + 1)) {
                    return i;
                }
            }
            return -1;
        }

        private static List<Fragment> fragments(
                List<TextPosition> glyphs, List<Float> xs, float top, float bottom) {
            List<List<TextPosition>> lines = new ArrayList<>();
            List<Integer> lineColumns = new ArrayList<>();
            List<Float> lineYs = new ArrayList<>();
            for (TextPosition g : glyphs) {
                float y = g.getYDirAdj() - g.getHeightDir() / 2;
                if (y <= top || y >= bottom || g.getUnicode().isBlank()) {
                    continue;
                }
                int column = -1;
                float x = g.getXDirAdj() + g.getWidthDirAdj() / 2;
                for (int c = 0; c + 1 < xs.size(); c++) {
                    if (x >= xs.get(c) && x < xs.get(c + 1)) {
                        column = c;
                    }
                }
                if (column < 0) {
                    continue;
                }
                int found = -1;
                for (int i = 0; i < lines.size(); i++) {
                    if (lineColumns.get(i) == column && Math.abs(lineYs.get(i) - y) < 2f) {
                        found = i;
                        break;
                    }
                }
                if (found < 0) {
                    lines.add(new ArrayList<>());
                    lineColumns.add(column);
                    lineYs.add(y);
                    found = lines.size() - 1;
                }
                lines.get(found).add(g);
            }
            List<Fragment> fragments = new ArrayList<>();
            for (int i = 0; i < lines.size(); i++) {
                List<TextPosition> line = lines.get(i);
                line.sort((a, b) -> Float.compare(a.getXDirAdj(), b.getXDirAdj()));
                StringBuilder sb = new StringBuilder();
                float end = Float.NaN;
                for (TextPosition g : line) {
                    if (!Float.isNaN(end) && g.getXDirAdj() - end > g.getFontSizeInPt() * 0.2f) {
                        sb.append(' ');
                    }
                    sb.append(g.getUnicode());
                    end = g.getXDirAdj() + g.getWidthDirAdj();
                }
                String text = sb.toString().replaceAll("\\s+", " ").strip();
                if (!text.isEmpty()) {
                    fragments.add(new Fragment(lineColumns.get(i), lineYs.get(i), text));
                }
            }
            fragments.sort((a, b) -> Float.compare(a.y(), b.y()));
            return fragments;
        }

        private static List<Float> dedupe(TreeSet<Float> values) {
            List<Float> out = new ArrayList<>();
            for (Float v : values) {
                if (out.isEmpty() || v - out.get(out.size() - 1) > 3f) {
                    out.add(v);
                }
            }
            return out;
        }

        @Override
        public void drawImage(PDImage pdImage) {}

        @Override
        public void clip(int windingRule) {}

        @Override
        public void moveTo(float x, float y) {
            current.setLocation(x, y);
        }

        @Override
        public void lineTo(float x, float y) {
            current.setLocation(x, y);
        }

        @Override
        public void curveTo(float x1, float y1, float x2, float y2, float x3, float y3) {
            current.setLocation(x3, y3);
        }

        @Override
        public Point2D getCurrentPoint() {
            return current;
        }

        @Override
        public void closePath() {}

        @Override
        public void endPath() {}

        @Override
        public void strokePath() {}

        @Override
        public void fillPath(int windingRule) {}

        @Override
        public void fillAndStrokePath(int windingRule) {}

        @Override
        public void shadingFill(COSName shadingName) {}
    }
}
