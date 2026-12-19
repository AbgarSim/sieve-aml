package dev.sieve.ingest.usstate;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.geo.CountryNormalizer;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.HtmlTables;
import dev.sieve.ingest.StableIds;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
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
 * Fetches the U.S. Department of State's public listing of officials of foreign governments, and
 * their immediate family members, designated under section 7031(c) of the annual State Department
 * appropriations act for involvement in significant corruption or a gross violation of human
 * rights. Designated people are ineligible for entry into the United States.
 *
 * <p>The report page links one page per fiscal year from a drop-down menu; each year page lists
 * designations under a heading for the period and a subheading for the ground (corruption, human
 * rights or both, as {@code h3} or {@code h4}), as list items or numbered paragraphs written "Name
 * (Country) – (1)(B) Public Designation. Name is the spouse of ...". The country becomes the
 * nationality, the ground the program and the rest of the entry, with the period, the remarks. A
 * name listed in several periods is one record. Ids are {@code us-klepto-} followed by a hash of
 * the name and country.
 *
 * @see <a
 *     href="https://www.state.gov/reports/report-to-congress-on-anti-kleptocracy-and-human-rights-visa-restrictions-public-listing/">Report
 *     to Congress on Anti-Kleptocracy and Human Rights Visa Restrictions</a>
 */
public final class UsStateKleptoProvider extends AbstractListProvider {

    /** The report page whose drop-down menu links the yearly listings. */
    public static final String DEFAULT_URL =
            "https://www.state.gov/reports/report-to-congress-on-anti-kleptocracy-and-human-rights-visa-restrictions-public-listing/";

    private static final Pattern YEAR_OPTION =
            Pattern.compile(
                    "<option\\b[^>]*value=\"(https://www\\.state\\.gov/[^\"]*public-listing[^\"]*)\"",
                    Pattern.CASE_INSENSITIVE);
    private static final Pattern ELEMENT =
            Pattern.compile(
                    "<(h2|h3|h4|li|p)\\b[^>]*>(.*?)</\\1>",
                    Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern ENTRY =
            Pattern.compile(
                    "^(?:\\d+\\.\\s*)?(?:\\(U\\)\\s*)?([^\\d]+?)\\s*\\(\\s*([A-Z][^()]*?)\\s*\\)\\s*\\)?\\s*[–—-]?\\s*"
                            + "\\(?1\\)?\\s*\\(([A-C])\\)\\s*(.*)$");
    private static final Pattern LIST_START =
            Pattern.compile("<(?:li|ol|ul)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern BRACKET_AKA = Pattern.compile("\\s*\\(aka\\s+([^()]+)\\)\\s*");
    private static final Pattern AKA = Pattern.compile("\\s+(?:AKA|aka|a\\.k\\.a\\.)\\s+");
    private static final CountryNormalizer COUNTRIES = CountryNormalizer.standard();

    private static final SanctionsProgram CORRUPTION =
            new SanctionsProgram(
                    "7031C-CORRUPTION",
                    "Section 7031(c) visa restriction: significant corruption",
                    ListSource.US_STATE_KLEPTO);
    private static final SanctionsProgram HUMAN_RIGHTS =
            new SanctionsProgram(
                    "7031C-GVHR",
                    "Section 7031(c) visa restriction: gross violation of human rights",
                    ListSource.US_STATE_KLEPTO);

    /** The yearly listing pages, read while the request is built. */
    private volatile List<String> yearPages = List.of();

    /** Creates a provider that reads the State Department report. */
    public UsStateKleptoProvider() {
        super(ListSource.US_STATE_KLEPTO, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom report URI and HTTP client (for testing).
     *
     * @param sourceUri the URI of the report page with the drop-down menu
     * @param httpClient the HTTP client to use for requests
     */
    public UsStateKleptoProvider(URI sourceUri, HttpClient httpClient) {
        super(
                ListSource.US_STATE_KLEPTO,
                sourceUri,
                "text/html",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        List<String> pages = new ArrayList<>();
        for (String url : yearUrls(get(client, sourceUri()))) {
            pages.add(get(client, URI.create(url)));
        }
        yearPages = List.copyOf(pages);
        log.info("Anti-kleptocracy listings gathered [pages={}]", pages.size());
        return builder.GET().build();
    }

    private static String get(HttpClient client, URI uri) throws IOException, InterruptedException {
        HttpRequest request =
                HttpRequest.newBuilder()
                        .uri(uri)
                        .timeout(Duration.ofSeconds(60))
                        .header("Accept", "text/html")
                        .header("User-Agent", "sieve-aml/1.0")
                        .GET()
                        .build();
        HttpResponse<byte[]> response =
                client.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) {
            throw new IOException(
                    "Anti-kleptocracy listing fetch failed [status="
                            + response.statusCode()
                            + ", uri="
                            + uri
                            + "]");
        }
        return new String(response.body(), StandardCharsets.UTF_8);
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        if (yearPages.isEmpty()) {
            throw new ListIngestionException(
                    "The anti-kleptocracy report links no yearly listings",
                    ListSource.US_STATE_KLEPTO);
        }
        List<SanctionedEntity> entities = parse(yearPages);
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "The anti-kleptocracy listings have no designations",
                    ListSource.US_STATE_KLEPTO);
        }
        return entities;
    }

    /**
     * Returns the yearly listing pages the report's drop-down menu links, without repeats.
     *
     * @param html the report page
     * @return the page URLs in menu order
     */
    static List<String> yearUrls(String html) {
        Set<String> urls = new LinkedHashSet<>();
        Matcher m = YEAR_OPTION.matcher(html);
        while (m.find()) {
            urls.add(m.group(1));
        }
        return List.copyOf(urls);
    }

    /**
     * Reads the designations on the yearly listing pages.
     *
     * @param pages the pages, oldest first
     * @return one entity per designated person
     */
    static List<SanctionedEntity> parse(List<String> pages) {
        Map<String, Person> people = new LinkedHashMap<>();
        for (String page : pages) {
            String period = null;
            String ground = null;
            Matcher el = ELEMENT.matcher(page);
            int from = 0;
            while (el.find(from)) {
                from = el.end();
                String tag = el.group(1).toLowerCase(Locale.ROOT);
                if (tag.equals("p") && LIST_START.matcher(el.group(2)).find()) {
                    // A paragraph left open around a list: read the list items inside it
                    from = el.start(2);
                    continue;
                }
                String text =
                        HtmlTables.text(el.group(2))
                                .replace('\u00a0', ' ')
                                .replaceAll("\\s+", " ")
                                .strip();
                if (tag.equals("h2")) {
                    period = text;
                    ground = null;
                    continue;
                }
                if (tag.equals("h3") || tag.equals("h4")) {
                    ground = text;
                    continue;
                }
                Matcher entry = ENTRY.matcher(text);
                if (!entry.matches()) {
                    continue;
                }
                String rawName = entry.group(1).replaceAll("[\\s,]+$", "").strip();
                String country = entry.group(2).strip();
                List<String> names = names(rawName);
                String key = (names.get(0) + "|" + country).toLowerCase(Locale.ROOT);
                Person person = people.computeIfAbsent(key, k -> new Person(names.get(0), country));
                person.aliases.addAll(names.subList(1, names.size()));
                person.programs.addAll(programs(ground));
                StringBuilder remark = new StringBuilder();
                if (period != null && !period.isEmpty()) {
                    remark.append(period).append(": ");
                }
                remark.append("(1)(").append(entry.group(3)).append(") ");
                remark.append(entry.group(4).strip());
                person.remarks.add(remark.toString().strip());
            }
        }
        StableIds ids = new StableIds("us-klepto-");
        Instant now = Instant.now();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Person p : people.values()) {
            entities.add(p.toEntity(ids.next(p.name, p.country), now));
        }
        return entities;
    }

    /** Splits a written name into the name and its "aka" names. */
    private static List<String> names(String raw) {
        List<String> names = new ArrayList<>();
        String primary = raw;
        Matcher bracket = BRACKET_AKA.matcher(raw);
        if (bracket.find()) {
            String before = raw.substring(0, bracket.start()).strip();
            String after = raw.substring(bracket.end()).strip();
            primary = (before + " " + after).strip();
            String other = bracket.group(1).strip();
            names.add(primary);
            names.add(after.isEmpty() ? other : other + " " + after);
            return names;
        }
        for (String part : AKA.split(primary)) {
            String p = part.replaceAll("^[\\s,]+|[\\s,]+$", "").strip();
            if (!p.isEmpty()) {
                names.add(p);
            }
        }
        if (names.isEmpty()) {
            names.add(raw);
        }
        return names;
    }

    private static List<SanctionsProgram> programs(String ground) {
        if (ground == null) {
            return List.of();
        }
        String g = ground.toLowerCase(Locale.ROOT);
        List<SanctionsProgram> programs = new ArrayList<>();
        if (g.contains("corruption")) {
            programs.add(CORRUPTION);
        }
        if (g.contains("human rights") || g.contains("gvhr")) {
            programs.add(HUMAN_RIGHTS);
        }
        return programs;
    }

    /** One designated person while the pages are read. */
    private static final class Person {
        private final String name;
        private final String country;
        private final Set<String> aliases = new LinkedHashSet<>();
        private final Set<SanctionsProgram> programs = new LinkedHashSet<>();
        private final Set<String> remarks = new LinkedHashSet<>();

        Person(String name, String country) {
            this.name = name;
            this.country = country;
        }

        SanctionedEntity toEntity(String id, Instant now) {
            List<NameInfo> akas = new ArrayList<>();
            for (String alias : aliases) {
                if (!alias.equals(name)) {
                    akas.add(new NameInfo(alias, null, null, null, null, NameType.AKA, null, null));
                }
            }
            List<String> nationalities = COUNTRIES.toIso2(country).map(List::of).orElse(List.of());
            List<String> notes = new ArrayList<>();
            if (nationalities.isEmpty()) {
                notes.add("Country: " + country);
            }
            notes.addAll(remarks);
            return new SanctionedEntity(
                    id,
                    EntityType.INDIVIDUAL,
                    ListSource.US_STATE_KLEPTO,
                    new NameInfo(
                            name,
                            null,
                            null,
                            null,
                            null,
                            NameType.PRIMARY,
                            NameStrength.STRONG,
                            null),
                    akas,
                    List.of(),
                    List.of(),
                    nationalities,
                    List.of(),
                    List.of(),
                    List.of(),
                    notes.isEmpty() ? null : String.join("\n", notes),
                    List.copyOf(programs),
                    null,
                    now,
                    Set.of(RiskTopic.SANCTION),
                    List.of());
        }
    }
}
