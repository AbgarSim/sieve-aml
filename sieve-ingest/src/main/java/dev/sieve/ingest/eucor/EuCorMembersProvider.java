package dev.sieve.ingest.eucor;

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
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the members and alternate members of the European Committee of the Regions (CoR) from the
 * Committee's list of members, as politically exposed persons.
 *
 * <p>The list is a paged search page (twelve cards a page). Each card gives the member state the
 * member represents, the name (given names, then the family name in capitals), whether the person
 * is a member or an alternate, the regional or local mandate held, and the political group. Pages
 * are read until one has no link to a next page. Photos are not read. Ids are {@code eu-cor-} plus
 * the slug of the member's page. Tagged {@link RiskTopic#PEP}, so the public site does not publish
 * these records.
 *
 * @see <a href="https://www.cor.europa.eu/en/members/members-list">European Committee of the
 *     Regions: list of members</a>
 */
public final class EuCorMembersProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.cor.europa.eu/en/members/members-list?country=&region=&political_group="
                    + "&function=All&commission=&search=";
    private static final int MAX_PAGES = 120;
    private static final CountryNormalizer COUNTRIES = CountryNormalizer.standard();
    private static final Pattern CARD =
            Pattern.compile(
                    "<li class=\"c-smart-grid__grid-item\">(.*?)</article>\\s*</li>",
                    Pattern.DOTALL);
    private static final Pattern COUNTRY =
            Pattern.compile("field--name-title[^>]*>([^<]+)</span>", Pattern.DOTALL);
    private static final Pattern NAME =
            Pattern.compile(
                    "<a href=\"/en/members/([a-z0-9-]+)\" class=\"overlay-link\">([^<]+)</a>");
    private static final Pattern FUNCTION =
            Pattern.compile("<p class=\"c-card__text\">([^<]+)</p>", Pattern.DOTALL);
    private static final Pattern MANDATE =
            Pattern.compile("<div class=\"c-card__content-item\">\\s*<p>(.*?)</p>", Pattern.DOTALL);
    private static final Pattern GROUP =
            Pattern.compile("<span class=\"c-logo__title__text\">([^<]+)</span>", Pattern.DOTALL);
    private static final Pattern NEXT = Pattern.compile("rel=\"next\"");

    private volatile List<String> otherPages = List.of();

    /** Creates a provider that reads the Committee's list of members. */
    public EuCorMembersProvider() {
        super(ListSource.EU_COR_MEMBERS, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the first page of the list of members
     * @param httpClient the HTTP client to use
     */
    public EuCorMembersProvider(URI uri, HttpClient httpClient) {
        super(ListSource.EU_COR_MEMBERS, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        List<String> pages = new ArrayList<>();
        String page = get(client, sourceUri());
        for (int p = 1; p < MAX_PAGES && NEXT.matcher(page).find(); p++) {
            page = get(client, URI.create(sourceUri() + "&page=" + p));
            pages.add(page);
        }
        log.info("CoR member pages fetched [pages={}]", pages.size() + 1);
        otherPages = pages;
        return builder.uri(sourceUri()).GET().build();
    }

    private static String get(HttpClient client, URI uri) throws IOException, InterruptedException {
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri)
                                .timeout(Duration.ofSeconds(60))
                                .header("Accept", "text/html")
                                .header("User-Agent", "sieve-aml/1.0")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() != 200) {
            throw new IOException(
                    "CoR members page answered " + response.statusCode() + ": " + uri);
        }
        return response.body();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<String> pages = new ArrayList<>();
        pages.add(new String(body, StandardCharsets.UTF_8));
        pages.addAll(otherPages);
        return parse(pages);
    }

    /**
     * Builds the entities from the pages of the list.
     *
     * @param pages the pages' HTML
     * @return one entity per member or alternate
     * @throws ListIngestionException if the pages hold no member cards
     */
    static List<SanctionedEntity> parse(List<String> pages) throws ListIngestionException {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (String page : pages) {
            Matcher card = CARD.matcher(page);
            while (card.find()) {
                String html = card.group(1);
                Matcher name = NAME.matcher(html);
                if (!name.find() || !seen.add(name.group(1))) {
                    continue;
                }
                String full = clean(name.group(2));
                if (full.isEmpty()) {
                    continue;
                }
                entities.add(
                        entity(
                                name.group(1),
                                full,
                                first(COUNTRY, html),
                                first(FUNCTION, html),
                                first(MANDATE, html),
                                first(GROUP, html)));
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "CoR list of members had no member cards; the page changed",
                    ListSource.EU_COR_MEMBERS);
        }
        return entities;
    }

    private static SanctionedEntity entity(
            String slug,
            String full,
            String country,
            String function,
            String mandate,
            String group) {
        List<String> given = new ArrayList<>();
        List<String> family = new ArrayList<>();
        for (String token : full.split(" ")) {
            boolean caps =
                    token.chars().anyMatch(Character::isLetter)
                            && token.equals(token.toUpperCase(Locale.ROOT));
            ((caps && !given.isEmpty()) || !family.isEmpty() ? family : given).add(token);
        }
        StringBuilder role = new StringBuilder();
        role.append("Alternate".equalsIgnoreCase(function) ? "Alternate member" : "Member")
                .append(" of the European Committee of the Regions");
        if (!country.isEmpty()) {
            role.append("; member state: ").append(country);
        }
        if (!mandate.isEmpty()) {
            role.append("; mandate: ").append(mandate);
        }
        if (!group.isEmpty()) {
            role.append("; group: ").append(group);
        }
        List<String> nationalities =
                country.isEmpty()
                        ? List.of()
                        : COUNTRIES.toIso2(country).map(List::of).orElse(List.of());
        return new SanctionedEntity(
                "eu-cor-" + slug,
                EntityType.INDIVIDUAL,
                ListSource.EU_COR_MEMBERS,
                new NameInfo(
                        full,
                        given.isEmpty() || family.isEmpty() ? null : String.join(" ", given),
                        given.isEmpty() || family.isEmpty() ? null : String.join(" ", family),
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        ScriptType.LATIN),
                List.of(),
                List.of(),
                List.of(),
                nationalities,
                List.of(),
                List.of(),
                List.of(),
                role.toString(),
                List.of(
                        new SanctionsProgram(
                                "EU-COR",
                                "Member or alternate member of the European Committee of the"
                                        + " Regions",
                                ListSource.EU_COR_MEMBERS)),
                null,
                Instant.now(),
                Set.of(RiskTopic.PEP),
                List.of());
    }

    private static String first(Pattern pattern, String html) {
        Matcher m = pattern.matcher(html);
        return m.find() ? clean(m.group(1)) : "";
    }

    private static String clean(String s) {
        return s.replaceAll("<[^>]*>", " ")
                .replace("&nbsp;", " ")
                .replace("&#039;", "'")
                .replace("&#39;", "'")
                .replace("&quot;", "\"")
                .replace("&amp;", "&")
                .replaceAll("\\s+", " ")
                .strip();
    }
}
