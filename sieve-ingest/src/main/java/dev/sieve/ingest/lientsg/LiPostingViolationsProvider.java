package dev.sieve.ingest.lientsg;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.Relation;
import dev.sieve.core.model.RelationType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.StableIds;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

/**
 * Fetches the list of violations of Liechtenstein's Posting of Workers Act (Entsendegesetz) that
 * the Office of Economic Affairs (Amt für Volkswirtschaft) publishes under Art. 9 of the Act.
 *
 * <p>The list is a one-page PDF exported from Excel: a "Stand:" date, then one row per final
 * decision with the date it became legally binding ("In Rechtskraft"), the business and the natural
 * person responsible for it ("Betrieb/ verantwortliche natürliche Person"), the business address
 * and the provision violated ("Verstoss"). Each cell is drawn at a fixed horizontal position, so
 * the provider places every glyph in the column whose header starts to its left.
 *
 * <p>Each row becomes an organisation for the business, with id {@code li-entsg-} plus a hash of
 * the business, the responsible person and the date, and, when the row names one after "Herr" or
 * "Frau", an individual for the responsible person with the same id followed by {@code -p}, linked
 * to the business. The legally binding date is kept as the listing date and the "Stand:" date as
 * the last update. Records are tagged {@link RiskTopic#REGULATORY}.
 *
 * @see <a
 *     href="https://www.llv.li/serviceportal2/amtsstellen/amt-fuer-volkswirtschaft/wirtschaft/entsendegesetz/uebertretungen.pdf">Übertretungen
 *     (Art. 9 Entsendegesetz)</a>
 */
public final class LiPostingViolationsProvider extends AbstractListProvider {

    /** The PDF of violations on the Liechtenstein national administration's portal. */
    public static final String DEFAULT_URL =
            "https://www.llv.li/serviceportal2/amtsstellen/amt-fuer-volkswirtschaft/wirtschaft/"
                    + "entsendegesetz/uebertretungen.pdf";

    private static final SanctionsProgram PROGRAM =
            new SanctionsProgram(
                    "LI EntsG Art. 9",
                    "Entsendegesetz (Liechtenstein Posting of Workers Act), Art. 9: violations",
                    ListSource.LI_POSTING_VIOLATIONS);

    private static final Pattern DATE = Pattern.compile("^(\\d{2}\\.\\d{2}\\.\\d{4})$");
    private static final Pattern RESPONSIBLE =
            Pattern.compile("^(.*?)[,;]\\s*(Herr|Frau)\\s+(\\S.*)$");
    private static final Pattern STAND =
            Pattern.compile("Stand:\\s*(?:\\p{L}+,\\s*)?(\\d{1,2})\\.\\s*(\\p{L}+)\\s+(\\d{4})");
    private static final Pattern POSTAL =
            Pattern.compile("^(?:([A-Z]{1,2})-\\s*)?(\\d{4,5})\\s+(\\S.*)$");
    private static final DateTimeFormatter DMY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final Map<String, Integer> MONTHS =
            Map.ofEntries(
                    Map.entry("januar", 1),
                    Map.entry("februar", 2),
                    Map.entry("märz", 3),
                    Map.entry("april", 4),
                    Map.entry("mai", 5),
                    Map.entry("juni", 6),
                    Map.entry("juli", 7),
                    Map.entry("august", 8),
                    Map.entry("september", 9),
                    Map.entry("oktober", 10),
                    Map.entry("november", 11),
                    Map.entry("dezember", 12));

    /** Creates a provider that reads the PDF from llv.li. */
    public LiPostingViolationsProvider() {
        super(ListSource.LI_POSTING_VIOLATIONS, URI.create(DEFAULT_URL), "application/pdf");
    }

    /**
     * Creates a provider with a custom source URI and HTTP client (for testing).
     *
     * @param sourceUri the URI to fetch the PDF from
     * @param httpClient the HTTP client to use for requests
     */
    public LiPostingViolationsProvider(URI sourceUri, HttpClient httpClient) {
        super(
                ListSource.LI_POSTING_VIOLATIONS,
                sourceUri,
                "application/pdf",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        List<List<String>> rows;
        try {
            rows = rows(responseBody);
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to read the Entsendegesetz violations PDF: " + e.getMessage(),
                    ListSource.LI_POSTING_VIOLATIONS,
                    e);
        }
        Instant stand = null;
        StableIds ids = new StableIds("li-entsg-");
        List<SanctionedEntity> entities = new ArrayList<>();
        for (List<String> row : rows) {
            if (stand == null) {
                stand = stand(String.join(" ", row));
            }
            if (row.size() < 2 || !DATE.matcher(row.get(0)).matches()) {
                continue;
            }
            Violation v = Violation.parse(row);
            if (v != null) {
                String id = ids.next(v.business(), v.person(), v.date().toString());
                entities.add(business(id, v));
                if (v.person() != null) {
                    entities.add(person(id, v));
                }
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "The Entsendegesetz violations PDF lists no violations",
                    ListSource.LI_POSTING_VIOLATIONS);
        }
        if (stand != null) {
            Instant updated = stand;
            entities.replaceAll(e -> withLastUpdated(e, updated));
        }
        log.info(
                "Parsed Entsendegesetz violations [source={}, count={}]",
                ListSource.LI_POSTING_VIOLATIONS,
                entities.size());
        return entities;
    }

    /**
     * Reads the PDF into rows of cells: glyphs on the same baseline form a row, and the header row
     * ("In Rechtskraft", "Betrieb/ ...", "Adresse", "Verstoss") gives each column's left edge.
     */
    private static List<List<String>> rows(byte[] pdf) throws IOException {
        List<TextPosition> glyphs = new ArrayList<>();
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            PDFTextStripper stripper =
                    new PDFTextStripper() {
                        @Override
                        protected void processTextPosition(TextPosition text) {
                            glyphs.add(text);
                        }
                    };
            stripper.getText(doc);
        }
        TreeMap<Float, List<TextPosition>> lines = new TreeMap<>();
        for (TextPosition g : glyphs) {
            Float key = lines.floorKey(g.getYDirAdj() + 2f);
            if (key == null || g.getYDirAdj() - key > 2f) {
                key = g.getYDirAdj();
            }
            lines.computeIfAbsent(key, k -> new ArrayList<>()).add(g);
        }
        List<Float> edges = null;
        List<List<String>> rows = new ArrayList<>();
        for (List<TextPosition> line : lines.values()) {
            line.sort((a, b) -> Float.compare(a.getXDirAdj(), b.getXDirAdj()));
            String text = join(line, 0, Float.MAX_VALUE);
            if (edges == null && text.contains("Rechtskraft") && text.contains("Adresse")) {
                edges = headerEdges(line);
                continue;
            }
            if (edges == null) {
                rows.add(List.of(text));
                continue;
            }
            List<String> cells = new ArrayList<>();
            for (int i = 0; i < edges.size(); i++) {
                float from = i == 0 ? -Float.MAX_VALUE : edges.get(i);
                float to = i + 1 < edges.size() ? edges.get(i + 1) : Float.MAX_VALUE;
                cells.add(join(line, from, to));
            }
            rows.add(cells);
        }
        return rows;
    }

    private static List<Float> headerEdges(List<TextPosition> header) {
        List<Float> edges = new ArrayList<>();
        edges.add(0f);
        TextPosition previous = null;
        for (TextPosition g : header) {
            boolean gap =
                    previous != null
                            && g.getXDirAdj() - (previous.getXDirAdj() + previous.getWidthDirAdj())
                                    > 3 * Math.max(1f, g.getWidthOfSpace());
            if (gap && !g.getUnicode().isBlank()) {
                edges.add(g.getXDirAdj() - 3f);
            }
            if (!g.getUnicode().isBlank()) {
                previous = g;
            }
        }
        return edges;
    }

    private static String join(List<TextPosition> line, float from, float to) {
        StringBuilder s = new StringBuilder();
        for (TextPosition g : line) {
            if (g.getXDirAdj() >= from && g.getXDirAdj() < to) {
                s.append(g.getUnicode());
            }
        }
        return s.toString().replace('\u00a0', ' ').replaceAll("\\s+", " ").strip();
    }

    private static Instant stand(String text) {
        Matcher m = STAND.matcher(text);
        if (!m.find()) {
            return null;
        }
        Integer month = MONTHS.get(m.group(2).toLowerCase(java.util.Locale.ROOT));
        if (month == null) {
            return null;
        }
        return LocalDate.of(Integer.parseInt(m.group(3)), month, Integer.parseInt(m.group(1)))
                .atStartOfDay(ZoneOffset.UTC)
                .toInstant();
    }

    private static SanctionedEntity business(String id, Violation v) {
        return new SanctionedEntity(
                id,
                EntityType.ORGANIZATION,
                ListSource.LI_POSTING_VIOLATIONS,
                new NameInfo(
                        v.business(),
                        null,
                        null,
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        null),
                List.of(),
                v.address() == null ? List.of() : List.of(v.address()),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                v.remarks(),
                List.of(PROGRAM),
                v.listed(),
                null,
                Set.of(RiskTopic.REGULATORY),
                List.of());
    }

    private static SanctionedEntity person(String id, Violation v) {
        return new SanctionedEntity(
                id + "-p",
                EntityType.INDIVIDUAL,
                ListSource.LI_POSTING_VIOLATIONS,
                new NameInfo(
                        v.person(),
                        null,
                        null,
                        null,
                        v.title(),
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        null),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                "Person responsible for " + v.business() + ". " + v.remarks(),
                List.of(PROGRAM),
                v.listed(),
                null,
                Set.of(RiskTopic.REGULATORY),
                List.of(
                        new Relation(
                                RelationType.LINKED,
                                id,
                                "verantwortliche natürliche Person",
                                null,
                                null,
                                null)));
    }

    private static SanctionedEntity withLastUpdated(SanctionedEntity e, Instant updated) {
        return new SanctionedEntity(
                e.id(),
                e.entityType(),
                e.listSource(),
                e.primaryName(),
                e.aliases(),
                e.addresses(),
                e.identifiers(),
                e.nationalities(),
                e.citizenships(),
                e.datesOfBirth(),
                e.placesOfBirth(),
                e.remarks(),
                e.programs(),
                e.listedDate(),
                updated,
                e.topics(),
                e.relations());
    }

    /**
     * One row of the list.
     *
     * @param date the date the decision became legally binding
     * @param business the business, as written before the responsible person
     * @param title "Herr" or "Frau", or {@code null}
     * @param person the responsible natural person, or {@code null} when the row names none
     * @param address the business address, or {@code null}
     * @param provision the provision violated, or an empty string
     */
    record Violation(
            LocalDate date,
            String business,
            String title,
            String person,
            Address address,
            String provision) {

        /**
         * Reads one row: date, business and person, address, provision.
         *
         * @param cells the row's cells
         * @return the violation, or {@code null} when the row has no usable date or business
         */
        static Violation parse(List<String> cells) {
            LocalDate date;
            try {
                date = LocalDate.parse(cells.get(0), DMY);
            } catch (DateTimeParseException e) {
                return null;
            }
            String who = cells.get(1);
            String business = who;
            String title = null;
            String person = null;
            Matcher r = RESPONSIBLE.matcher(who);
            if (r.matches()) {
                business = r.group(1);
                title = r.group(2);
                person = r.group(3).strip();
            }
            business = business.replaceAll("(,\\s*)+,", ",").replaceAll("[,;\\s]+$", "").strip();
            if (business.isEmpty()) {
                return null;
            }
            String address = cells.size() > 2 ? cells.get(2) : "";
            String provision = cells.size() > 3 ? cells.get(3) : "";
            return new Violation(date, business, title, person, address(address), provision);
        }

        static Address address(String text) {
            if (text.isBlank()) {
                return null;
            }
            int comma = text.lastIndexOf(',');
            String street = comma < 0 ? null : text.substring(0, comma).strip();
            String rest = comma < 0 ? text : text.substring(comma + 1).strip();
            Matcher m = POSTAL.matcher(rest);
            if (!m.matches()) {
                return new Address(null, null, null, null, null, text);
            }
            String country = m.group(1) == null ? "LI" : m.group(1);
            if ("D".equals(country)) {
                country = "DE";
            }
            return new Address(street, m.group(3), null, m.group(2), country, text);
        }

        Instant listed() {
            return date.atStartOfDay(ZoneOffset.UTC).toInstant();
        }

        String remarks() {
            String s = "Violation of the Entsendegesetz";
            if (!provision.isBlank()) {
                s += " (" + provision + ")";
            }
            return s + ", legally binding since " + date.format(DMY);
        }
    }
}
