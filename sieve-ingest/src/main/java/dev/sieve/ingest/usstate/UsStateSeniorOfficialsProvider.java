package dev.sieve.ingest.usstate;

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
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the U.S. Department of State's biographies collection: the Department's senior officials
 * and envoys, as politically exposed persons.
 *
 * <p>The collection is a paged HTML list (ten people a page, "/page/2/" and on). Each item links a
 * biography page, gives the name as "Last, First" (with a suffix such as "Sr." or an honorific such
 * as "Dr." or "Ambassador" before the given name) and one or two descriptions: the position and,
 * for most, the bureau or office. The first page is read for the number of pages and the rest are
 * read while the request is built. Ids are {@code us-state-bio-} plus the biography's address slug.
 * Records are tagged {@link RiskTopic#PEP}.
 *
 * @see <a href="https://www.state.gov/biographies-list/">U.S. Department of State: Biographies</a>
 */
public final class UsStateSeniorOfficialsProvider extends AbstractListProvider {

    /** The first page of the State Department's biographies collection. */
    public static final String DEFAULT_URL = "https://www.state.gov/biographies-list/";

    private static final int MAX_PAGES = 100;
    private static final SanctionsProgram PROGRAM =
            new SanctionsProgram(
                    "US-STATE-OFFICIAL",
                    "U.S. Department of State senior official",
                    ListSource.US_STATE_SENIOR_OFFICIALS);
    private static final Pattern ITEM =
            Pattern.compile(
                    "<li class=\"collection-result collection-result--biography.*?</li>",
                    Pattern.DOTALL);
    private static final Pattern LINK =
            Pattern.compile("href=\"(https://www\\.state\\.gov/biographies/([^\"/]+)/?)\"");
    private static final Pattern NAME =
            Pattern.compile("biography-collection__line-spacing\">(.*?)</span>", Pattern.DOTALL);
    private static final Pattern DESCRIPTION =
            Pattern.compile("biography-collection__description\">(.*?)</span>", Pattern.DOTALL);
    private static final Pattern PAGE = Pattern.compile("biographies-list/page/(\\d+)/");
    private static final Set<String> HONORIFICS =
            Set.of("DR", "AMBASSADOR", "RABBI", "HON", "THE HONORABLE", "GENERAL", "ADMIRAL");
    private static final Set<String> SUFFIXES = Set.of("JR", "SR", "II", "III", "IV");

    private volatile List<byte[]> laterPages = List.of();

    /** Creates a provider that reads the State Department's biographies collection. */
    public UsStateSeniorOfficialsProvider() {
        super(ListSource.US_STATE_SENIOR_OFFICIALS, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the first page of the collection
     * @param httpClient the HTTP client to use
     */
    public UsStateSeniorOfficialsProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.US_STATE_SENIOR_OFFICIALS,
                uri,
                "text/html",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        int last = lastPage(new String(get(client, sourceUri()), StandardCharsets.UTF_8));
        List<byte[]> pages = new ArrayList<>();
        for (int page = 2; page <= Math.min(last, MAX_PAGES); page++) {
            pages.add(get(client, sourceUri().resolve("page/" + page + "/")));
        }
        laterPages = pages;
        return builder.GET().build();
    }

    private static byte[] get(HttpClient client, URI uri) throws IOException, InterruptedException {
        HttpResponse<byte[]> response =
                client.send(
                        HttpRequest.newBuilder(uri)
                                .timeout(Duration.ofSeconds(60))
                                .header("Accept", "text/html")
                                .header("User-Agent", "sieve-aml/1.0")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) {
            throw new IOException(
                    "State Department biographies page failed [status="
                            + response.statusCode()
                            + ", uri="
                            + uri
                            + "]");
        }
        return response.body();
    }

    /** The highest page number the pagination links, or 1 when there is none. */
    static int lastPage(String html) {
        int last = 1;
        Matcher m = PAGE.matcher(html);
        while (m.find()) {
            last = Math.max(last, Integer.parseInt(m.group(1)));
        }
        return last;
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<byte[]> pages = new ArrayList<>();
        pages.add(body);
        pages.addAll(laterPages);
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Instant now = Instant.now();
        for (byte[] page : pages) {
            Matcher item = ITEM.matcher(new String(page, StandardCharsets.UTF_8));
            while (item.find()) {
                SanctionedEntity entity = entity(item.group(), now);
                if (entity != null && seen.add(entity.id())) {
                    entities.add(entity);
                }
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "The State Department biographies collection has no people; the page changed",
                    ListSource.US_STATE_SENIOR_OFFICIALS);
        }
        log.info(
                "Parsed State Department biographies [pages={}, people={}]",
                pages.size(),
                entities.size());
        return entities;
    }

    private static SanctionedEntity entity(String item, Instant now) {
        Matcher link = LINK.matcher(item);
        Matcher nameCell = NAME.matcher(item);
        if (!link.find() || !nameCell.find()) {
            return null;
        }
        NameInfo name = name(HtmlTables.text(nameCell.group(1)));
        if (name == null) {
            return null;
        }
        List<String> descriptions = new ArrayList<>();
        Matcher d = DESCRIPTION.matcher(item);
        while (d.find()) {
            String text = HtmlTables.text(d.group(1));
            if (!text.isEmpty()) {
                descriptions.add(text);
            }
        }
        String role = descriptions.isEmpty() ? null : String.join(", ", descriptions);
        return new SanctionedEntity(
                        "us-state-bio-" + link.group(2).toLowerCase(Locale.ROOT),
                        EntityType.INDIVIDUAL,
                        ListSource.US_STATE_SENIOR_OFFICIALS,
                        name,
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of("US"),
                        List.of(),
                        List.of(),
                        List.of(),
                        role,
                        List.of(PROGRAM),
                        null,
                        now,
                        Set.of(RiskTopic.PEP),
                        List.of())
                .withLinks(
                        List.of(
                                new EntityLink(
                                        link.group(1),
                                        name.fullName(),
                                        LinkKind.SOURCE_PAGE,
                                        null)));
    }

    /**
     * Reads a collection name written "Last, First", "Last, Dr. First" or "Last, Sr., First".
     *
     * @param listed the name as listed
     * @return the name, or {@code null} when it is blank
     */
    static NameInfo name(String listed) {
        String text = listed.strip();
        if (text.isEmpty()) {
            return null;
        }
        String[] parts = text.split("\\s*,\\s*");
        if (parts.length < 2) {
            return new NameInfo(
                    text,
                    null,
                    null,
                    null,
                    null,
                    NameType.PRIMARY,
                    NameStrength.STRONG,
                    DebarmentNames.script(text));
        }
        String family = parts[0];
        String suffix = null;
        StringBuilder given = new StringBuilder();
        for (int i = 1; i < parts.length; i++) {
            if (SUFFIXES.contains(norm(parts[i]))) {
                suffix = parts[i];
            } else {
                given.append(given.isEmpty() ? "" : " ").append(parts[i]);
            }
        }
        List<String> titles = new ArrayList<>();
        String[] tokens = given.toString().split("\\s+");
        int start = 0;
        while (start < tokens.length - 1 && HONORIFICS.contains(norm(tokens[start]))) {
            titles.add(tokens[start]);
            start++;
        }
        String givenNames = String.join(" ", List.of(tokens).subList(start, tokens.length));
        String full = givenNames + " " + family + (suffix == null ? "" : " " + suffix);
        return new NameInfo(
                full,
                givenNames.isEmpty() ? null : givenNames,
                family,
                null,
                titles.isEmpty() ? null : String.join(" ", titles),
                NameType.PRIMARY,
                NameStrength.STRONG,
                DebarmentNames.script(full));
    }

    private static String norm(String token) {
        return token.strip().toUpperCase(Locale.ROOT).replace(".", "");
    }
}
