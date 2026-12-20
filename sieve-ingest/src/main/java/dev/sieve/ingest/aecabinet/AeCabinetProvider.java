package dev.sieve.ingest.aecabinet;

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
 * Fetches the members of the Cabinet of the United Arab Emirates as politically exposed persons,
 * from the English page of Cabinet members on the Ministry of Cabinet Affairs website.
 *
 * <p>The page shows twelve members at a time and adds more as the reader scrolls; the same pages
 * come as plain HTML with {@code ?page=N}, and this provider reads them until one has no member.
 * Each member has a name with honorifics ("His Highness", "Her Excellency", "Lieutenant General",
 * "Dr."), which are kept apart from the name, and the offices held. The page publishes no date of
 * birth, and the photos are left out. Ids are {@code ae-cabinet-} plus the slug of the member's
 * profile. Tagged {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://uaecabinet.ae/en/cabinet-members">The Cabinet Members</a>
 */
public final class AeCabinetProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://uaecabinet.ae/en/cabinet-members";
    private static final int MAX_PAGES = 10;
    private static final Pattern MEMBER =
            Pattern.compile(
                    "<a href=\"[^\"]*/fetch-cab-members/([^\"]+)\"\\s+class=\"name_\"[^>]*>(.*?)</a>"
                            + "\\s*<div class=\"dec_\">(.*?)</div>",
                    Pattern.DOTALL);
    private static final Pattern HONORIFIC =
            Pattern.compile(
                    "^((?:(?:Lieutenant General|Major General|His Highness|Her Highness"
                            + "|His Excellency|Her Excellency|Dr\\.)\\s+)+)",
                    Pattern.CASE_INSENSITIVE);
    private static final String ROLE = "Member of the Cabinet of the United Arab Emirates";

    private volatile List<String> laterPages = List.of();

    /** Creates a provider that reads the Cabinet members pages. */
    public AeCabinetProvider() {
        super(ListSource.AE_CABINET, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the first page; {@code ?page=N} is added for the others
     * @param httpClient the HTTP client to use
     */
    public AeCabinetProvider(URI uri, HttpClient httpClient) {
        super(ListSource.AE_CABINET, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    /** The other pages are fetched before the first, so a retry starts the whole download again. */
    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        List<String> pages = new ArrayList<>();
        for (int page = 2; page <= MAX_PAGES; page++) {
            HttpRequest request =
                    HttpRequest.newBuilder()
                            .uri(URI.create(sourceUri() + "?page=" + page))
                            .timeout(Duration.ofSeconds(60))
                            .header("Accept", "text/html")
                            .header("User-Agent", "sieve-aml/1.0")
                            .GET()
                            .build();
            HttpResponse<byte[]> response =
                    client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                throw new IOException(
                        "UAE Cabinet page "
                                + page
                                + " download failed [status="
                                + response.statusCode()
                                + "]");
            }
            String html = new String(response.body(), StandardCharsets.UTF_8);
            if (!MEMBER.matcher(html).find()) {
                break;
            }
            pages.add(html);
        }
        laterPages = pages;
        return builder.GET().build();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<String> pages = new ArrayList<>();
        pages.add(new String(body, StandardCharsets.UTF_8));
        pages.addAll(laterPages);
        return parse(pages);
    }

    /**
     * Builds the entities from the pages of Cabinet members.
     *
     * @param pages the pages, in order
     * @return one entity per member
     * @throws ListIngestionException if no page holds a member
     */
    static List<SanctionedEntity> parse(List<String> pages) throws ListIngestionException {
        Instant now = Instant.now();
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (String html : pages) {
            Matcher m = MEMBER.matcher(html);
            while (m.find()) {
                String slug = m.group(1).strip();
                String name = clean(m.group(2));
                String title = null;
                Matcher h = HONORIFIC.matcher(name);
                if (h.find()) {
                    title = h.group(1).strip();
                    name = name.substring(h.end()).strip();
                }
                if (name.isEmpty() || !seen.add(slug)) {
                    continue;
                }
                String office = clean(m.group(3));
                entities.add(
                        new SanctionedEntity(
                                "ae-cabinet-" + slug,
                                EntityType.INDIVIDUAL,
                                ListSource.AE_CABINET,
                                new NameInfo(
                                        name,
                                        null,
                                        null,
                                        null,
                                        title,
                                        NameType.PRIMARY,
                                        NameStrength.STRONG,
                                        ScriptType.LATIN),
                                List.of(),
                                List.of(),
                                List.of(),
                                List.of("AE"),
                                List.of(),
                                List.of(),
                                List.of(),
                                office.isEmpty() ? ROLE : ROLE + ": " + office,
                                List.of(
                                        new SanctionsProgram(
                                                "AE-CABINET", ROLE, ListSource.AE_CABINET)),
                                null,
                                now,
                                Set.of(RiskTopic.PEP),
                                List.of()));
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "UAE Cabinet pages had no members; the page changed", ListSource.AE_CABINET);
        }
        return entities;
    }

    private static String clean(String s) {
        return s.replaceAll("<[^>]+>", " ")
                .replace("\u200b", "")
                .replace("&#039;", "'")
                .replace("&amp;", "&")
                .replace("&nbsp;", " ")
                .replaceAll("\\s+", " ")
                .strip();
    }
}
