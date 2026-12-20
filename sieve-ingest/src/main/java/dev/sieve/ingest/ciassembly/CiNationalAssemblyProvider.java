package dev.sieve.ingest.ciassembly;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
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
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

/**
 * Fetches the deputies of the National Assembly of Côte d'Ivoire from the Assembly's list of
 * deputies (a PDF), as politically exposed persons.
 *
 * <p>The PDF is a table with, per row, the region (printed vertically, not read), the constituency
 * number and its communes and sub-prefectures, the deputy's group or party, family name ({@code
 * NOM}), given names ({@code PRENOMS}), date and place of birth; a constituency with several seats
 * has one row per deputy, and a constituency cut by a page break continues on the next page. The
 * PDF on 20 December 2026 held 255 deputies. Columns are found by their position on the page, and
 * each row starts at a date of birth. The two name columns are not used consistently (some rows put
 * the given name under {@code NOM}), so the name is kept whole, as {@code NOM PRENOMS}. Dates of
 * birth are kept as printed; many are 1 January, which may stand for a year of birth only. The PDF
 * gives no ids, so ids are {@code ci-an-} plus a hash of the name and date of birth. Tagged {@link
 * RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://www.assnat.ci/">Assemblée nationale de Côte d'Ivoire</a>
 */
public final class CiNationalAssemblyProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.assnat.ci/liste_des_depute_anci.pdf";
    private static final Pattern DATE = Pattern.compile("(\\d{2})/(\\d{2})/(\\d{4})");
    private static final Pattern NUMBER = Pattern.compile("\\d{3}");
    private static final float NUMBER_FROM = 130f;
    private static final float CONSTITUENCY_FROM = 160f;
    private static final float PARTY_FROM = 360f;
    private static final float FAMILY_FROM = 440f;
    private static final float GIVEN_FROM = 545f;
    private static final float DATE_FROM = 655f;
    private static final float DATE_TO = 700f;
    private static final float PLACE_FROM = 720f;

    /** Creates a provider that reads the Assembly's list of deputies. */
    public CiNationalAssemblyProvider() {
        super(ListSource.CI_NATIONAL_ASSEMBLY, URI.create(DEFAULT_URL), "application/pdf");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the PDF
     * @param httpClient the HTTP client to use
     */
    public CiNationalAssemblyProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.CI_NATIONAL_ASSEMBLY,
                uri,
                "application/pdf",
                httpClient,
                Duration.ofSeconds(90));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        try {
            return parse(body);
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to read the Côte d'Ivoire National Assembly PDF: " + e.getMessage(),
                    ListSource.CI_NATIONAL_ASSEMBLY,
                    e);
        }
    }

    /**
     * Builds the entities from the PDF.
     *
     * @param pdf the PDF bytes
     * @return one entity per deputy
     * @throws IOException if the PDF cannot be read
     */
    static List<SanctionedEntity> parse(byte[] pdf) throws IOException {
        StableIds ids = new StableIds("ci-an-");
        List<SanctionedEntity> entities = new ArrayList<>();
        String number = null;
        String constituency = null;
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            Glyphs glyphs = new Glyphs();
            glyphs.setSortByPosition(true);
            for (int p = 0; p < doc.getNumberOfPages(); p++) {
                glyphs.glyphs.clear();
                glyphs.setStartPage(p + 1);
                glyphs.setEndPage(p + 1);
                glyphs.getText(doc);
                List<Word> words = words(glyphs.glyphs);
                List<Word> dates = new ArrayList<>();
                List<Word> numbers = new ArrayList<>();
                for (Word w : words) {
                    if (w.x >= DATE_FROM && w.x < DATE_TO && DATE.matcher(w.text).matches()) {
                        dates.add(w);
                    } else if (w.x >= NUMBER_FROM
                            && w.x < CONSTITUENCY_FROM
                            && NUMBER.matcher(w.text).matches()) {
                        numbers.add(w);
                    }
                }
                for (int i = 0; i < dates.size(); i++) {
                    Word date = dates.get(i);
                    for (int n = 0; n < numbers.size(); n++) {
                        Word num = numbers.get(n);
                        if (num.y > date.y + 3f) {
                            break;
                        }
                        if (!num.text.equals(number) || constituency == null) {
                            float until =
                                    n + 1 < numbers.size()
                                            ? numbers.get(n + 1).y - 3f
                                            : Float.MAX_VALUE;
                            constituency =
                                    join(words, CONSTITUENCY_FROM, PARTY_FROM, num.y - 3f, until);
                        }
                        number = num.text;
                    }
                    float next = i + 1 < dates.size() ? dates.get(i + 1).y - 3f : Float.MAX_VALUE;
                    float from = date.y - 3f;
                    float to = Math.min(next, date.y + 40f);
                    String name =
                            (join(words, FAMILY_FROM, GIVEN_FROM, from, to)
                                            + " "
                                            + join(words, GIVEN_FROM, DATE_FROM, from, to))
                                    .strip();
                    if (name.isEmpty()) {
                        continue;
                    }
                    String party = join(words, PARTY_FROM, FAMILY_FROM, from, date.y + 5f);
                    String place = join(words, PLACE_FROM, Float.MAX_VALUE, from, to);
                    entities.add(
                            entity(ids, name, date(date.text), place, party, number, constituency));
                }
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Côte d'Ivoire National Assembly PDF listed no deputies; the file changed",
                    ListSource.CI_NATIONAL_ASSEMBLY);
        }
        return entities;
    }

    private static SanctionedEntity entity(
            StableIds ids,
            String name,
            LocalDate born,
            String place,
            String party,
            String number,
            String constituency) {
        StringBuilder role = new StringBuilder("Member of the National Assembly of Côte d'Ivoire");
        if (number != null) {
            role.append("; constituency ").append(number);
            if (constituency != null && !constituency.isEmpty()) {
                role.append(": ").append(constituency);
            }
        }
        if (!party.isEmpty()) {
            role.append("; group or party: ").append(party);
        }
        return new SanctionedEntity(
                ids.next(name, born == null ? "" : born.toString()),
                EntityType.INDIVIDUAL,
                ListSource.CI_NATIONAL_ASSEMBLY,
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
                List.of("CI"),
                List.of(),
                born == null ? List.of() : List.of(born),
                place.isEmpty() ? List.of() : List.of(place),
                role.toString(),
                List.of(
                        new SanctionsProgram(
                                "CI-NATIONAL-ASSEMBLY",
                                "Member of the National Assembly of Côte d'Ivoire",
                                ListSource.CI_NATIONAL_ASSEMBLY)),
                null,
                Instant.now(),
                Set.of(RiskTopic.PEP),
                List.of());
    }

    private static LocalDate date(String s) {
        Matcher m = DATE.matcher(s);
        if (!m.matches()) {
            return null;
        }
        try {
            return LocalDate.of(
                    Integer.parseInt(m.group(3)),
                    Integer.parseInt(m.group(2)),
                    Integer.parseInt(m.group(1)));
        } catch (DateTimeException e) {
            return null;
        }
    }

    /** Joins the words inside a column and a band of lines, top to bottom and left to right. */
    private static String join(List<Word> words, float left, float right, float top, float bottom) {
        StringBuilder sb = new StringBuilder();
        for (Word w : words) {
            if (w.x < left || w.x >= right || w.y < top || w.y >= bottom) {
                continue;
            }
            if (!sb.isEmpty() && sb.charAt(sb.length() - 1) != '-') {
                sb.append(' ');
            }
            sb.append(w.text);
        }
        return sb.toString().strip();
    }

    /** Groups a page's upright glyphs into words, sorted by line and then from left to right. */
    private static List<Word> words(List<TextPosition> glyphs) {
        List<TextPosition> upright = new ArrayList<>();
        for (TextPosition g : glyphs) {
            if (g.getDir() == 0f) {
                upright.add(g);
            }
        }
        upright.sort(Comparator.comparingDouble(TextPosition::getYDirAdj));
        List<List<TextPosition>> lines = new ArrayList<>();
        List<TextPosition> line = null;
        float lineY = Float.NaN;
        for (TextPosition g : upright) {
            if (line == null || g.getYDirAdj() - lineY > 2f) {
                line = new ArrayList<>();
                lines.add(line);
                lineY = g.getYDirAdj();
            }
            line.add(g);
        }
        List<Word> words = new ArrayList<>();
        for (List<TextPosition> l : lines) {
            l.sort(Comparator.comparingDouble(TextPosition::getXDirAdj));
            StringBuilder text = new StringBuilder();
            float x = 0f;
            float y = 0f;
            float end = 0f;
            for (TextPosition g : l) {
                String u = g.getUnicode();
                boolean space = u == null || u.isBlank();
                boolean gap = !text.isEmpty() && g.getXDirAdj() - end > 1.5f;
                if ((space || gap) && !text.isEmpty()) {
                    words.add(new Word(x, y, text.toString()));
                    text.setLength(0);
                }
                if (space) {
                    continue;
                }
                if (text.isEmpty()) {
                    x = g.getXDirAdj();
                    y = g.getYDirAdj();
                }
                text.append(u);
                end = g.getXDirAdj() + g.getWidthDirAdj();
            }
            if (!text.isEmpty()) {
                words.add(new Word(x, y, text.toString()));
            }
        }
        words.sort(
                Comparator.comparingDouble((Word w) -> Math.round(w.y))
                        .thenComparingDouble(w -> w.x));
        return words;
    }

    private record Word(float x, float y, String text) {}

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
}
