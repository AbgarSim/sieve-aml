package dev.sieve.ingest.ee;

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
import dev.sieve.core.model.ScriptType;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.DebarmentNames;
import dev.sieve.ingest.HtmlTables;
import dev.sieve.ingest.HttpClientFactory;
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
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the subjects of Estonia's national sanctions: the people the Minister of Foreign Affairs
 * has designated under the sanctions of the Government of the Republic (International Sanctions
 * Act, section 27).
 *
 * <p>The Ministry of Foreign Affairs publishes one page of subjects for each Government sanction
 * that names people: the situation in Belarus (entry ban), human rights (entry ban), and Estonia's
 * security and the actions of the Russian Federation in Ukraine (asset freeze and entry ban). The
 * other Government sanctions are bans on trade or services and name no one. The Belarus page lists
 * its subjects in an HTML list; the other two number them in paragraphs, under the directive that
 * designated them.
 *
 * <p>A subject is written as {@code Given FAMILY (other spellings)} or {@code FAMILY, Given (also
 * FAMILY, Given; ...)}. Names in brackets after the name, and a spelling in brackets inside it
 * ({@code Hryhory (Grigory) ...}), become aliases; Cyrillic spellings come as their own aliases.
 * The directive that designated a subject becomes its listing reason. Every subject is a person.
 * Ids are {@code ee-mfa-} plus a hash of the sanction and the name.
 *
 * <p>The site refuses GitHub's cloud runners, so this list is fetched by the Blocked sources
 * workflow on the project's own runner.
 *
 * @see <a
 *     href="https://www.vm.ee/en/activity/international-sanctions/sanctions-government-republic-estonia">Sanctions
 *     of the Government of the Republic of Estonia</a>
 */
public final class EeInternationalSanctionsProvider extends AbstractListProvider {

    private static final String SITE = "https://www.vm.ee";

    /** One Government sanction's page of subjects. */
    record Page(String path, String code, String measures) {}

    static final List<Page> PAGES =
            List.of(
                    new Page(
                            "/en/sanctions-government-republic-view-situation-belarus",
                            "EE-BELARUS",
                            "Prohibition on entry to Estonia"),
                    new Page(
                            "/en/list-subjects-sanction-government-republic-ensure-following-human-rights",
                            "EE-HUMAN-RIGHTS",
                            "Prohibition on entry to Estonia"),
                    new Page(
                            "/en/list-subjects-sanction-government-republic-protect-estonias-security-and-interests-and-against",
                            "EE-RUSSIA-UKRAINE",
                            "Funds and economic resources frozen; prohibition on entry to"
                                    + " Estonia"));

    private static final Pattern TITLE =
            Pattern.compile("<h1\\b[^>]*>(.*?)</h1>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern BLOCK =
            Pattern.compile(
                    "<div class=\"[^\"]*field--name-field-text-section-content[^\"]*\">(.*?)</div>",
                    Pattern.DOTALL);
    private static final Pattern LIST_ITEM =
            Pattern.compile("<li\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final String ITEM_MARK = "\u2063";
    private static final Pattern NUMBERED = Pattern.compile("^\\d+\\.\\s*");
    private static final Pattern DIRECTIVE =
            Pattern.compile("(?i)^According to\\s+(directive.*?)\\s*:?$");
    private static final Pattern ALSO = Pattern.compile("(?i)^also\\s+");
    private static final Pattern CAPS = Pattern.compile("^[\\p{Lu}][\\p{Lu}'’-]+$");

    private final URI site;
    private volatile List<byte[]> laterPages = List.of();

    /** Creates a provider that reads the Ministry of Foreign Affairs' pages. */
    public EeInternationalSanctionsProvider() {
        this(URI.create(SITE), null);
    }

    /**
     * Creates a provider with a custom site root and HTTP client (for testing).
     *
     * @param site the site root, without a trailing slash
     * @param httpClient the HTTP client to use, or {@code null} for the default
     */
    public EeInternationalSanctionsProvider(URI site, HttpClient httpClient) {
        super(
                ListSource.EE_INTERNATIONAL_SANCTIONS,
                URI.create(site + PAGES.get(0).path()),
                "text/html",
                httpClient == null
                        ? HttpClientFactory.createTrustAllClient(Duration.ofSeconds(30))
                        : httpClient,
                Duration.ofSeconds(60));
        this.site = site;
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        List<byte[]> pages = new ArrayList<>();
        for (Page page : PAGES.subList(1, PAGES.size())) {
            URI uri = URI.create(site + page.path());
            HttpResponse<byte[]> response =
                    client.send(
                            HttpRequest.newBuilder()
                                    .uri(uri)
                                    .timeout(Duration.ofSeconds(60))
                                    .header("Accept", "text/html")
                                    .header("User-Agent", "sieve-aml/1.0")
                                    .GET()
                                    .build(),
                            HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                throw new IOException(
                        "Estonian sanctions page download failed [uri="
                                + uri
                                + ", status="
                                + response.statusCode()
                                + "]");
            }
            pages.add(response.body());
        }
        laterPages = pages;
        return builder.GET().build();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        List<byte[]> bodies = new ArrayList<>();
        bodies.add(responseBody);
        bodies.addAll(laterPages);
        StableIds ids = new StableIds("ee-mfa-");
        List<SanctionedEntity> entities = new ArrayList<>();
        for (int i = 0; i < bodies.size() && i < PAGES.size(); i++) {
            List<SanctionedEntity> found =
                    parsePage(new String(bodies.get(i), StandardCharsets.UTF_8), PAGES.get(i), ids);
            if (found.isEmpty()) {
                throw new ListIngestionException(
                        "Estonian sanctions page lists no subjects; the page changed [path="
                                + PAGES.get(i).path()
                                + "]",
                        ListSource.EE_INTERNATIONAL_SANCTIONS);
            }
            entities.addAll(found);
        }
        return entities;
    }

    /**
     * Reads the subjects of one sanction's page.
     *
     * @param html the page
     * @param page which sanction the page is for
     * @param ids the id builder of this read
     * @return the subjects in page order
     */
    static List<SanctionedEntity> parsePage(String html, Page page, StableIds ids) {
        Matcher title = TITLE.matcher(html);
        String sanction = title.find() ? HtmlTables.text(title.group(1)) : page.code();
        SanctionsProgram program =
                new SanctionsProgram(page.code(), sanction, ListSource.EE_INTERNATIONAL_SANCTIONS);
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher block = BLOCK.matcher(html);
        while (block.find()) {
            String marked = LIST_ITEM.matcher(block.group(1)).replaceAll("<br>" + ITEM_MARK);
            String directive = null;
            for (String line : HtmlTables.lines(marked)) {
                boolean item = line.startsWith(ITEM_MARK);
                String text = line.replace(ITEM_MARK, "").strip();
                Matcher designation = DIRECTIVE.matcher(text);
                if (designation.matches()) {
                    directive = capitalise(designation.group(1));
                    continue;
                }
                Matcher number = NUMBERED.matcher(text);
                if (!item && !number.lookingAt()) {
                    continue;
                }
                String entry = number.lookingAt() ? text.substring(number.end()) : text;
                SanctionedEntity entity = subject(entry, page, program, directive, ids);
                if (entity != null) {
                    entities.add(entity);
                }
            }
        }
        return entities;
    }

    private static SanctionedEntity subject(
            String text, Page page, SanctionsProgram program, String directive, StableIds ids) {
        Parsed parsed = parse(text);
        if (parsed.primary().isEmpty()) {
            return null;
        }
        List<NameInfo> aliases = new ArrayList<>();
        for (String alias : parsed.aliases()) {
            aliases.add(DebarmentNames.alias(alias));
        }
        String[] parts = split(parsed.primary());
        NameInfo primary =
                new NameInfo(
                        parsed.primary(),
                        parts[0],
                        parts[1],
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        ScriptType.LATIN);
        String remarks =
                page.measures() + (text.equals(parsed.primary()) ? "" : "\nAs published: " + text);
        return new SanctionedEntity(
                        ids.next(page.code(), parsed.primary()),
                        EntityType.INDIVIDUAL,
                        ListSource.EE_INTERNATIONAL_SANCTIONS,
                        primary,
                        aliases,
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        remarks,
                        List.of(program),
                        null,
                        Instant.now(),
                        Set.of(RiskTopic.SANCTION),
                        List.of())
                .withListingReasons(directive == null ? List.of() : List.of(directive))
                .withLinks(
                        List.of(
                                new EntityLink(
                                        SITE + page.path(),
                                        program.name(),
                                        LinkKind.SOURCE_PAGE,
                                        null)));
    }

    /**
     * A subject's name and other spellings.
     *
     * @param primary the name with its brackets taken out
     * @param aliases the other spellings, in the order written
     */
    record Parsed(String primary, List<String> aliases) {}

    /**
     * Splits a subject's text into the name and its other spellings.
     *
     * @param text the subject as written, without its number
     * @return the parts
     */
    static Parsed parse(String text) {
        StringBuilder primary = new StringBuilder();
        List<String[]> inline = new ArrayList<>();
        List<String> aliases = new ArrayList<>();
        int i = 0;
        while (i < text.length()) {
            int open = text.indexOf('(', i);
            if (open < 0) {
                primary.append(text, i, text.length());
                break;
            }
            int close = text.indexOf(')', open);
            if (close < 0) {
                primary.append(text, i, text.length());
                break;
            }
            primary.append(text, i, open);
            String note = text.substring(open + 1, close).strip();
            boolean atEnd = text.substring(close + 1).isBlank();
            String before = primary.toString().strip();
            int space = before.lastIndexOf(' ');
            String lastWord = before.substring(space + 1);
            if (!atEnd && !note.contains(" ") && !lastWord.isEmpty()) {
                inline.add(new String[] {lastWord, note});
            } else {
                for (String part : ALSO.matcher(note).replaceFirst("").split("\\s*;\\s*")) {
                    if (DebarmentNames.script(part) != ScriptType.LATIN) {
                        aliases.addAll(List.of(part.split("\\s*,\\s*")));
                    } else {
                        aliases.add(part);
                    }
                }
            }
            primary.append(' ');
            i = close + 1;
        }
        String name = primary.toString().replace('\u00a0', ' ').replaceAll("\\s+", " ").strip();
        List<String> all = new ArrayList<>();
        for (String[] variant : inline) {
            all.add(name.replaceFirst(Pattern.quote(variant[0]), variant[1]));
        }
        all.addAll(aliases);
        List<String> distinct = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        seen.add(name.toLowerCase(Locale.ROOT));
        for (String alias : all) {
            String a = alias.replace('\u00a0', ' ').replaceAll("\\s+", " ").strip();
            if (!a.isEmpty() && seen.add(a.toLowerCase(Locale.ROOT))) {
                distinct.add(a);
            }
        }
        return new Parsed(name, distinct);
    }

    /**
     * Splits a Latin name into given and family names: {@code FAMILY, Given}, or the capitalised
     * family name after the given names.
     *
     * @param name the name
     * @return given names and family name; either may be {@code null}
     */
    static String[] split(String name) {
        int comma = name.indexOf(',');
        if (comma > 0) {
            return new String[] {
                name.substring(comma + 1).strip(), name.substring(0, comma).strip()
            };
        }
        String[] tokens = name.split(" ");
        int first = tokens.length;
        while (first > 0 && CAPS.matcher(tokens[first - 1]).matches()) {
            first--;
        }
        if (first == tokens.length || first == 0) {
            return new String[] {null, null};
        }
        return new String[] {
            String.join(" ", List.of(tokens).subList(0, first)),
            String.join(" ", List.of(tokens).subList(first, tokens.length))
        };
    }

    private static String capitalise(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
