package dev.sieve.ingest.debfv;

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
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the organisations Germany's Federal Ministry of the Interior has banned in the field of
 * foreign-related extremism, as listed by the Federal Office for the Protection of the Constitution
 * (Bundesamt für Verfassungsschutz, BfV).
 *
 * <p>The BfV page holds one table with a row per ban: the organisation's names (each in German
 * quotation marks, abbreviations in brackets after them, renamings and sub-organisations in the
 * same cell), the banned symbols (pictures, not read) and the date the ban took effect with an
 * extract of its grounds. The first quoted name becomes the primary name; further quoted names and
 * the abbreviations become aliases. The ban date is read from "Vollzug des Verbots" or, for a ban
 * on symbols only, "Inkrafttreten des Kennzeichenverbots". Ids are {@code de-bfv-} plus a hash of
 * the primary name. Typed as organisations and tagged {@link RiskTopic#SANCTION}.
 *
 * @see <a
 *     href="https://www.verfassungsschutz.de/DE/themen/auslandsbezogener-extremismus-terrorismus/verbotene-organisationen/verbotene-organisationen_artikel.html">BfV:
 *     Verbotene Organisationen „Auslandsbezogener Extremismus“</a>
 */
public final class DeBfvBannedOrganisationsProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.verfassungsschutz.de/DE/themen/auslandsbezogener-extremismus-terrorismus/"
                    + "verbotene-organisationen/verbotene-organisationen_artikel.html";
    private static final Pattern TABLE =
            Pattern.compile("<table>.*?<tbody>(.*?)</tbody>", Pattern.DOTALL);
    private static final Pattern ROW = Pattern.compile("<tr[^>]*>(.*?)</tr>", Pattern.DOTALL);
    private static final Pattern CELL = Pattern.compile("<td[^>]*>(.*?)</td>", Pattern.DOTALL);
    private static final Pattern QUOTED = Pattern.compile("„([^“]+)“(?:\\s*\\(([^)]+)\\))?");
    private static final Pattern BAN_DATE =
            Pattern.compile(
                    "(Vollzug des Verbots|Inkrafttreten des Kennzeichenverbots):\\s*(\\d{1,2})\\."
                            + "\\s*([A-Za-zäÄ]+)\\s+(\\d{4})");
    private static final Pattern GROUNDS =
            Pattern.compile("Verbotsgr(?:ü|u)nde?:\\s*(.*)", Pattern.DOTALL);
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

    /** Creates a provider that reads the BfV page of banned organisations. */
    public DeBfvBannedOrganisationsProvider() {
        super(ListSource.DE_BFV_BANNED_ORGS, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the page of banned organisations
     * @param httpClient the HTTP client to use
     */
    public DeBfvBannedOrganisationsProvider(URI uri, HttpClient httpClient) {
        super(ListSource.DE_BFV_BANNED_ORGS, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the page.
     *
     * @param html the page
     * @return one entity per ban
     * @throws ListIngestionException if the page has no table of bans
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        Matcher table = TABLE.matcher(html);
        List<SanctionedEntity> entities = new ArrayList<>();
        StableIds ids = new StableIds("de-bfv-");
        if (table.find()) {
            Matcher row = ROW.matcher(table.group(1));
            while (row.find()) {
                List<String> cells = new ArrayList<>();
                Matcher cell = CELL.matcher(row.group(1));
                while (cell.find()) {
                    cells.add(cell.group(1));
                }
                if (cells.size() < 3) {
                    continue;
                }
                SanctionedEntity e = entity(ids, text(cells.get(0)), text(cells.get(2)));
                if (e != null) {
                    entities.add(e);
                }
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "BfV page had no table of banned organisations; the page changed",
                    ListSource.DE_BFV_BANNED_ORGS);
        }
        return entities;
    }

    private static SanctionedEntity entity(StableIds ids, String names, String ban) {
        Set<String> all = new LinkedHashSet<>();
        Matcher q = QUOTED.matcher(names);
        while (q.find()) {
            all.add(q.group(1).replaceAll("\\s+", " ").strip());
            if (q.group(2) != null) {
                all.add(q.group(2).replaceAll("\\s+", " ").strip());
            }
        }
        all.remove("");
        if (all.isEmpty()) {
            return null;
        }
        List<String> list = new ArrayList<>(all);
        String primary = list.get(0);
        List<NameInfo> aliases = new ArrayList<>();
        for (String alias : list.subList(1, list.size())) {
            aliases.add(name(alias, NameType.AKA));
        }
        LocalDate date = null;
        String kind = null;
        Matcher d = BAN_DATE.matcher(ban);
        if (d.find()) {
            kind = d.group(1);
            date = date(d.group(2), d.group(3), d.group(4));
        }
        List<String> reasons = new ArrayList<>();
        Matcher g = GROUNDS.matcher(ban);
        if (g.find()) {
            for (String line : g.group(1).split("\n")) {
                if (!line.isBlank()) {
                    reasons.add(line.strip());
                }
            }
        }
        List<String> remarks = new ArrayList<>();
        remarks.add("Banned under the Vereinsgesetz by the Federal Ministry of the Interior");
        if (kind != null && date != null) {
            remarks.add(kind + ": " + date);
        }
        String rest = ban.replaceAll("\\s+", " ").strip();
        if (reasons.isEmpty() && !rest.isEmpty()) {
            remarks.add(rest);
        }
        if (names.contains("\n")) {
            remarks.add("Listed as: " + names.replaceAll("\\s*\n\\s*", "; ").strip());
        }
        return new SanctionedEntity(
                ids.next(primary),
                EntityType.ORGANIZATION,
                ListSource.DE_BFV_BANNED_ORGS,
                name(primary, NameType.PRIMARY),
                aliases,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                null,
                null,
                String.join("\n", remarks),
                reasons,
                null,
                List.of(
                        new SanctionsProgram(
                                "DE-BMI-VEREINSVERBOT",
                                "Organisation banned in Germany (foreign-related extremism)",
                                ListSource.DE_BFV_BANNED_ORGS)),
                date == null ? null : date.atStartOfDay(ZoneOffset.UTC).toInstant(),
                Instant.now(),
                Set.of(RiskTopic.SANCTION),
                List.of(),
                List.of());
    }

    private static LocalDate date(String day, String month, String year) {
        Integer m = MONTHS.get(month.toLowerCase(Locale.ROOT));
        if (m == null) {
            return null;
        }
        try {
            return LocalDate.of(Integer.parseInt(year), m, Integer.parseInt(day));
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static NameInfo name(String full, NameType type) {
        return new NameInfo(
                full, null, null, null, null, type, NameStrength.STRONG, ScriptType.LATIN);
    }

    /** Cell text with line breaks kept as new lines and tags, pictures and entities removed. */
    private static String text(String html) {
        return html.replaceAll("(?s)<figure.*?</figure>", "")
                .replaceAll("(?i)<br\\s*/?>", "\n")
                .replaceAll("(?i)</p>", "\n")
                .replaceAll("<[^>]*>", "")
                .replace("&nbsp;", " ")
                .replace("&quot;", "\"")
                .replace("&amp;", "&")
                .replaceAll("[ \\t\\r\\u00a0]+", " ")
                .replaceAll(" *\n *", "\n")
                .replaceAll("\n{2,}", "\n")
                .strip();
    }
}
