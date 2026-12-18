package dev.sieve.ingest.pl;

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
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the persons wanted by the Polish Police whose wanted notices a prosecutor or court has
 * allowed to be published on the police portal {@code poszukiwani.policja.gov.pl}.
 *
 * <p>The portal's database lists everyone in pages of 32 ({@code ?page=0} to the last page linked
 * from the first). Each card links the person's page and shows the name, surname first, and any
 * nickname ({@code ps.}); the provider reads every list page, six at a time, and does not open the
 * person pages (there are tens of thousands), so records carry names only. The portal allows its
 * data to be copied and republished, with the republisher answerable for keeping it current. Ids
 * are {@code pl-wanted-} plus the portal's record number. Tagged {@link RiskTopic#WANTED}.
 *
 * @see <a href="https://poszukiwani.policja.gov.pl/">Polish Police: wanted persons</a>
 */
public final class PlPoliceWantedProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://poszukiwani.policja.gov.pl/pos/form/5,Poszukiwani.html";
    private static final String PROGRAM = "PL-POLICE-WANTED";
    private static final int PARALLEL = 6;
    private static final int MAX_PAGES = 5000;

    private static final Pattern PAGE = Pattern.compile("Poszukiwani\\.html\\?page=(\\d+)");
    private static final Pattern CARD =
            Pattern.compile(
                    "(?s)<a href=\"(/pos/form/r(\\d+),[^\"]*)\"[^>]*>.*?<strong>(.*?)</strong>");
    private static final Pattern NICKNAME = Pattern.compile("(?i)^ps\\.\\s*");

    private volatile List<String> pages = List.of();

    /** Creates a provider that reads the police portal. */
    public PlPoliceWantedProvider() {
        super(ListSource.PL_POLICE_WANTED, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom list URI and HTTP client (for testing).
     *
     * @param uri the list page, without a page parameter
     * @param httpClient the HTTP client to use
     */
    public PlPoliceWantedProvider(URI uri, HttpClient httpClient) {
        super(ListSource.PL_POLICE_WANTED, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        String first = get(client, page(0));
        int last = lastPage(first);
        if (last > MAX_PAGES) {
            throw new IOException("Polish wanted list links too many pages: " + last);
        }
        Map<Integer, Future<String>> pending = new LinkedHashMap<>();
        Semaphore permits = new Semaphore(PARALLEL);
        List<String> fetched = new ArrayList<>();
        fetched.add(first);
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int p = 1; p <= last; p++) {
                URI uri = page(p);
                pending.put(
                        p,
                        pool.submit(
                                () -> {
                                    permits.acquire();
                                    try {
                                        return get(client, uri);
                                    } finally {
                                        permits.release();
                                    }
                                }));
            }
            for (Future<String> f : pending.values()) {
                fetched.add(f.get());
            }
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            throw cause instanceof IOException io ? io : new IOException(cause);
        }
        log.info("PL wanted list pages fetched [pages={}]", fetched.size());
        pages = fetched;
        return builder.uri(page(0)).GET().build();
    }

    private URI page(int n) {
        return URI.create(sourceUri() + "?page=" + n);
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
                    "Polish wanted list page failed [uri="
                            + uri
                            + ", status="
                            + r.statusCode()
                            + "]");
        }
        return new String(r.body(), StandardCharsets.UTF_8);
    }

    /** The highest page number the list page links. */
    static int lastPage(String html) {
        int last = 0;
        Matcher m = PAGE.matcher(html);
        while (m.find()) {
            last = Math.max(last, Integer.parseInt(m.group(1)));
        }
        return last;
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<String> all =
                pages.isEmpty() ? List.of(new String(body, StandardCharsets.UTF_8)) : pages;
        return parse(all);
    }

    /**
     * Builds the entities from the list pages.
     *
     * @param listPages the list pages
     * @return one entity per person card, duplicates across pages removed
     */
    static List<SanctionedEntity> parse(List<String> listPages) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (String html : listPages) {
            Matcher m = CARD.matcher(html);
            while (m.find()) {
                if (!seen.add(m.group(2))) {
                    continue;
                }
                SanctionedEntity e = entity(m.group(2), m.group(3), m.group(1));
                if (e != null) {
                    entities.add(e);
                }
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Polish wanted list pages hold no person cards; the portal changed",
                    ListSource.PL_POLICE_WANTED);
        }
        return entities;
    }

    private static SanctionedEntity entity(String number, String card, String path) {
        List<String> lines = HtmlTables.lines(card.replaceAll("(?i)<br\\s*/?>", "\n"));
        if (lines.isEmpty()) {
            return null;
        }
        String name = lines.get(0).replaceAll("\\s+", " ").strip();
        if (name.isEmpty()) {
            return null;
        }
        String[] parts = name.split(" ", 2);
        String family = parts[0];
        String given = parts.length > 1 ? parts[1] : null;
        List<NameInfo> aliases = new ArrayList<>();
        for (String line : lines.subList(1, lines.size())) {
            String nick = NICKNAME.matcher(line.strip()).replaceFirst("").strip();
            if (!nick.isEmpty() && !nick.equals("-")) {
                aliases.add(
                        new NameInfo(
                                nick,
                                null,
                                null,
                                null,
                                null,
                                NameType.AKA,
                                NameStrength.WEAK,
                                ScriptType.LATIN));
            }
        }
        return new SanctionedEntity(
                "pl-wanted-" + number,
                EntityType.INDIVIDUAL,
                ListSource.PL_POLICE_WANTED,
                new NameInfo(
                        name,
                        given,
                        family,
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        ScriptType.LATIN),
                aliases,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                "Wanted notice: https://poszukiwani.policja.gov.pl" + path,
                List.of(
                        new SanctionsProgram(
                                PROGRAM,
                                "Poland: persons wanted by the Police (published wanted notices)",
                                ListSource.PL_POLICE_WANTED)),
                null,
                Instant.now(),
                Set.of(RiskTopic.WANTED),
                List.of());
    }
}
