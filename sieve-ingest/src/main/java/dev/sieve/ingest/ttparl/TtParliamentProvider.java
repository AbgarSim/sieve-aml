package dev.sieve.ingest.ttparl;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityImage;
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
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the members of the Parliament of Trinidad and Tobago (House of Representatives and
 * Senate) from the Parliament's "Find Members" list, as politically exposed persons.
 *
 * <p>Without a query the list shows the current (13th Republican) Parliament, ten members a page
 * ({@code /members/find-members/page/2/}, ...); the provider reads the first page, then every page
 * up to the last one it links to. Each row gives the name with its style ("Senator the Honourable
 * ...", "... , MP"), the party, the constituency for elected members and whether the member is
 * current or former (temporary senators who have left). Styles are removed from the name and kept
 * to tell senators from representatives. Ids are {@code tt-mp-} plus the member's page slug. Tagged
 * {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://www.ttparliament.org/members/find-members/">Parliament of Trinidad and
 *     Tobago, find members</a>
 */
public final class TtParliamentProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.ttparliament.org/members/find-members/";
    private static final int MAX_PAGES = 60;
    private static final Pattern PAGE = Pattern.compile("/find-members/page/(\\d+)/\"");
    private static final Pattern ROW =
            Pattern.compile(
                    "<a href=\"https?://www\\.ttparliament\\.org/members/member/([a-z0-9-]+)/?\">"
                            + "\\s*<div class=\"member_row\">(.*?)</a>",
                    Pattern.DOTALL);
    private static final Pattern IMAGE =
            Pattern.compile("<img\\b[^>]*?\\bsrc=\"(https://[^\"]+)\"");
    private static final Pattern NAME =
            Pattern.compile(
                    "<div class=\"member_name\">(.*?)(?:<span[^>]*>(.*?)</span>)?\\s*</div>");
    private static final Pattern FIELD =
            Pattern.compile(
                    "<div class=\"(member_affiliation|member_constituency|current_status)"
                            + "[^\"]*\">(.*?)</div>",
                    Pattern.DOTALL);
    private static final Pattern STYLE =
            Pattern.compile(
                    "^(?:(?:Senator|the|The|Honourable|Hon\\.?|Dr\\.?|Mr\\.?|Mrs\\.?|Ms\\.?|Prof\\.?"
                            + "|Rev\\.?)\\s+)+");
    private static final Pattern SUFFIX = Pattern.compile("(?:\\s*,?\\s+(?:MP|SC))+$");

    private volatile List<String> otherPages = List.of();

    /** Creates a provider that reads the Parliament's member list. */
    public TtParliamentProvider() {
        super(ListSource.TT_PARLIAMENT, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the member list
     * @param httpClient the HTTP client to use
     */
    public TtParliamentProvider(URI uri, HttpClient httpClient) {
        super(ListSource.TT_PARLIAMENT, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        int last = lastPage(get(client, sourceUri()));
        List<String> pages = new ArrayList<>();
        for (int p = 2; p <= Math.min(last, MAX_PAGES); p++) {
            pages.add(get(client, sourceUri().resolve("page/" + p + "/")));
        }
        log.info("Trinidad and Tobago Parliament pages fetched [pages={}]", pages.size() + 1);
        otherPages = pages;
        return builder.uri(sourceUri()).GET().build();
    }

    /**
     * Returns the number of the last page that a member list page links to.
     *
     * @param html a member list page
     * @return the last page number, 1 when the page links to no other page
     */
    static int lastPage(String html) {
        int last = 1;
        Matcher m = PAGE.matcher(html);
        while (m.find()) {
            last = Math.max(last, Integer.parseInt(m.group(1)));
        }
        return last;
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
                    "Trinidad and Tobago member page failed [uri="
                            + uri
                            + ", status="
                            + r.statusCode()
                            + "]");
        }
        return new String(r.body(), StandardCharsets.UTF_8);
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<String> pages = new ArrayList<>();
        pages.add(new String(body, StandardCharsets.UTF_8));
        pages.addAll(otherPages);
        return parse(pages);
    }

    /**
     * Builds the entities from the member list pages.
     *
     * @param pages the pages' HTML
     * @return one entity per member, each once
     * @throws ListIngestionException if the pages list no members
     */
    static List<SanctionedEntity> parse(List<String> pages) throws ListIngestionException {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (String page : pages) {
            Matcher row = ROW.matcher(page);
            while (row.find()) {
                String slug = row.group(1);
                String html = row.group(2);
                Matcher n = NAME.matcher(html);
                if (!n.find() || !seen.add(slug)) {
                    continue;
                }
                String styled = HtmlTables.text(n.group(1));
                String name = name(styled);
                if (name.isEmpty()) {
                    continue;
                }
                String note = n.group(2) == null ? "" : HtmlTables.text(n.group(2));
                String party = "";
                String constituency = "";
                String status = "";
                Matcher f = FIELD.matcher(html);
                while (f.find()) {
                    String v = HtmlTables.text(f.group(2));
                    switch (f.group(1)) {
                        case "member_affiliation" -> party = v;
                        case "member_constituency" -> constituency = v;
                        case "current_status" -> status = v;
                        default -> {}
                    }
                }
                StringBuilder role =
                        new StringBuilder(
                                styled.startsWith("Senator")
                                        ? "Senator, Parliament of Trinidad and Tobago"
                                        : "Member of the House of Representatives of Trinidad"
                                                + " and Tobago");
                if (!note.isEmpty()) {
                    role.append(' ').append(note);
                }
                if (!constituency.isEmpty()) {
                    role.append("; constituency: ").append(constituency);
                }
                if (!party.isEmpty()) {
                    role.append("; party: ").append(party);
                }
                if (!status.isEmpty()) {
                    role.append("; ").append(status.toLowerCase(java.util.Locale.ROOT));
                }
                Matcher img = IMAGE.matcher(html);
                entities.add(
                        entity(
                                "tt-mp-" + slug,
                                name,
                                role.toString(),
                                img.find() ? img.group(1) : null));
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Trinidad and Tobago member list had no members; the page changed",
                    ListSource.TT_PARLIAMENT);
        }
        return entities;
    }

    /**
     * Removes styles and post-nominals from a listed name.
     *
     * @param styled the name as on the page, such as "Senator the Honourable Phillip Alexander"
     * @return the name alone
     */
    static String name(String styled) {
        String s = STYLE.matcher(styled.strip()).replaceAll("");
        return SUFFIX.matcher(s).replaceAll("").strip();
    }

    private static SanctionedEntity entity(String id, String name, String remarks, String image) {
        SanctionedEntity entity =
                new SanctionedEntity(
                        id,
                        EntityType.INDIVIDUAL,
                        ListSource.TT_PARLIAMENT,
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
                        List.of("TT"),
                        List.of(),
                        List.of(),
                        List.of(),
                        remarks,
                        List.of(
                                new SanctionsProgram(
                                        "TT-PARLIAMENT",
                                        "Member of the Parliament of Trinidad and Tobago",
                                        ListSource.TT_PARLIAMENT)),
                        null,
                        Instant.now(),
                        Set.of(RiskTopic.PEP),
                        List.of());
        if (image == null) {
            return entity;
        }
        return entity.withImages(
                List.of(
                        new EntityImage(
                                image,
                                null,
                                "https://www.ttparliament.org/members/find-members/",
                                "Parliament of the Republic of Trinidad and Tobago",
                                null)));
    }
}
