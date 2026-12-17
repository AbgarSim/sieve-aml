package dev.sieve.ingest.jp;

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
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.StableIds;
import java.awt.geom.Point2D;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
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
 * Fetches the End User List of Japan's Ministry of Economy, Trade and Industry (METI).
 *
 * <p>The End User List names foreign companies and organisations of concern for the development of
 * weapons of mass destruction or conventional weapons. Japanese exporters must apply for a licence
 * before exporting to them when catch-all controls could apply. METI publishes the list as a PDF
 * linked as "リスト本体" (the list itself) from its export control amendments page; the provider reads
 * the page, follows the newest such link and reads the PDF.
 *
 * <p>The PDF is a table exported from Excel. Its cell borders are thin filled rectangles, so the
 * provider collects them with a graphics engine, cuts each page into rows and columns at the
 * borders, and places every glyph in its cell. Columns: number, country or region (Japanese and
 * English), company or organisation, also known as (one "・" per alias, long aliases wrap), type of
 * WMD concern (B, C, M, N) and conventional weapons (CW). Each numbered row becomes one
 * organisation with id {@code jp-meti-eul-} plus a hash of the name, tagged {@link
 * RiskTopic#EXPORT_CONTROL}.
 *
 * @see <a href="https://www.meti.go.jp/policy/anpo/law09-2.html">METI export control amendments</a>
 */
public final class JpMetiEndUserListProvider extends AbstractListProvider {

    /** The METI page that links the current list. */
    public static final String DEFAULT_URL = "https://www.meti.go.jp/policy/anpo/law09-2.html";

    private static final SanctionsProgram PROGRAM =
            new SanctionsProgram(
                    "JP METI EUL",
                    "METI End User List (catch-all export controls)",
                    ListSource.JP_METI_EUL);

    private static final Pattern LIST_LINK =
            Pattern.compile("<a[^>]+href=\"([^\"]+\\.pdf)\"[^>]*>\\s*リスト本体");
    private static final Pattern LATIN = Pattern.compile("[A-Za-z]");
    private static final Pattern NUMBER = Pattern.compile("\\d+");
    private static final Map<Character, String> CONCERNS =
            Map.of('B', "biological", 'C', "chemical", 'M', "missile", 'N', "nuclear");

    /** Creates a provider that reads the METI page. */
    public JpMetiEndUserListProvider() {
        super(ListSource.JP_METI_EUL, URI.create(DEFAULT_URL), "*/*");
    }

    /**
     * Creates a provider with a custom page URI and HTTP client (for testing).
     *
     * @param pageUri the page that links the list
     * @param httpClient the HTTP client to use for requests
     */
    public JpMetiEndUserListProvider(URI pageUri, HttpClient httpClient) {
        super(ListSource.JP_METI_EUL, pageUri, "*/*", httpClient, Duration.ofSeconds(120));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        HttpResponse<String> page =
                client.send(
                        HttpRequest.newBuilder(sourceUri())
                                .timeout(Duration.ofSeconds(60))
                                .header("Accept", "text/html")
                                .header("User-Agent", "sieve-aml/1.0")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (page.statusCode() != 200) {
            throw new IOException("METI page answered HTTP " + page.statusCode());
        }
        URI list = listLink(page.body(), sourceUri());
        if (list == null) {
            throw new IOException("No End User List link on the METI page");
        }
        log.info("METI End User List [uri={}]", list);
        return builder.uri(list).GET().build();
    }

    /**
     * Finds the newest list PDF on the METI page: the first link labelled "リスト本体".
     *
     * @param html the page
     * @param base the page address, to resolve a relative link
     * @return the PDF address, or {@code null} when there is none
     */
    static URI listLink(String html, URI base) {
        Matcher m = LIST_LINK.matcher(html);
        return m.find() ? base.resolve(m.group(1).replace("&amp;", "&")) : null;
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        try {
            List<SanctionedEntity> entities = parsePdf(responseBody);
            if (entities.isEmpty()) {
                throw new ListIngestionException(
                        "No numbered rows in the End User List PDF", ListSource.JP_METI_EUL);
            }
            return entities;
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to read the End User List PDF: " + e.getMessage(),
                    ListSource.JP_METI_EUL,
                    e);
        }
    }

    /**
     * Reads the list PDF.
     *
     * @param pdf the PDF bytes
     * @return one organisation per numbered row
     * @throws IOException if the PDF cannot be read
     */
    static List<SanctionedEntity> parsePdf(byte[] pdf) throws IOException {
        List<List<List<String>>> rows = new ArrayList<>();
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
                rows.addAll(borders.cut(glyphs.glyphs));
            }
        }
        StableIds ids = new StableIds("jp-meti-eul-");
        Instant now = Instant.now();
        List<SanctionedEntity> entities = new ArrayList<>();
        List<List<String>> pending = null;
        for (List<List<String>> row : rows) {
            if (row.size() < 4) {
                continue;
            }
            String number = String.join("", row.get(0)).strip();
            if (NUMBER.matcher(number).matches()) {
                if (pending != null) {
                    add(entities, pending, ids, now);
                }
                pending = new ArrayList<>();
                for (List<String> cell : row) {
                    pending.add(new ArrayList<>(cell));
                }
            } else if (pending != null && number.isEmpty()) {
                // A row cut by a page break continues the row above it.
                for (int i = 1; i < row.size() && i < pending.size(); i++) {
                    pending.get(i).addAll(row.get(i));
                }
            }
        }
        if (pending != null) {
            add(entities, pending, ids, now);
        }
        return entities;
    }

    private static void add(
            List<SanctionedEntity> entities, List<List<String>> row, StableIds ids, Instant now) {
        String name = String.join(" ", row.get(2)).replaceAll("\\s+", " ").strip();
        if (name.isEmpty()) {
            return;
        }
        List<String> countryLines = new ArrayList<>();
        for (String line : row.get(1)) {
            if (LATIN.matcher(line).find()) {
                countryLines.add(line.strip());
            }
        }
        String country = String.join(" ", countryLines);
        List<String> aliases = new ArrayList<>();
        for (String line : row.get(3)) {
            String l = line.strip();
            if (l.startsWith("・")) {
                aliases.add(l.substring(1).strip());
            } else if (!l.isEmpty() && !aliases.isEmpty()) {
                aliases.set(aliases.size() - 1, aliases.get(aliases.size() - 1) + " " + l);
            } else if (!l.isEmpty()) {
                aliases.add(l);
            }
        }
        List<NameInfo> aliasNames = new ArrayList<>();
        for (String alias : aliases) {
            if (!alias.isEmpty() && !alias.equalsIgnoreCase(name)) {
                aliasNames.add(
                        new NameInfo(alias, null, null, null, null, NameType.AKA, null, null));
            }
        }
        List<String> concerns = new ArrayList<>();
        // Some rows write the letters full-width ("Ｎ").
        String type =
                row.size() > 4
                        ? Normalizer.normalize(String.join("", row.get(4)), Normalizer.Form.NFKC)
                        : "";
        for (char c : new TreeSet<>(lettersOf(type))) {
            concerns.add(CONCERNS.get(c));
        }
        if (row.size() > 5 && String.join("", row.get(5)).contains("CW")) {
            concerns.add("conventional weapons");
        }
        String remarks =
                concerns.isEmpty() ? null : "Concern: " + String.join(", ", concerns) + ".";
        entities.add(
                new SanctionedEntity(
                        ids.next(name),
                        EntityType.ORGANIZATION,
                        ListSource.JP_METI_EUL,
                        new NameInfo(
                                name,
                                null,
                                null,
                                null,
                                null,
                                NameType.PRIMARY,
                                NameStrength.STRONG,
                                null),
                        aliasNames,
                        country.isEmpty()
                                ? List.of()
                                : List.of(new Address(null, null, null, null, country, country)),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        remarks,
                        List.of(PROGRAM),
                        null,
                        now,
                        Set.of(RiskTopic.EXPORT_CONTROL),
                        List.of()));
    }

    private static List<Character> lettersOf(String type) {
        List<Character> letters = new ArrayList<>();
        for (char c : type.toCharArray()) {
            if (CONCERNS.containsKey(c)) {
                letters.add(c);
            }
        }
        return letters;
    }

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
        private final TreeSet<Float> rowsTop = new TreeSet<>();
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
            if (height < 2 && width > 200) {
                rowsTop.add(round(pageHeight - maxY));
            } else if (width < 2 && height > 5) {
                columns.add(round(minX));
            }
        }

        private static float round(double v) {
            return Math.round(v * 2) / 2f;
        }

        /**
         * Places glyphs in the cells between borders.
         *
         * @param glyphs the page's glyphs
         * @return per row, per column, the cell's lines of text
         */
        List<List<List<String>>> cut(List<TextPosition> glyphs) {
            List<Float> ys = dedupe(rowsTop);
            List<Float> xs = dedupe(columns);
            List<List<List<String>>> rows = new ArrayList<>();
            if (ys.size() < 2 || xs.size() < 2) {
                return rows;
            }
            for (int r = 0; r + 1 < ys.size(); r++) {
                float top = ys.get(r);
                float bottom = ys.get(r + 1);
                List<List<String>> cells = new ArrayList<>();
                for (int c = 0; c + 1 < xs.size(); c++) {
                    float left = xs.get(c);
                    float right = xs.get(c + 1);
                    TreeMap<Integer, List<TextPosition>> lines = new TreeMap<>();
                    for (TextPosition g : glyphs) {
                        float y = g.getYDirAdj() - g.getHeightDir() / 2;
                        float x = g.getXDirAdj();
                        if (y > top && y < bottom && x >= left && x < right) {
                            lines.computeIfAbsent(
                                            Math.round(g.getYDirAdj()), k -> new ArrayList<>())
                                    .add(g);
                        }
                    }
                    cells.add(join(lines));
                }
                rows.add(cells);
            }
            return rows;
        }

        private static List<String> join(TreeMap<Integer, List<TextPosition>> lines) {
            List<String> out = new ArrayList<>();
            List<TextPosition> merged = null;
            int lastKey = Integer.MIN_VALUE;
            List<List<TextPosition>> grouped = new ArrayList<>();
            for (Map.Entry<Integer, List<TextPosition>> e : lines.entrySet()) {
                if (merged != null && e.getKey() - lastKey <= 1) {
                    merged.addAll(e.getValue());
                } else {
                    merged = new ArrayList<>(e.getValue());
                    grouped.add(merged);
                }
                lastKey = e.getKey();
            }
            for (List<TextPosition> line : grouped) {
                line.sort((a, b) -> Float.compare(a.getXDirAdj(), b.getXDirAdj()));
                StringBuilder sb = new StringBuilder();
                float end = Float.NaN;
                for (TextPosition g : line) {
                    if (!Float.isNaN(end) && g.getXDirAdj() - end > g.getFontSizeInPt() * 0.25f) {
                        sb.append(' ');
                    }
                    sb.append(g.getUnicode());
                    end = g.getXDirAdj() + g.getWidthDirAdj();
                }
                String s = sb.toString().replaceAll("\\s+", " ").strip();
                if (!s.isEmpty()) {
                    out.add(s);
                }
            }
            return out;
        }

        private static List<Float> dedupe(TreeSet<Float> values) {
            List<Float> out = new ArrayList<>();
            for (Float v : values) {
                if (out.isEmpty() || v - out.get(out.size() - 1) > 1.5f) {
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
