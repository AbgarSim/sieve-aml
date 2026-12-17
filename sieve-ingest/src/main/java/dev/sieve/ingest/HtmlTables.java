package dev.sieve.ingest;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads tables and text from the plain HTML pages some publishers use for short lists. It does not
 * build a DOM: it finds {@code table}, {@code tr} and {@code td}/{@code th} elements, which is
 * enough for the simple, non-nested tables these pages carry.
 */
public final class HtmlTables {

    private static final Pattern TABLE =
            Pattern.compile("<table\\b.*?</table>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern ROW =
            Pattern.compile("<tr\\b.*?</tr>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern CELL =
            Pattern.compile(
                    "<(td|th)\\b[^>]*>(.*?)</\\1>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern BREAK =
            Pattern.compile("<br\\s*/?>|</p>|</li>|</div>|</h[1-6]>", Pattern.CASE_INSENSITIVE);
    private static final Pattern TAG = Pattern.compile("<[^>]+>");
    private static final Pattern ENTITY = Pattern.compile("&(#x?[0-9a-fA-F]+|[a-zA-Z]+);");

    private HtmlTables() {}

    /**
     * Returns every table of a page, each as its rows, each row as the inner HTML of its cells.
     *
     * @param html the page
     * @return the tables in page order
     */
    public static List<List<List<String>>> tables(String html) {
        List<List<List<String>>> tables = new ArrayList<>();
        Matcher t = TABLE.matcher(html);
        while (t.find()) {
            List<List<String>> rows = new ArrayList<>();
            Matcher r = ROW.matcher(t.group());
            while (r.find()) {
                List<String> cells = new ArrayList<>();
                Matcher c = CELL.matcher(r.group());
                while (c.find()) {
                    cells.add(c.group(2));
                }
                if (!cells.isEmpty()) {
                    rows.add(cells);
                }
            }
            tables.add(rows);
        }
        return tables;
    }

    /**
     * Returns the lines of an HTML fragment: line breaks and the ends of paragraphs, list items and
     * headings start a new line, other tags are dropped, entities are decoded and spaces collapsed.
     * Blank lines are left out.
     *
     * @param html the fragment
     * @return the non-blank lines in order
     */
    public static List<String> lines(String html) {
        String s = BREAK.matcher(html).replaceAll("\n");
        s = decode(TAG.matcher(s).replaceAll(" "));
        List<String> lines = new ArrayList<>();
        for (String line : s.split("\n")) {
            String l =
                    line.replace('\u00a0', ' ')
                            .replace("\u200b", "")
                            .replaceAll("\\s+", " ")
                            .strip();
            if (!l.isEmpty()) {
                lines.add(l);
            }
        }
        return lines;
    }

    /**
     * Returns the text of an HTML fragment on one line.
     *
     * @param html the fragment
     * @return the text, with tags removed, entities decoded and spaces collapsed
     */
    public static String text(String html) {
        return String.join(" ", lines(html));
    }

    private static String decode(String s) {
        Matcher m = ENTITY.matcher(s);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            m.appendReplacement(out, Matcher.quoteReplacement(entity(m.group(1))));
        }
        m.appendTail(out);
        return out.toString();
    }

    private static String entity(String e) {
        try {
            if (e.startsWith("#x") || e.startsWith("#X")) {
                return new String(Character.toChars(Integer.parseInt(e.substring(2), 16)));
            }
            if (e.startsWith("#")) {
                return new String(Character.toChars(Integer.parseInt(e.substring(1))));
            }
        } catch (IllegalArgumentException ex) {
            return "&" + e + ";";
        }
        return switch (e) {
            case "amp" -> "&";
            case "lt" -> "<";
            case "gt" -> ">";
            case "quot" -> "\"";
            case "apos" -> "'";
            case "rsquo" -> "’";
            case "lsquo" -> "‘";
            case "ldquo", "rdquo" -> "\"";
            case "nbsp" -> " ";
            case "ndash" -> "–";
            case "mdash" -> "—";
            default -> "&" + e + ";";
        };
    }
}
