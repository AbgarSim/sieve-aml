package dev.sieve.ingest.cnnpc;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Gender;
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
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the deputies to the 14th National People's Congress of China from the NPC's list of
 * deputies by delegation, as politically exposed persons.
 *
 * <p>The index page ({@code 代表名单}) links one page per delegation: the provinces, autonomous regions
 * and municipalities, Hong Kong, Macao, Taiwan and the People's Liberation Army and Armed Police.
 * The provider reads the index, then each delegation page it links to. A delegation page gives the
 * delegation and its size ("北京(54名)") and one entry per deputy: the name, with "(女)" after the
 * names of women and, for some deputies, the ethnic group in the same brackets. The name is kept in
 * Chinese script, with the spaces the page puts inside two-character names removed; "女" gives the
 * gender. The ethnic group is not kept. The page has no ids, so ids are {@code cn-npc-} plus a hash
 * of the delegation and the name. Tagged {@link RiskTopic#PEP}, so the public site does not publish
 * these records. The term number is part of the URL ({@code dbmd14}) and changes with the next
 * Congress.
 *
 * @see <a href="http://www.npc.gov.cn/npc/c191/dbmd/dbmd14/">中国人大网: 第十四届全国人民代表大会代表名单</a>
 */
public final class CnNpcDeputiesProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "http://www.npc.gov.cn/npc/c191/dbmd/dbmd14/";
    private static final int MAX_PAGES = 60;
    private static final Pattern LINK =
            Pattern.compile(
                    "<div class=\"md_zi2?\">\\s*<a href=\"(/npc/c191/dbmd/dbmd14/[a-z0-9]+/)\""
                            + "[^>]*>([^<]+)</a>");
    private static final Pattern HEADER =
            Pattern.compile("<div class=\"nav_bt2\">\\s*([^<(（]+?)\\s*[(（](\\d+)名[)）]\\s*</div>");
    private static final Pattern DEPUTY =
            Pattern.compile("<div class=\"md_zi\">(.*?)</div>", Pattern.DOTALL);
    private static final Pattern NOTE = Pattern.compile("<span>\\s*[(（]([^)）]*)[)）]\\s*</span>");
    private static final Pattern NOTE_PART = Pattern.compile("[,，、]");

    /**
     * One delegation page as fetched.
     *
     * @param delegation the delegation's name as the index gives it
     * @param html the page
     */
    record Page(String delegation, String html) {

        Page {
            Objects.requireNonNull(delegation, "delegation must not be null");
            Objects.requireNonNull(html, "html must not be null");
        }
    }

    /**
     * One delegation link on the index.
     *
     * @param delegation the delegation's name
     * @param path the page's path on the site
     */
    record Delegation(String delegation, String path) {

        Delegation {
            Objects.requireNonNull(delegation, "delegation must not be null");
            Objects.requireNonNull(path, "path must not be null");
        }
    }

    private volatile List<Page> pages = List.of();

    /** Creates a provider that reads the NPC's list of deputies by delegation. */
    public CnNpcDeputiesProvider() {
        super(ListSource.CN_NPC_DEPUTIES, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the index of delegations
     * @param httpClient the HTTP client to use
     */
    public CnNpcDeputiesProvider(URI uri, HttpClient httpClient) {
        super(ListSource.CN_NPC_DEPUTIES, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        List<Delegation> links = delegations(get(client, sourceUri()));
        List<Page> fetched = new ArrayList<>();
        for (Delegation d : links.subList(0, Math.min(links.size(), MAX_PAGES))) {
            fetched.add(new Page(d.delegation(), get(client, sourceUri().resolve(d.path()))));
        }
        log.info("China NPC delegation pages fetched [pages={}]", fetched.size());
        pages = fetched;
        return builder.uri(sourceUri()).GET().build();
    }

    private static String get(HttpClient client, URI uri) throws IOException, InterruptedException {
        HttpResponse<byte[]> r =
                client.send(
                        HttpRequest.newBuilder(uri)
                                .timeout(Duration.ofSeconds(60))
                                .header("User-Agent", "sieve-aml/1.0")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (r.statusCode() != 200) {
            throw new IOException(
                    "China NPC page failed [uri=" + uri + ", status=" + r.statusCode() + "]");
        }
        return new String(r.body(), StandardCharsets.UTF_8);
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<Page> read = pages;
        if (read.isEmpty()) {
            throw new ListIngestionException(
                    "China NPC index linked no delegation pages; the page changed",
                    ListSource.CN_NPC_DEPUTIES);
        }
        for (Page p : read) {
            Matcher h = HEADER.matcher(p.html());
            long found = DEPUTY.matcher(p.html()).results().count();
            if (h.find() && Integer.parseInt(h.group(2)) != found) {
                log.warn(
                        "China NPC delegation size differs from the page's count"
                                + " [delegation={}, stated={}, read={}]",
                        p.delegation(),
                        h.group(2),
                        found);
            }
        }
        return parse(read);
    }

    /**
     * Reads the delegation links from the index page.
     *
     * @param html the index page
     * @return the delegations in page order, each once
     */
    static List<Delegation> delegations(String html) {
        Set<String> seen = new LinkedHashSet<>();
        List<Delegation> out = new ArrayList<>();
        Matcher m = LINK.matcher(html);
        while (m.find()) {
            if (seen.add(m.group(1))) {
                out.add(new Delegation(HtmlTables.text(m.group(2)).strip(), m.group(1)));
            }
        }
        return out;
    }

    /**
     * Builds the entities from the delegation pages.
     *
     * @param pages the delegation pages
     * @return one entity per deputy entry
     * @throws ListIngestionException if the pages name no deputies
     */
    static List<SanctionedEntity> parse(List<Page> pages) throws ListIngestionException {
        StableIds ids = new StableIds("cn-npc-");
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Page page : pages) {
            Matcher h = HEADER.matcher(page.html());
            String delegation = h.find() ? h.group(1).strip() : page.delegation();
            Matcher d = DEPUTY.matcher(page.html());
            while (d.find()) {
                String entry = d.group(1);
                boolean female = false;
                Matcher note = NOTE.matcher(entry);
                if (note.find()) {
                    for (String part : NOTE_PART.split(note.group(1))) {
                        if (part.strip().equals("女")) {
                            female = true;
                        }
                    }
                }
                String name =
                        HtmlTables.text(NOTE.matcher(entry).replaceAll(""))
                                .replaceAll("[\\s\\p{Z}]+", "");
                if (name.isEmpty()) {
                    continue;
                }
                SanctionedEntity entity =
                        new SanctionedEntity(
                                ids.next(delegation, name),
                                EntityType.INDIVIDUAL,
                                ListSource.CN_NPC_DEPUTIES,
                                new NameInfo(
                                        name,
                                        null,
                                        null,
                                        null,
                                        null,
                                        NameType.PRIMARY,
                                        NameStrength.STRONG,
                                        ScriptType.CJK),
                                List.of(),
                                List.of(),
                                List.of(),
                                List.of("CN"),
                                List.of(),
                                List.of(),
                                List.of(),
                                "Deputy to the 14th National People's Congress of China"
                                        + " (第十四届全国人民代表大会代表); delegation: "
                                        + delegation,
                                List.of(
                                        new SanctionsProgram(
                                                "CN-NPC-14",
                                                "Deputy to the 14th National People's Congress",
                                                ListSource.CN_NPC_DEPUTIES)),
                                null,
                                Instant.now(),
                                Set.of(RiskTopic.PEP),
                                List.of());
                entities.add(female ? entity.withGender(Gender.FEMALE) : entity);
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "China NPC delegation pages named no deputies; the pages changed",
                    ListSource.CN_NPC_DEPUTIES);
        }
        return entities;
    }
}
