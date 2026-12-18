package dev.sieve.ingest.usdhs;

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
import dev.sieve.ingest.HtmlTables;
import dev.sieve.ingest.StableIds;
import java.net.URI;
import java.net.http.HttpClient;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the US Uyghur Forced Labor Prevention Act (UFLPA) Entity List from the Department of
 * Homeland Security.
 *
 * <p>The list is published as HTML tables on the DHS page, one per section of the Act (section
 * 2(d)(2)(B)(i), (ii), (iv), (v) and the later additions), each row holding the entity name and the
 * date its listing took effect. Goods made wholly or in part by a listed entity are presumed made
 * with forced labor and barred from import. An entity named in several sections becomes one record
 * with every section as a program. Aliases come from the name's parenthesis ("also known as",
 * "including two aliases:", "formerly known as"). Ids are {@code us-uflpa-} plus a hash of the
 * name. Tagged {@link RiskTopic#EXPORT_CONTROL}, the trade-restriction topic.
 *
 * @see <a href="https://www.dhs.gov/uflpa-entity-list">UFLPA Entity List</a>
 */
public final class UsUflpaEntityListProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.dhs.gov/uflpa-entity-list";
    private static final Pattern SECTION =
            Pattern.compile(
                    "Section\\s+2\\(d\\)\\(2\\)\\(B\\)\\(([ivx]+)\\)", Pattern.CASE_INSENSITIVE);
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH);
    private static final Pattern ALIAS_LEAD =
            Pattern.compile(
                    "^(?:and\\s+)?(?:(?:also\\s+known\\s+as|formerly\\s+known\\s+as|including|and)"
                            + "\\s+)?(?:(?:one|two|three|four|five|six|seven|eight|nine|ten|\\d+)"
                            + "\\s+alias(?:es)?\\s*:\\s*)?",
                    Pattern.CASE_INSENSITIVE);

    /** Creates a provider that reads the DHS UFLPA Entity List page. */
    public UsUflpaEntityListProvider() {
        super(ListSource.US_UFLPA_ENTITY_LIST, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the list page
     * @param httpClient the HTTP client to use
     */
    public UsUflpaEntityListProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.US_UFLPA_ENTITY_LIST,
                uri,
                "text/html",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /** One entity while the tables are read. */
    private static final class Listing {
        final String name;
        final List<String> aliases = new ArrayList<>();
        final List<String> formerNames = new ArrayList<>();
        final Set<String> sections = new LinkedHashSet<>();
        LocalDate since;

        Listing(String name) {
            this.name = name;
        }
    }

    /**
     * Builds the entities from the page.
     *
     * @param html the list page
     * @return one entity per listed name
     */
    static List<SanctionedEntity> parse(String html) {
        Map<String, Listing> listings = new LinkedHashMap<>();
        String[] chunks = html.split("(?i)(?=<table\\b)");
        String section = null;
        for (int c = 0; c < chunks.length; c++) {
            String chunk = chunks[c];
            if (c == 0 || !chunk.regionMatches(true, 0, "<table", 0, 6)) {
                section = lastSection(chunk, section);
                continue;
            }
            int end = chunk.toLowerCase(Locale.ROOT).indexOf("</table>");
            String table = end < 0 ? chunk : chunk.substring(0, end + 8);
            for (List<List<String>> rows : HtmlTables.tables(table)) {
                for (List<String> row : rows) {
                    List<String> cells = new ArrayList<>();
                    for (String cell : row) {
                        cells.add(clean(HtmlTables.text(cell)));
                    }
                    Matcher s = SECTION.matcher(String.join(" ", cells));
                    if (s.find()) {
                        section = s.group(1).toLowerCase(Locale.ROOT);
                        continue;
                    }
                    LocalDate date = null;
                    for (int i = cells.size() - 1; i > 0 && date == null; i--) {
                        date = date(cells.get(i));
                    }
                    String raw = cells.isEmpty() ? "" : cells.get(0);
                    if (date == null || raw.isBlank()) {
                        continue;
                    }
                    addListing(listings, raw, section, date);
                }
            }
            if (end >= 0) {
                section = lastSection(chunk.substring(end), section);
            }
        }
        if (listings.isEmpty()) {
            throw new ListIngestionException(
                    "UFLPA Entity List page held no entities; the page changed",
                    ListSource.US_UFLPA_ENTITY_LIST);
        }
        StableIds ids = new StableIds("us-uflpa-");
        List<SanctionedEntity> entities = new ArrayList<>(listings.size());
        for (Listing l : listings.values()) {
            entities.add(entity(ids.next(l.name), l));
        }
        return entities;
    }

    private static void addListing(
            Map<String, Listing> listings, String raw, String section, LocalDate date) {
        String text = clean(raw);
        String name = text;
        String inside = null;
        for (int open = text.indexOf('('); open >= 0; open = text.indexOf('(', open + 1)) {
            int close = closing(text, open);
            if (close < 0) {
                break;
            }
            String head = text.substring(open + 1, close);
            if (head.matches("(?i).*(known as|alias).*")) {
                inside = head;
                name = (text.substring(0, open) + " " + text.substring(close + 1)).strip();
                break;
            }
        }
        String clean =
                name.replaceAll("\\s+,", ",").replaceAll("\\s+", " ").replaceAll("[,;\\s]+$", "");
        String key = clean.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").strip();
        Listing l = listings.computeIfAbsent(key, k -> new Listing(clean));
        if (section != null) {
            l.sections.add(section);
        }
        if (l.since == null || date.isBefore(l.since)) {
            l.since = date;
        }
        if (inside != null) {
            boolean former = false;
            for (String part : inside.split(";|,?\\s+and\\s+(?=formerly known as)")) {
                String p = part.strip();
                if (p.toLowerCase(Locale.ROOT).matches("(and\\s+)?formerly known as.*")) {
                    former = true;
                } else if (p.toLowerCase(Locale.ROOT).matches("(and\\s+)?also known as.*")) {
                    former = false;
                }
                String alias = ALIAS_LEAD.matcher(p).replaceFirst("").strip();
                alias = alias.replaceAll("[.,;\\s]+$", "");
                if (alias.length() < 2 || alias.equalsIgnoreCase(l.name)) {
                    continue;
                }
                List<String> target = former ? l.formerNames : l.aliases;
                if (!target.contains(alias)
                        && !l.aliases.contains(alias)
                        && !l.formerNames.contains(alias)) {
                    target.add(alias);
                }
            }
        }
    }

    private static SanctionedEntity entity(String id, Listing l) {
        List<NameInfo> aliases = new ArrayList<>();
        for (String a : l.aliases) {
            aliases.add(name(a, NameType.AKA));
        }
        for (String f : l.formerNames) {
            aliases.add(name(f, NameType.FKA));
        }
        List<SanctionsProgram> programs = new ArrayList<>();
        for (String s : l.sections) {
            programs.add(
                    new SanctionsProgram(
                            "UFLPA-2(d)(2)(B)(" + s + ")",
                            "UFLPA Entity List, section 2(d)(2)(B)(" + s + ")",
                            ListSource.US_UFLPA_ENTITY_LIST));
        }
        if (programs.isEmpty()) {
            programs.add(
                    new SanctionsProgram(
                            "UFLPA", "UFLPA Entity List", ListSource.US_UFLPA_ENTITY_LIST));
        }
        return new SanctionedEntity(
                id,
                EntityType.ENTITY,
                ListSource.US_UFLPA_ENTITY_LIST,
                name(l.name, NameType.PRIMARY),
                aliases,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                "Listed under the Uyghur Forced Labor Prevention Act; goods it makes are presumed"
                        + " made with forced labor and barred from US import; listed since "
                        + l.since,
                programs,
                l.since.atStartOfDay(ZoneOffset.UTC).toInstant(),
                Instant.now(),
                Set.of(RiskTopic.EXPORT_CONTROL),
                List.of());
    }

    private static NameInfo name(String full, NameType type) {
        return new NameInfo(
                full, null, null, null, null, type, NameStrength.STRONG, ScriptType.LATIN);
    }

    private static String lastSection(String html, String current) {
        Matcher m = SECTION.matcher(HtmlTables.text(html));
        String section = current;
        while (m.find()) {
            section = m.group(1).toLowerCase(Locale.ROOT);
        }
        return section;
    }

    private static int closing(String text, int open) {
        int depth = 0;
        for (int i = open; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '(') {
                depth++;
            } else if (ch == ')' && --depth == 0) {
                return i;
            }
        }
        return -1;
    }

    /** Collapses every kind of space (no-break, narrow no-break) and drops zero-width marks. */
    private static String clean(String s) {
        return s.replaceAll("[\\u200b\\u200c\\u200d\\ufeff]", "")
                .replaceAll("[\\p{Z}\\s]+", " ")
                .strip();
    }

    private static LocalDate date(String value) {
        String v = clean(value);
        if (v.isEmpty()) {
            return null;
        }
        try {
            return LocalDate.parse(v, DATE);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
