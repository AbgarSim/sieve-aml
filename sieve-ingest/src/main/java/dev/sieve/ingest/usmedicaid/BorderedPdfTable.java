package dev.sieve.ingest.usmedicaid;

import java.awt.geom.Point2D;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.PDFGraphicsStreamEngine;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

/**
 * Reads a spreadsheet printed to PDF with a border around every cell, as the state Medicaid
 * exclusion lists exported from Excel are: the thin vertical rectangles drawn on a page are the
 * column borders, the thin horizontal ones the row borders, and each line of text goes into the
 * cell whose borders hold it. A cell's wrapped lines are joined with spaces.
 */
final class BorderedPdfTable {

    private BorderedPdfTable() {}

    /**
     * Reads the rows of every page whose borders make the given number of columns.
     *
     * @param pdf the PDF bytes
     * @param columns the number of columns of the table
     * @return per row, its cells' text (empty for an empty cell); rows with no text are left out,
     *     header rows are kept
     * @throws IOException if the PDF cannot be read
     */
    static List<List<String>> rows(byte[] pdf, int columns) throws IOException {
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
                rows.addAll(borders.rows(glyphs.glyphs, columns));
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

    /** Collects a page's thin rectangles: the table's cell borders. */
    private static final class Borders extends PDFGraphicsStreamEngine {
        private final float top;
        private final float left;
        private final TreeSet<Float> rowLines = new TreeSet<>();
        private final TreeSet<Float> columnLines = new TreeSet<>();
        private final Point2D.Float current = new Point2D.Float();

        Borders(PDPage page) {
            super(page);
            PDRectangle crop = page.getCropBox();
            // Text positions are measured from the crop box's top left corner.
            this.top = crop.getUpperRightY();
            this.left = crop.getLowerLeftX();
        }

        @Override
        public void appendRectangle(Point2D p0, Point2D p1, Point2D p2, Point2D p3) {
            double minX = Math.min(Math.min(p0.getX(), p1.getX()), Math.min(p2.getX(), p3.getX()));
            double maxX = Math.max(Math.max(p0.getX(), p1.getX()), Math.max(p2.getX(), p3.getX()));
            double minY = Math.min(Math.min(p0.getY(), p1.getY()), Math.min(p2.getY(), p3.getY()));
            double maxY = Math.max(Math.max(p0.getY(), p1.getY()), Math.max(p2.getY(), p3.getY()));
            double width = maxX - minX;
            double height = maxY - minY;
            if (height < 2.5 && width > 20) {
                rowLines.add((float) (top - (minY + maxY) / 2));
            } else if (width < 2.5 && height > 5) {
                columnLines.add((float) ((minX + maxX) / 2 - left));
            }
        }

        List<List<String>> rows(List<TextPosition> glyphs, int columns) {
            List<Float> xs = dedupe(columnLines, 3f);
            List<Float> ys = dedupe(rowLines, 1.5f);
            List<List<String>> out = new ArrayList<>();
            if (xs.size() != columns + 1 || ys.size() < 2) {
                return out;
            }
            List<List<List<String>>> bands = new ArrayList<>();
            for (int i = 0; i + 1 < ys.size(); i++) {
                List<List<String>> row = new ArrayList<>();
                for (int c = 0; c < columns; c++) {
                    row.add(new ArrayList<>());
                }
                bands.add(row);
            }
            for (Fragment f : fragments(glyphs, xs)) {
                int band = band(ys, f.y());
                if (band >= 0) {
                    bands.get(band).get(f.column()).add(f.text());
                }
            }
            for (List<List<String>> row : bands) {
                List<String> joined = new ArrayList<>();
                boolean any = false;
                for (List<String> cell : row) {
                    String text = String.join(" ", cell).replaceAll("\\s+", " ").strip();
                    any |= !text.isEmpty();
                    joined.add(text);
                }
                if (any) {
                    out.add(joined);
                }
            }
            return out;
        }

        /** The index of the band between two border lines that holds {@code y}, or -1. */
        private static int band(List<Float> ys, float y) {
            for (int i = 0; i + 1 < ys.size(); i++) {
                if (y >= ys.get(i) && y < ys.get(i + 1)) {
                    return i;
                }
            }
            return -1;
        }

        private static List<Fragment> fragments(List<TextPosition> glyphs, List<Float> xs) {
            List<List<TextPosition>> lines = new ArrayList<>();
            List<Integer> lineColumns = new ArrayList<>();
            List<Float> lineYs = new ArrayList<>();
            for (TextPosition g : glyphs) {
                if (g.getUnicode().isBlank()) {
                    continue;
                }
                float y = g.getYDirAdj() - g.getHeightDir() / 2;
                float x = g.getXDirAdj() + g.getWidthDirAdj() / 2;
                int column = -1;
                for (int c = 0; c + 1 < xs.size(); c++) {
                    if (x >= xs.get(c) && x < xs.get(c + 1)) {
                        column = c;
                    }
                }
                if (column < 0) {
                    continue;
                }
                int found = -1;
                for (int i = lines.size() - 1; i >= 0; i--) {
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

        private static List<Float> dedupe(TreeSet<Float> values, float gap) {
            List<Float> out = new ArrayList<>();
            for (Float v : values) {
                if (out.isEmpty() || v - out.get(out.size() - 1) > gap) {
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
