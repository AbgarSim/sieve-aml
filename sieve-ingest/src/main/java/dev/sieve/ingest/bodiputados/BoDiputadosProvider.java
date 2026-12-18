package dev.sieve.ingest.bodiputados;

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
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the members of Bolivia's Chamber of Deputies from the Chamber's deputies page, as
 * politically exposed persons.
 *
 * <p>The page carries one table (a Ninja Tables table, paged in the browser only) with a row for
 * every deputy of the 2025-2030 term, titular deputies and their alternates (suplentes) alike; the
 * table does not say which is which, so every row is read as a deputy or alternate. Columns are
 * found by their header keys. Only the name, department, party, seat type, single-member district
 * and board office are read; the email and photo columns are not. Names are kept as written, given
 * names first. Ids are {@code bo-dip-} plus the page's post slug. Tagged {@link RiskTopic#PEP}, so
 * the public site does not publish these records.
 *
 * @see <a href="https://diputados.gob.bo/">Cámara de Diputados de Bolivia</a>
 */
public final class BoDiputadosProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://diputados.gob.bo/diputados/";
    private static final Pattern HEADER = Pattern.compile("<th\\b[^>]*\\bninja_clmn_nm_(\\w+)");
    private static final Pattern ROW =
            Pattern.compile("<tr data-row_id=\"\\d+\"[^>]*>(.*?)</tr>", Pattern.DOTALL);
    private static final Pattern CELL = Pattern.compile("<td\\b[^>]*>(.*?)</td>", Pattern.DOTALL);
    private static final Pattern PERMALINK = Pattern.compile("/diputados/([\\w-]+)/");
    private static final Pattern NUMERIC_ENTITY = Pattern.compile("&#(x?)([0-9a-fA-F]+);");

    /** Creates a provider that reads the Chamber's deputies page. */
    public BoDiputadosProvider() {
        super(ListSource.BO_DIPUTADOS, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the deputies page
     * @param httpClient the HTTP client to use
     */
    public BoDiputadosProvider(URI uri, HttpClient httpClient) {
        super(ListSource.BO_DIPUTADOS, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the deputies page.
     *
     * @param html the page, decoded as UTF-8
     * @return one entity per deputy or alternate
     * @throws ListIngestionException if the page has no deputies table or no rows
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        Map<String, Integer> columns = new HashMap<>();
        Matcher h = HEADER.matcher(html);
        for (int i = 0; h.find(); i++) {
            columns.putIfAbsent(h.group(1), i);
        }
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher r = ROW.matcher(html);
        while (columns.containsKey("nombre") && r.find()) {
            List<String> cells = new ArrayList<>();
            Matcher c = CELL.matcher(r.group(1));
            while (c.find()) {
                cells.add(c.group(1));
            }
            String slug = clean(cell(cells, columns, "postname"));
            if (slug.isEmpty()) {
                Matcher p = PERMALINK.matcher(cell(cells, columns, "posttitle"));
                slug = p.find() ? p.group(1) : "";
            }
            String name = name(cells, columns);
            if (slug.isEmpty() || name.isEmpty() || !seen.add(slug)) {
                continue;
            }
            entities.add(entity(slug, name, remarks(cells, columns)));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Deputies page had no deputies table rows; the page changed",
                    ListSource.BO_DIPUTADOS);
        }
        return entities;
    }

    /** The display name, or the post title when the display name is all capitals and it is not. */
    private static String name(List<String> cells, Map<String, Integer> columns) {
        String shown = clean(cell(cells, columns, "nombre"));
        String title = clean(cell(cells, columns, "posttitle"));
        boolean shownCaps = shown.equals(shown.toUpperCase(Locale.ROOT));
        boolean titleCaps = title.equals(title.toUpperCase(Locale.ROOT));
        return shown.isEmpty() || (shownCaps && !titleCaps) ? title : shown;
    }

    private static String remarks(List<String> cells, Map<String, Integer> columns) {
        StringBuilder role =
                new StringBuilder("Deputy or alternate deputy, Chamber of Deputies of Bolivia");
        String office = clean(cell(cells, columns, "cargo_diputado"));
        if (!office.isEmpty()) {
            role.append("; board: ").append(office);
        }
        String party = clean(cell(cells, columns, "bancada"));
        if (!party.isEmpty()) {
            role.append("; party: ").append(party);
        }
        List<String> seat = new ArrayList<>();
        for (String key : List.of("brigada", "diputacion", "circunscripcion")) {
            String value = clean(cell(cells, columns, key));
            if (!value.isEmpty()) {
                seat.add(value);
            }
        }
        if (!seat.isEmpty()) {
            role.append("; constituency: ").append(String.join(", ", seat));
        }
        return role.toString();
    }

    private static SanctionedEntity entity(String slug, String name, String remarks) {
        return new SanctionedEntity(
                "bo-dip-" + slug,
                EntityType.INDIVIDUAL,
                ListSource.BO_DIPUTADOS,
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
                List.of("BO"),
                List.of(),
                List.of(),
                List.of(),
                remarks,
                List.of(
                        new SanctionsProgram(
                                "BO-DIPUTADOS",
                                "Member of the Chamber of Deputies of Bolivia",
                                ListSource.BO_DIPUTADOS)),
                null,
                Instant.now(),
                Set.of(RiskTopic.PEP),
                List.of());
    }

    private static String cell(List<String> cells, Map<String, Integer> columns, String key) {
        Integer i = columns.get(key);
        return i == null || i >= cells.size() ? "" : cells.get(i);
    }

    private static String clean(String s) {
        Matcher m = NUMERIC_ENTITY.matcher(s.replaceAll("<[^>]*>", " "));
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            int cp = Integer.parseInt(m.group(2), m.group(1).isEmpty() ? 10 : 16);
            m.appendReplacement(out, Matcher.quoteReplacement(Character.toString(cp)));
        }
        m.appendTail(out);
        return out.toString()
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace('\u00a0', ' ')
                .replaceAll("\\s+", " ")
                .strip();
    }
}
