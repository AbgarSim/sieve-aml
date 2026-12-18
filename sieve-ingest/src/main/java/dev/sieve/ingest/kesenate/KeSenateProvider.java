package dev.sieve.ingest.kesenate;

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
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the members of Kenya's Senate from the Parliament's senator list, as politically exposed
 * persons.
 *
 * <p>The list for the parliament elected in 2022 is paged, ten senators a page ({@code &page=0},
 * {@code &page=1}, ...); the provider reads the first page, then every page up to the last one it
 * links to. Each row gives the name, county, party and whether the senator was elected or nominated
 * (nominated senators show "Nominated" as their county, which is not kept as a county). Names carry
 * titles and honours as on the page ("Sen. (Dr.) ...", "..., EGH, MP"); these are removed. The page
 * does not keep one name order (some names are family-first, some given-first), so only the full
 * name is set. Ids are {@code ke-sen-} plus the senator's page slug. Tagged {@link RiskTopic#PEP},
 * so the public site does not publish these records. The parliament year is part of the URL and
 * changes after the next general election.
 *
 * @see <a href="https://www.parliament.go.ke/the-senate/senators">Kenya Senate members</a>
 */
public final class KeSenateProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.parliament.go.ke/the-senate/senators?title=&field_parliament_value=2022";
    private static final int MAX_PAGES = 30;
    private static final Pattern PAGE = Pattern.compile("[?&;]page=(\\d+)\"");
    private static final Pattern ROW = Pattern.compile("<tr[^>]*>(.*?)</tr>", Pattern.DOTALL);
    private static final Pattern CELL =
            Pattern.compile(
                    "<td[^>]*class=\"views-field views-field-([a-z-]+)\"[^>]*>(.*?)</td>",
                    Pattern.DOTALL);
    private static final Pattern SLUG = Pattern.compile("href=\"/the-senate/([a-z0-9-]+)\"");
    private static final Pattern TITLES =
            Pattern.compile(
                    "^(?:(?:SEN|SENATOR|HON|HONOURABLE|DR|ENG|PROF|AMB|CPA|ARCH|CAPT|GEN)\\.?\\s+"
                            + "|\\([^)]*\\)\\s*)+",
                    Pattern.CASE_INSENSITIVE);
    private static final Set<String> HONOURS =
            Set.of(
                    "CBS", "EGH", "EBS", "MBS", "OGW", "HSC", "MGH", "CGH", "CS", "SC", "MP",
                    "FCPA", "OBE", "CPA");

    private volatile List<String> otherPages = List.of();

    /** Creates a provider that reads the Parliament's senator list. */
    public KeSenateProvider() {
        super(ListSource.KE_SENATE, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the senator list
     * @param httpClient the HTTP client to use
     */
    public KeSenateProvider(URI uri, HttpClient httpClient) {
        super(ListSource.KE_SENATE, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        String first = get(client, sourceUri());
        int last = 0;
        Matcher m = PAGE.matcher(first);
        while (m.find()) {
            last = Math.max(last, Integer.parseInt(m.group(1)));
        }
        List<String> pages = new ArrayList<>();
        for (int p = 1; p <= Math.min(last, MAX_PAGES); p++) {
            pages.add(get(client, URI.create(sourceUri() + "&page=" + p)));
        }
        log.info("Kenya Senate pages fetched [pages={}]", pages.size() + 1);
        otherPages = pages;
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
                    "Kenya senator page failed [uri=" + uri + ", status=" + r.statusCode() + "]");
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
     * Builds the entities from the senator list pages.
     *
     * @param pages the pages' HTML
     * @return one entity per named senator
     */
    static List<SanctionedEntity> parse(List<String> pages) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (String page : pages) {
            Matcher row = ROW.matcher(page);
            while (row.find()) {
                Matcher slugMatch = SLUG.matcher(row.group(1));
                if (!slugMatch.find()) {
                    continue;
                }
                String slug = slugMatch.group(1);
                String name = null;
                String county = "";
                String party = "";
                String status = "";
                Matcher c = CELL.matcher(row.group(1));
                while (c.find()) {
                    String v = text(c.group(2));
                    switch (c.group(1)) {
                        case "field-senator" -> name = v;
                        case "field-county-senator" -> county = v;
                        case "field-party-senator" -> party = v;
                        case "field-status-senator" -> status = v;
                        default -> {}
                    }
                }
                if (name == null || name.isEmpty() || !seen.add(slug)) {
                    continue;
                }
                StringBuilder role = new StringBuilder("Member of the Senate of Kenya");
                if (!status.isEmpty()) {
                    role.append(" (").append(status.toLowerCase(Locale.ROOT)).append(')');
                }
                if (!county.isEmpty() && !county.equalsIgnoreCase("Nominated")) {
                    role.append("; county: ").append(county);
                }
                if (!party.isEmpty()) {
                    role.append("; party: ").append(party);
                }
                entities.add(
                        new SanctionedEntity(
                                "ke-sen-" + slug,
                                EntityType.INDIVIDUAL,
                                ListSource.KE_SENATE,
                                new NameInfo(
                                        cleanName(name),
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
                                List.of("KE"),
                                List.of(),
                                List.of(),
                                List.of(),
                                role.toString(),
                                List.of(
                                        new SanctionsProgram(
                                                "KE-SENATE",
                                                "Member of the Senate of Kenya",
                                                ListSource.KE_SENATE)),
                                null,
                                Instant.now(),
                                Set.of(RiskTopic.PEP),
                                List.of()));
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Kenya Senate list had no members; the page changed", ListSource.KE_SENATE);
        }
        return entities;
    }

    /**
     * Removes titles and honours from a listed name.
     *
     * @param listed the name as on the page
     * @return the name without titles and honours
     */
    static String cleanName(String listed) {
        String s = TITLES.matcher(listed.strip()).replaceAll("").strip();
        List<String> parts = new ArrayList<>(Arrays.asList(s.split("\\s*,\\s*")));
        parts.removeIf(p -> p.isEmpty() || HONOURS.contains(p.toUpperCase(Locale.ROOT)));
        String full = String.join(" ", parts).replaceAll("\\s+", " ").strip();
        return full.isEmpty() ? listed.strip() : full;
    }

    private static String text(String html) {
        return html.replaceAll("<[^>]+>", " ")
                .replace("&amp;", "&")
                .replace("&#039;", "'")
                .replace("&#39;", "'")
                .replace("&nbsp;", " ")
                .replaceAll("\\s+", " ")
                .strip();
    }
}
