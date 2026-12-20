package dev.sieve.ingest.usdea;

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
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the U.S. Drug Enforcement Administration's fugitives list.
 *
 * <p>DEA's "All Fugitives" page lists ten fugitives a page ({@code ?page=1} and on) and states the
 * total ("508 Results"). Each teaser links the fugitive's page and gives the name and the alleged
 * federal violations. The first page is read for the total and the other pages are read while the
 * request is built. The fugitive pages themselves (physical description, year of birth, NCIC
 * number) are not read. Ids are {@code us-dea-} plus the fugitive page's address slug. Records are
 * tagged {@link RiskTopic#WANTED}.
 *
 * @see <a href="https://www.dea.gov/fugitives/all">DEA: All Fugitives</a>
 */
public final class UsDeaFugitivesProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.dea.gov/fugitives/all";
    private static final String SITE = "https://www.dea.gov";
    private static final int PAGE_SIZE = 10;
    private static final int MAX_PAGES = 200;
    private static final SanctionsProgram PROGRAM =
            new SanctionsProgram("US-DEA-FUGITIVE", "DEA fugitive", ListSource.US_DEA_FUGITIVES);
    private static final Pattern TOTAL = Pattern.compile("<strong>([\\d,]+)</strong>\\s*Results");
    private static final Pattern TEASER =
            Pattern.compile(
                    "<h3 class=\"teaser__heading\">\\s*<a href=\"(/fugitives/([^\"/?#]+))\">(.*?)</a>"
                            + "\\s*</h3>\\s*<div class=\"teaser__text[^\"]*\">(.*?)</div>",
                    Pattern.DOTALL);
    private static final Pattern WANTED_FOR =
            Pattern.compile(
                    "^Wanted for the following alleged federal violations:\\s*",
                    Pattern.CASE_INSENSITIVE);

    private volatile List<byte[]> laterPages = List.of();

    /** Creates a provider that reads DEA's fugitives list. */
    public UsDeaFugitivesProvider() {
        super(ListSource.US_DEA_FUGITIVES, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the first page of the list
     * @param httpClient the HTTP client to use
     */
    public UsDeaFugitivesProvider(URI uri, HttpClient httpClient) {
        super(ListSource.US_DEA_FUGITIVES, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        int pages = pageCount(new String(get(client, sourceUri()), StandardCharsets.UTF_8));
        List<byte[]> later = new ArrayList<>();
        for (int page = 1; page < Math.min(pages, MAX_PAGES); page++) {
            later.add(get(client, URI.create(sourceUri() + "?page=" + page)));
        }
        laterPages = later;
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
                    "DEA fugitives page failed [status="
                            + response.statusCode()
                            + ", uri="
                            + uri
                            + "]");
        }
        return response.body();
    }

    /** The number of pages the stated total fills, or 1 when no total is stated. */
    static int pageCount(String html) {
        Matcher m = TOTAL.matcher(html);
        if (!m.find()) {
            return 1;
        }
        int total = Integer.parseInt(m.group(1).replace(",", ""));
        return Math.max(1, (total + PAGE_SIZE - 1) / PAGE_SIZE);
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<byte[]> pages = new ArrayList<>();
        pages.add(body);
        pages.addAll(laterPages);
        Set<String> seen = new HashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Instant now = Instant.now();
        for (byte[] page : pages) {
            Matcher m = TEASER.matcher(new String(page, StandardCharsets.UTF_8));
            while (m.find()) {
                String slug = m.group(2).toLowerCase(Locale.ROOT);
                String name = HtmlTables.text(m.group(3));
                if (name.isEmpty() || !seen.add(slug)) {
                    continue;
                }
                String charges =
                        WANTED_FOR.matcher(HtmlTables.text(m.group(4))).replaceFirst("").strip();
                entities.add(entity(slug, SITE + m.group(1), name, charges, now));
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "The DEA fugitives list has no fugitives; the page changed",
                    ListSource.US_DEA_FUGITIVES);
        }
        log.info("Parsed DEA fugitives [pages={}, fugitives={}]", pages.size(), entities.size());
        return entities;
    }

    private static SanctionedEntity entity(
            String slug, String page, String name, String charges, Instant now) {
        return new SanctionedEntity(
                        "us-dea-" + slug,
                        EntityType.INDIVIDUAL,
                        ListSource.US_DEA_FUGITIVES,
                        new NameInfo(
                                name,
                                null,
                                null,
                                null,
                                null,
                                NameType.PRIMARY,
                                NameStrength.STRONG,
                                DebarmentNames.script(name)),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        charges.isEmpty()
                                ? null
                                : "Wanted by the DEA for alleged federal violations: " + charges,
                        List.of(PROGRAM),
                        null,
                        now,
                        Set.of(RiskTopic.WANTED),
                        List.of())
                .withLinks(List.of(new EntityLink(page, name, LinkKind.SOURCE_PAGE, null)));
    }
}
