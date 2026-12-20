package dev.sieve.ingest.usfincenea;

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
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the enforcement actions of the U.S. Financial Crimes Enforcement Network (FinCEN) under
 * the Bank Secrecy Act against banks, casinos, money services businesses and other financial
 * institutions and the people who run them.
 *
 * <p>FinCEN's enforcement actions page lists every action in one table: the title ("In the Matter
 * of ..."), linked to the order, the date, the matter number and the kind of financial institution.
 * The subject is the title without "In the Matter of", a trailing "et al." and notes such as
 * "[UPDATED, ...]"; names after "d/b/a", "a/k/a" or "f/k/a" become aliases. A title that names
 * several parties ("A, Inc. and B") stays one record, as the page gives no way to split it safely,
 * and every record is an {@link EntityType#ENTITY} because the page does not say which subjects are
 * people. The actions of one subject become one record, each action in the remarks with its date,
 * matter number, institution kind and link. Ids are {@code us-fincen-ea-} plus a hash of the
 * subject. Records are tagged {@link RiskTopic#REGULATORY}.
 *
 * @see <a href="https://www.fincen.gov/news/enforcement-actions">FinCEN: enforcement actions</a>
 */
public final class UsFincenEnforcementProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.fincen.gov/news/enforcement-actions";
    private static final String SITE = "https://www.fincen.gov";
    private static final String PROGRAM = "US-FINCEN-ENFORCEMENT";
    private static final Pattern TABLE =
            Pattern.compile(
                    "<table[^>]*id=\"?enforcement-actions-table\"?[^>]*>(.*?)</table>",
                    Pattern.DOTALL);
    private static final Pattern ROW = Pattern.compile("<tr\\b[^>]*>(.*?)</tr>", Pattern.DOTALL);
    private static final Pattern CELL = Pattern.compile("<td\\b[^>]*>(.*?)</td>", Pattern.DOTALL);
    private static final Pattern LINK =
            Pattern.compile("<a\\b[^>]*href=\"?([^\"\\s>]+)\"?[^>]*>(.*?)</a>", Pattern.DOTALL);
    private static final Pattern DATETIME = Pattern.compile("datetime=\"?(\\d{4}-\\d{2}-\\d{2})");
    private static final Pattern MATTER_OF =
            Pattern.compile("^in the matter of\\s+", Pattern.CASE_INSENSITIVE);
    private static final Pattern ALIAS_SPLIT =
            Pattern.compile(",?\\s+(?:d/b/a/?|dba|a/k/a|f/k/a)\\s+", Pattern.CASE_INSENSITIVE);

    /** Creates a provider that reads FinCEN's enforcement actions page. */
    public UsFincenEnforcementProvider() {
        super(ListSource.US_FINCEN_ENFORCEMENT, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the enforcement actions page
     * @param httpClient the HTTP client to use
     */
    public UsFincenEnforcementProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.US_FINCEN_ENFORCEMENT,
                uri,
                "text/html",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        Matcher table = TABLE.matcher(new String(body, StandardCharsets.UTF_8));
        if (!table.find()) {
            throw new ListIngestionException(
                    "FinCEN enforcement actions page has no actions table; the page changed",
                    ListSource.US_FINCEN_ENFORCEMENT);
        }
        Map<String, Subject> subjects = new LinkedHashMap<>();
        Matcher row = ROW.matcher(table.group(1));
        while (row.find()) {
            List<String> cells = new ArrayList<>();
            Matcher cell = CELL.matcher(row.group(1));
            while (cell.find()) {
                cells.add(cell.group(1));
            }
            if (cells.size() < 4) {
                continue;
            }
            Matcher link = LINK.matcher(cells.get(0));
            String title = HtmlTables.text(link.find() ? link.group(2) : cells.get(0));
            List<String> names = names(title);
            if (names.isEmpty()) {
                continue;
            }
            Matcher dt = DATETIME.matcher(cells.get(1));
            Action action =
                    new Action(
                            dt.find() ? date(dt.group(1)) : null,
                            emptyToNull(HtmlTables.text(cells.get(2))),
                            emptyToNull(HtmlTables.text(cells.get(3))),
                            link.reset().find() ? absolute(link.group(1)) : null);
            subjects.computeIfAbsent(names.get(0).toLowerCase(Locale.ROOT), k -> new Subject(names))
                    .add(action, names);
        }
        if (subjects.isEmpty()) {
            throw new ListIngestionException(
                    "FinCEN enforcement actions table holds no actions; the page changed",
                    ListSource.US_FINCEN_ENFORCEMENT);
        }
        StableIds ids = new StableIds("us-fincen-ea-");
        List<SanctionedEntity> entities = new ArrayList<>(subjects.size());
        for (Map.Entry<String, Subject> e : subjects.entrySet()) {
            entities.add(e.getValue().toEntity(ids.next(e.getKey())));
        }
        return entities;
    }

    /**
     * Reads the subject's name and aliases from an action title.
     *
     * @param title the title as shown on the page
     * @return the primary name first, then the aliases; empty when no name is left
     */
    static List<String> names(String title) {
        String s = title.replaceAll("\\s+", " ").strip();
        s = MATTER_OF.matcher(s).replaceFirst("");
        if (s.startsWith("the ")) {
            s = s.substring(4);
        }
        s = s.replaceAll("\\s*\\[[^\\]]*\\]", "");
        int attachment = s.indexOf(" Attachment ");
        if (attachment > 0) {
            s = s.substring(0, attachment);
        }
        s = s.replaceAll("(?i),?\\s+et\\.? al\\.?(?=\\s|$)", "").strip();
        List<String> out = new ArrayList<>();
        for (String part : ALIAS_SPLIT.split(s)) {
            String p = part.replaceAll("[,\\s]+$", "").strip();
            if (!p.isEmpty() && out.stream().noneMatch(p::equalsIgnoreCase)) {
                out.add(p);
            }
        }
        return out;
    }

    private record Action(LocalDate date, String matter, String institution, String link) {

        String describe() {
            StringBuilder s = new StringBuilder();
            s.append(date == null ? "Undated" : date.toString())
                    .append(": FinCEN enforcement action");
            if (matter != null) {
                s.append(' ').append(matter);
            }
            if (institution != null) {
                s.append(" (").append(institution).append(')');
            }
            s.append('.');
            if (link != null) {
                s.append(' ').append(link);
            }
            return s.toString();
        }
    }

    private static final class Subject {

        private final String name;
        private final List<String> aliases = new ArrayList<>();
        private final List<Action> actions = new ArrayList<>();

        Subject(List<String> names) {
            this.name = names.get(0);
        }

        void add(Action action, List<String> names) {
            if (!actions.contains(action)) {
                actions.add(action);
            }
            for (String alias : names.subList(1, names.size())) {
                if (!alias.equalsIgnoreCase(name)
                        && aliases.stream().noneMatch(alias::equalsIgnoreCase)) {
                    aliases.add(alias);
                }
            }
        }

        SanctionedEntity toEntity(String id) {
            List<Action> sorted = new ArrayList<>(actions);
            sorted.sort(
                    Comparator.comparing(
                            Action::date, Comparator.nullsLast(Comparator.reverseOrder())));
            List<String> remarks = new ArrayList<>();
            for (Action a : sorted) {
                remarks.add(a.describe());
            }
            LocalDate earliest =
                    actions.stream()
                            .map(Action::date)
                            .filter(d -> d != null)
                            .min(Comparator.naturalOrder())
                            .orElse(null);
            List<NameInfo> aliasNames = new ArrayList<>();
            for (String alias : aliases) {
                aliasNames.add(name(alias, NameType.AKA));
            }
            return new SanctionedEntity(
                    id,
                    EntityType.ENTITY,
                    ListSource.US_FINCEN_ENFORCEMENT,
                    name(name, NameType.PRIMARY),
                    aliasNames,
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    String.join("\n", remarks),
                    List.of(
                            new SanctionsProgram(
                                    PROGRAM,
                                    "FinCEN enforcement actions",
                                    ListSource.US_FINCEN_ENFORCEMENT)),
                    earliest == null ? null : earliest.atStartOfDay(ZoneOffset.UTC).toInstant(),
                    Instant.now(),
                    Set.of(RiskTopic.REGULATORY),
                    List.of());
        }
    }

    private static NameInfo name(String full, NameType type) {
        return new NameInfo(
                full, null, null, null, null, type, NameStrength.STRONG, ScriptType.LATIN);
    }

    private static String absolute(String href) {
        return href.startsWith("/") ? SITE + href : href;
    }

    private static LocalDate date(String value) {
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String emptyToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
