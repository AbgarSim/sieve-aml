package dev.sieve.ingest.ltlpt;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityLink;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.LinkKind;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.DebarmentNames;
import dev.sieve.ingest.HtmlTables;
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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the Lithuanian list of illegal gambling operators ("Nelegalios lošimų veiklos vykdytojų
 * sąrašas"), kept by the Gambling Supervisory Authority under the Ministry of Finance (Lošimų
 * priežiūros tarnyba) on its blocking site.
 *
 * <p>The page is one HTML table with a row per blocked internet domain: the row number, the
 * operator's name, the domain, the operator's contact details and the administrative court ruling
 * that allowed the authority to order network and payment providers to block it. The name cell
 * holds one or more company names in quotation marks ("„Brivio Limited“ „Invicta Networks N.V.“"),
 * or {@code Nenurodomas} (not given) when the operator is unknown.
 *
 * <p>Each named company becomes one record, gathering the domains of every row that names it
 * (written slightly differently from row to row, so names are compared without case, spaces or
 * punctuation); the other companies named in the same rows are kept in the remarks. A row without
 * an operator becomes a record named after its domain. Domains are kept as website links, the court
 * rulings as listing reasons, and the earliest ruling date as the listing date. Contact details are
 * not kept. Ids are {@code lt-lpt-} plus a hash of the name. Records are typed as entities and
 * tagged {@link RiskTopic#REGULATORY}.
 *
 * @see <a href="https://blokuojama.lpt.lt/nelegalios-losimu-veiklos-vykdytoju-sarasas/">Lošimų
 *     priežiūros tarnyba: Nelegalios lošimų veiklos vykdytojų sąrašas</a>
 */
public final class LtIllegalGamblingProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://blokuojama.lpt.lt/nelegalios-losimu-veiklos-vykdytoju-sarasas/";
    private static final String PROGRAM = "LT-LPT-ILLEGAL-GAMBLING";
    private static final String PROGRAM_NAME =
            "Lithuanian Gambling Supervisory Authority list of illegal gambling operators";
    private static final String NOT_GIVEN = "nenurodomas";

    private static final Pattern ROW_NUMBER = Pattern.compile("^\\d+\\.?$");
    private static final Pattern QUOTES = Pattern.compile("[„“”\"]");
    private static final Pattern EDGE = Pattern.compile("^[\\s,;]+|[\\s,;]+$");
    private static final Pattern AND = Pattern.compile("^(?:ir\\s+)+|(?:\\s+ir)+$");
    private static final Pattern LEGAL_FORM_ONLY =
            Pattern.compile("(?i)^(?:N\\.?\\s?V\\.?|B\\.?\\s?V\\.?|Ltd\\.?|LP|Limited)$");
    private static final Pattern DOMAIN_SPLIT = Pattern.compile("[\\s,;]+");
    private static final Pattern RULING_DATE =
            Pattern.compile("(\\d{4})\\s*m\\.\\s*(\\p{L}+)\\s+(\\d{1,2})\\s*d\\.?");
    private static final Map<String, Integer> MONTHS =
            Map.ofEntries(
                    Map.entry("sausio", 1),
                    Map.entry("vasario", 2),
                    Map.entry("kovo", 3),
                    Map.entry("balandžio", 4),
                    Map.entry("gegužės", 5),
                    Map.entry("birželio", 6),
                    Map.entry("liepos", 7),
                    Map.entry("rugpjūčio", 8),
                    Map.entry("rugsėjo", 9),
                    Map.entry("spalio", 10),
                    Map.entry("lapkričio", 11),
                    Map.entry("gruodžio", 12));

    /** Creates a provider that reads the authority's list page. */
    public LtIllegalGamblingProvider() {
        super(ListSource.LT_ILLEGAL_GAMBLING, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the list page
     * @param httpClient the HTTP client to use
     */
    public LtIllegalGamblingProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.LT_ILLEGAL_GAMBLING,
                uri,
                "text/html",
                httpClient,
                Duration.ofSeconds(120));
    }

    /** One operator or unnamed domain, with everything the rows say about it. */
    private record Listed(
            String name,
            Set<String> partners,
            Set<String> domains,
            Set<String> rulings,
            List<LocalDate> dates) {}

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        String html = new String(body, StandardCharsets.UTF_8);
        Map<String, Listed> byKey = new LinkedHashMap<>();
        int rows = 0;
        for (List<List<String>> table : HtmlTables.tables(html)) {
            for (List<String> row : table) {
                if (row.size() < 5 || !ROW_NUMBER.matcher(HtmlTables.text(row.get(0))).matches()) {
                    continue;
                }
                rows++;
                String nameCell = HtmlTables.text(row.get(1));
                List<String> domains = domains(HtmlTables.text(row.get(2)));
                String ruling = HtmlTables.text(row.get(4));
                List<String> names = operators(nameCell);
                if (names.isEmpty()) {
                    for (String domain : domains) {
                        add(byKey, domain, List.of(), List.of(domain), ruling);
                    }
                    continue;
                }
                for (String name : names) {
                    List<String> partners = new ArrayList<>(names);
                    partners.remove(name);
                    add(byKey, name, partners, domains, ruling);
                }
            }
        }
        if (rows == 0) {
            throw new ListIngestionException(
                    "No numbered rows in the Lithuanian illegal gambling operators page; the page"
                            + " changed",
                    ListSource.LT_ILLEGAL_GAMBLING);
        }
        StableIds ids = new StableIds("lt-lpt-");
        Instant now = Instant.now();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Map.Entry<String, Listed> e : byKey.entrySet()) {
            entities.add(toEntity(ids.next(e.getKey()), e.getValue(), now));
        }
        log.info(
                "Parsed Lithuanian illegal gambling operators [rows={}, records={}]",
                rows,
                entities.size());
        return entities;
    }

    private static void add(
            Map<String, Listed> byKey,
            String name,
            List<String> partners,
            List<String> domains,
            String ruling) {
        Listed l =
                byKey.computeIfAbsent(
                        key(name),
                        k ->
                                new Listed(
                                        name,
                                        new LinkedHashSet<>(),
                                        new LinkedHashSet<>(),
                                        new LinkedHashSet<>(),
                                        new ArrayList<>()));
        for (String partner : partners) {
            if (!key(partner).equals(key(l.name()))) {
                l.partners().add(partner);
            }
        }
        l.domains().addAll(domains);
        if (!ruling.isEmpty() && l.rulings().add(ruling)) {
            l.dates().addAll(rulingDates(ruling));
        }
    }

    /** A name compared without case, spaces or punctuation. */
    static String key(String name) {
        return name.toUpperCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    /**
     * Splits a name cell into company names. Names sit between quotation marks of any kind, joined
     * by spaces, commas, semicolons or "ir" (and); a legal form left outside the closing mark
     * ("„Ragnarok Corporation“ NV.") is put back on the name before it.
     *
     * @param cell the name cell's text
     * @return the company names in order, empty when the operator is not given
     */
    static List<String> operators(String cell) {
        String text = cell.replaceAll("\\s+", " ").strip();
        if (text.isEmpty() || text.toLowerCase(Locale.ROOT).equals(NOT_GIVEN)) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (String piece : QUOTES.split(text)) {
            String name = clean(piece);
            if (name.isEmpty()) {
                continue;
            }
            if (LEGAL_FORM_ONLY.matcher(name).matches() && !names.isEmpty()) {
                String previous = names.remove(names.size() - 1);
                seen.remove(key(previous));
                name = previous + " " + name;
            }
            if (seen.add(key(name))) {
                names.add(name);
            }
        }
        return names;
    }

    private static String clean(String piece) {
        String s = EDGE.matcher(piece).replaceAll("");
        s = AND.matcher(s).replaceAll("").strip();
        // Brackets between two quoted names: "„A“ („B“), „C“".
        while (s.startsWith("(") && s.indexOf(')') < 0 || s.startsWith(")")) {
            s = EDGE.matcher(s.substring(1)).replaceAll("");
        }
        while (s.endsWith("(") || s.endsWith(")") && s.indexOf('(') < 0) {
            s = EDGE.matcher(s.substring(0, s.length() - 1)).replaceAll("");
        }
        return s.equalsIgnoreCase("ir") ? "" : s.strip();
    }

    /** The domains of a domain cell, which may hold several separated by spaces or commas. */
    static List<String> domains(String cell) {
        List<String> domains = new ArrayList<>();
        for (String part : DOMAIN_SPLIT.split(cell.strip())) {
            String d = part.strip().toLowerCase(Locale.ROOT);
            if (!d.isEmpty() && !domains.contains(d)) {
                domains.add(d);
            }
        }
        return domains;
    }

    /** The dates of a ruling text such as "2016 m. sausio 15 d. nutartis". */
    static List<LocalDate> rulingDates(String ruling) {
        List<LocalDate> dates = new ArrayList<>();
        Matcher m = RULING_DATE.matcher(ruling);
        while (m.find()) {
            Integer month = MONTHS.get(m.group(2).toLowerCase(Locale.ROOT));
            if (month == null) {
                continue;
            }
            try {
                dates.add(
                        LocalDate.of(
                                Integer.parseInt(m.group(1)), month, Integer.parseInt(m.group(3))));
            } catch (DateTimeException e) {
                // a mistyped day; the ruling text is still kept
            }
        }
        return dates;
    }

    private static SanctionedEntity toEntity(String id, Listed l, Instant now) {
        List<String> remarks = new ArrayList<>();
        remarks.add("Illegal gambling operator; blocked domains: " + l.domains().size());
        if (!l.partners().isEmpty()) {
            remarks.add("Listed together with: " + String.join(", ", l.partners()));
        }
        List<EntityLink> links = new ArrayList<>();
        for (String domain : l.domains()) {
            links.add(new EntityLink(domain, "Blocked gambling website", LinkKind.WEBSITE, null));
        }
        LocalDate first = l.dates().stream().min(LocalDate::compareTo).orElse(null);
        NameInfo primary =
                new NameInfo(
                        l.name(),
                        null,
                        null,
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        DebarmentNames.script(l.name()));
        return new SanctionedEntity(
                        id,
                        EntityType.ENTITY,
                        ListSource.LT_ILLEGAL_GAMBLING,
                        primary,
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        String.join("\n", remarks),
                        List.of(
                                new SanctionsProgram(
                                        PROGRAM, PROGRAM_NAME, ListSource.LT_ILLEGAL_GAMBLING)),
                        first == null ? null : first.atStartOfDay(ZoneOffset.UTC).toInstant(),
                        now,
                        Set.of(RiskTopic.REGULATORY),
                        List.of())
                .withListingReasons(new ArrayList<>(l.rulings()))
                .withLinks(links);
    }
}
