package dev.sieve.ingest.usstate;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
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
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the U.S. Department of State's two Cuba lists: the Cuba Restricted List of entities and
 * subentities with which the Cuban Assets Control Regulations generally prohibit direct financial
 * transactions (31 CFR 515.209), and the Cuba Prohibited Accommodations List of properties at which
 * persons subject to U.S. jurisdiction may not lodge (31 CFR 515.210).
 *
 * <p>Both lists are plain pages of paragraphs. On the Restricted List a bold paragraph is a section
 * heading ("Holding Companies", "Hotels in La Habana Province"), kept as a remark; an entry written
 * "GAESA — Grupo de Administración Empresarial S.A." keeps the acronym as an alias, a bracketed
 * all-capital acronym also becomes an alias and other bracketed words (activities such as
 * "Remittances") become remarks. A paragraph starting "also" or "alias" adds a name to the entry
 * above. On the Accommodations List each paragraph names a property in bold, with its address,
 * under a province heading; bold names after "aka" or "or" and "Also known as" paragraphs become
 * aliases. "Effective" notes give the listing date; otherwise the date the page says all entries
 * were listed is used. Ids are {@code us-cuba-crl-} and {@code us-cuba-cpal-} followed by a hash of
 * the name.
 *
 * @see <a href="https://www.state.gov/cuba-sanctions/">Cuba Sanctions</a>
 */
public final class UsStateCubaProvider extends AbstractListProvider {

    /** The Cuba Restricted List page. */
    public static final String DEFAULT_URL =
            "https://www.state.gov/division-for-counter-threat-finance-and-sanctions/cuba-restricted-list/";

    /** The Cuba Prohibited Accommodations List page. */
    public static final String ACCOMMODATIONS_URL =
            "https://www.state.gov/cuba-sanctions/cuba-prohibited-accommodations-list/";

    private static final Pattern PARAGRAPH =
            Pattern.compile(
                    "<(p|h[1-6])\\b[^>]*>(.*?)</\\1>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern STRONG =
            Pattern.compile(
                    "<(strong|b)\\b[^>]*>(.*?)</\\1>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern EFFECTIVE =
            Pattern.compile("Effective\\s+([A-Z][a-z]+\\s+\\d{1,2},\\s*\\d{4})");
    private static final Pattern LISTED_EFFECTIVE =
            Pattern.compile("listed effective\\s+([A-Z][a-z]+\\s+\\d{1,2},\\s*\\d{4})");
    private static final Pattern EFFECTIVE_NOTE =
            Pattern.compile("\\.?\\s*Effective\\s+[A-Z][a-z]+\\s+\\d{1,2},\\s*\\d{4}\\s*$");
    private static final Pattern EFFECTIVE_HTML =
            Pattern.compile(
                    "<(strong|b)\\b[^>]*>\\s*(?:<em>)?\\s*Effective[^<]*(?:</em>)?\\s*</\\1>",
                    Pattern.CASE_INSENSITIVE);

    private static final Pattern INTRO =
            Pattern.compile(
                    "<p\\b[^>]*>(?:(?!</p>).)*?listed effective",
                    Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern TRAILING_BRACKET = Pattern.compile("\\s*\\(([^()]+)\\)\\s*$");
    private static final Pattern OPEN_BRACKET = Pattern.compile("\\(([^()]*)\\)?");
    private static final Pattern ACRONYM = Pattern.compile("[A-Z0-9][A-Z0-9 ./&-]*");
    private static final Pattern ALSO = Pattern.compile("(?i)^(?:also|alias)\\s+(.+)$");
    private static final Pattern KNOWN_AS = Pattern.compile("(?i)^Also known as:?\\s*(.+)$");
    private static final Pattern ALIAS_MARK =
            Pattern.compile("(?i)^\\(?\\s*(?:aka|also|or)\\b:?\\s*");

    /** The Accommodations List page, read while the request is built. */
    private volatile String accommodations = "";

    /** Creates a provider that reads both State Department pages. */
    public UsStateCubaProvider() {
        super(ListSource.US_STATE_CUBA, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom Restricted List URI and HTTP client (for testing). The
     * Accommodations List is read from the State Department.
     *
     * @param sourceUri the URI to fetch the Restricted List from
     * @param httpClient the HTTP client to use for requests
     */
    public UsStateCubaProvider(URI sourceUri, HttpClient httpClient) {
        super(ListSource.US_STATE_CUBA, sourceUri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        HttpRequest request =
                HttpRequest.newBuilder()
                        .uri(URI.create(ACCOMMODATIONS_URL))
                        .timeout(Duration.ofSeconds(60))
                        .header("Accept", "text/html")
                        .header("User-Agent", "sieve-aml/1.0")
                        .GET()
                        .build();
        HttpResponse<byte[]> response =
                client.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) {
            throw new IOException(
                    "Cuba Prohibited Accommodations List fetch failed [status="
                            + response.statusCode()
                            + "]");
        }
        accommodations = new String(response.body(), StandardCharsets.UTF_8);
        return builder.GET().build();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        String restricted = new String(responseBody, StandardCharsets.UTF_8);
        List<SanctionedEntity> entities = new ArrayList<>(parseRestricted(restricted));
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "The Cuba Restricted List page has no entries", ListSource.US_STATE_CUBA);
        }
        List<SanctionedEntity> properties = parseAccommodations(accommodations);
        if (properties.isEmpty()) {
            throw new ListIngestionException(
                    "The Cuba Prohibited Accommodations List page has no entries",
                    ListSource.US_STATE_CUBA);
        }
        entities.addAll(properties);
        return entities;
    }

    /**
     * Reads the Cuba Restricted List page.
     *
     * @param html the page
     * @return one entity per listed entity or subentity
     */
    static List<SanctionedEntity> parseRestricted(String html) {
        String body = listPart(html);
        LocalDate defaultDate = listedEffective(body);
        List<Entry> entries = new ArrayList<>();
        String section = null;
        String subsection = null;
        Matcher p = PARAGRAPH.matcher(body);
        while (p.find()) {
            String inner = p.group(2);
            String text = clean(HtmlTables.text(inner));
            if (text.isEmpty()) {
                continue;
            }
            if (isHeading(inner)) {
                if (text.endsWith(":")) {
                    subsection = text.substring(0, text.length() - 1).strip();
                } else {
                    section = text;
                    subsection = null;
                }
                continue;
            }
            if (section == null) {
                continue;
            }
            LocalDate effective = effective(text);
            String name = EFFECTIVE_NOTE.matcher(text).replaceAll("").strip();
            Matcher also = ALSO.matcher(name);
            if (also.matches() && !entries.isEmpty()) {
                Entry last = entries.get(entries.size() - 1);
                String alias = unquote(also.group(1));
                last.aliases.add(alias);
                if (effective != null) {
                    last.remarks.add("Also listed as " + alias + " effective " + effective);
                }
                continue;
            }
            Entry entry = restrictedEntry(name);
            if (entry == null) {
                continue;
            }
            entry.remarks.add(0, subsection == null ? section : section + ", " + subsection);
            entry.listed = effective != null ? effective : defaultDate;
            entries.add(entry);
        }
        StableIds ids = new StableIds("us-cuba-crl-");
        Instant now = Instant.now();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Entry e : entries) {
            entities.add(
                    e.toEntity(
                            ids.next(e.name),
                            new SanctionsProgram(
                                    "CRL",
                                    "Cuba Restricted List (31 CFR 515.209)",
                                    ListSource.US_STATE_CUBA),
                            now));
        }
        return entities;
    }

    private static Entry restrictedEntry(String text) {
        String t = text.strip().replaceAll("\\)\\s*\\.$", ")");
        List<String> remarks = new ArrayList<>();
        Set<String> aliases = new LinkedHashSet<>();
        int extra = t.indexOf(" – Additional");
        if (extra > 0) {
            remarks.add(t.substring(extra + 3).strip());
            t = t.substring(0, extra).strip();
        }
        int dash = t.indexOf(" — ");
        if (dash > 0 && ACRONYM.matcher(t.substring(0, dash).strip()).matches()) {
            for (String acronym : t.substring(0, dash).split("/")) {
                aliases.add(acronym.strip());
            }
            t = t.substring(dash + 3).strip();
        }
        Matcher bracket = TRAILING_BRACKET.matcher(t);
        while (bracket.find()) {
            String inner = bracket.group(1).strip();
            if (ACRONYM.matcher(inner).matches()) {
                aliases.add(inner);
            } else {
                remarks.add(inner);
            }
            t = t.substring(0, bracket.start()).strip();
            bracket = TRAILING_BRACKET.matcher(t);
        }
        t = t.replaceAll("[\\s,]+$", "");
        if (t.isEmpty()) {
            return null;
        }
        Entry entry = new Entry(t);
        aliases.remove(t);
        entry.aliases.addAll(aliases);
        entry.remarks.addAll(remarks);
        return entry;
    }

    /**
     * Reads the Cuba Prohibited Accommodations List page.
     *
     * @param html the page
     * @return one entity per listed property
     */
    static List<SanctionedEntity> parseAccommodations(String html) {
        String body = listPart(html);
        LocalDate defaultDate = listedEffective(body);
        List<Entry> entries = new ArrayList<>();
        String province = null;
        Matcher p = PARAGRAPH.matcher(body);
        while (p.find()) {
            String tag = p.group(1).toLowerCase(Locale.ROOT);
            String inner = p.group(2);
            String text = clean(HtmlTables.text(inner));
            if (text.isEmpty()) {
                continue;
            }
            if (tag.startsWith("h")) {
                province = text.endsWith(":") ? text.substring(0, text.length() - 1).strip() : null;
                continue;
            }
            if (province == null) {
                continue;
            }
            LocalDate effective = effective(text);
            Matcher known = KNOWN_AS.matcher(EFFECTIVE_NOTE.matcher(text).replaceAll("").strip());
            if (known.matches() && !entries.isEmpty()) {
                Entry last = entries.get(entries.size() - 1);
                String alias = known.group(1).split(",|\\.\\s|\\.$", 2)[0].strip();
                if (!alias.isEmpty()) {
                    last.aliases.add(alias);
                    if (effective != null) {
                        last.remarks.add("Also known as " + alias + " effective " + effective);
                    }
                }
                continue;
            }
            if (!inner.strip().toLowerCase(Locale.ROOT).startsWith("<strong")
                    && !inner.strip().toLowerCase(Locale.ROOT).startsWith("<b")) {
                continue;
            }
            Entry entry = accommodation(inner, province);
            if (entry != null) {
                entry.listed = effective != null ? effective : defaultDate;
                entries.add(entry);
            }
        }
        StableIds ids = new StableIds("us-cuba-cpal-");
        Instant now = Instant.now();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Entry e : entries) {
            entities.add(
                    e.toEntity(
                            ids.next(e.name),
                            new SanctionsProgram(
                                    "CPAL",
                                    "Cuba Prohibited Accommodations List (31 CFR 515.210)",
                                    ListSource.US_STATE_CUBA),
                            now));
        }
        return entities;
    }

    private static Entry accommodation(String inner, String province) {
        String withoutNote = EFFECTIVE_HTML.matcher(inner).replaceAll("");
        List<String> bold = new ArrayList<>();
        Matcher s = STRONG.matcher(withoutNote);
        int lastEnd = 0;
        while (s.find()) {
            String b = clean(HtmlTables.text(s.group(2)));
            if (!b.isEmpty()) {
                bold.add(b);
            }
            lastEnd = s.end();
        }
        if (bold.isEmpty()) {
            return null;
        }
        Set<String> aliases = new LinkedHashSet<>();
        String first = bold.get(0);
        Matcher bracket = OPEN_BRACKET.matcher(first);
        String name = first;
        if (bracket.find()) {
            name = first.substring(0, bracket.start());
            String inside = ALIAS_MARK.matcher(bracket.group(1)).replaceFirst("");
            if (!unquote(inside).isEmpty()) {
                aliases.add(unquote(inside));
            }
        }
        name = name.replaceAll("[\\s,(]+$", "").strip();
        if (name.isEmpty()) {
            return null;
        }
        for (String b : bold.subList(1, bold.size())) {
            String alias = unquote(ALIAS_MARK.matcher(b).replaceFirst(""));
            if (!alias.isEmpty()) {
                aliases.add(alias);
            }
        }
        String rest = clean(HtmlTables.text(withoutNote.substring(lastEnd)));
        rest = rest.replaceFirst("^[\\s),]+", "").strip();
        Entry entry = new Entry(name);
        aliases.remove(name);
        entry.aliases.addAll(aliases);
        if (rest.endsWith("*")) {
            entry.remarks.add(
                    "Marketed as a casa but owned or controlled by the Cuban government; not an"
                            + " independent casa particular");
            rest = rest.substring(0, rest.length() - 1).strip();
        } else if (rest.endsWith("^")) {
            entry.remarks.add("A casa particular that meets the criteria for the list");
            rest = rest.substring(0, rest.length() - 1).strip();
        }
        rest = rest.replaceAll("[\\s.]+$", "");
        if (!rest.isEmpty()) {
            entry.address = new Address(null, null, province, null, "CU", rest);
        } else {
            entry.address = new Address(null, null, province, null, "CU", null);
        }
        return entry;
    }

    private static boolean isHeading(String inner) {
        String outside = STRONG.matcher(inner).replaceAll("");
        return inner.strip().toLowerCase(Locale.ROOT).startsWith("<strong")
                && HtmlTables.text(outside).isBlank();
    }

    /**
     * Returns the list part of a page: from the paragraph that says when the entries were listed to
     * the end of the article, so that the site's navigation is not read as entries.
     */
    private static String listPart(String html) {
        Matcher intro = INTRO.matcher(html);
        int start = intro.find() ? intro.start() : 0;
        int end = html.indexOf("</article>", start);
        return end < 0 ? html.substring(start) : html.substring(start, end);
    }

    private static LocalDate listedEffective(String body) {
        Matcher m = LISTED_EFFECTIVE.matcher(HtmlTables.text(body));
        return m.find() ? UsStateFtoProvider.date(m.group(1)) : null;
    }

    private static LocalDate effective(String text) {
        Matcher m = EFFECTIVE.matcher(text);
        LocalDate date = null;
        while (m.find()) {
            date = UsStateFtoProvider.date(m.group(1));
        }
        return date;
    }

    private static String clean(String s) {
        return s.replace('\u00a0', ' ').replaceAll("\\s+", " ").strip();
    }

    private static String unquote(String s) {
        return s.replaceAll("^[\\s\"“”]+|[\\s\"“”.,)]+$", "").strip();
    }

    /** One list entry while the page is read. */
    private static final class Entry {
        private final String name;
        private final Set<String> aliases = new LinkedHashSet<>();
        private final List<String> remarks = new ArrayList<>();
        private LocalDate listed;
        private Address address;

        Entry(String name) {
            this.name = name;
        }

        SanctionedEntity toEntity(String id, SanctionsProgram program, Instant now) {
            List<NameInfo> names = new ArrayList<>();
            for (String alias : aliases) {
                if (!alias.equals(name)) {
                    names.add(
                            new NameInfo(alias, null, null, null, null, NameType.AKA, null, null));
                }
            }
            return new SanctionedEntity(
                    id,
                    EntityType.ORGANIZATION,
                    ListSource.US_STATE_CUBA,
                    new NameInfo(
                            name,
                            null,
                            null,
                            null,
                            null,
                            NameType.PRIMARY,
                            NameStrength.STRONG,
                            null),
                    names,
                    address == null ? List.of() : List.of(address),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    remarks.isEmpty() ? null : String.join("\n", remarks),
                    List.of(program),
                    listed == null ? null : listed.atStartOfDay(ZoneOffset.UTC).toInstant(),
                    now,
                    Set.of(RiskTopic.SANCTION),
                    List.of());
        }
    }
}
