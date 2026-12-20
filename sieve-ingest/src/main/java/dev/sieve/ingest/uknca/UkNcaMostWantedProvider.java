package dev.sieve.ingest.uknca;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityImage;
import dev.sieve.core.model.EntityLink;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.LinkKind;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.HtmlTables;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the UK National Crime Agency's (NCA) most wanted list.
 *
 * <p>The NCA's most wanted page shows every person as a card with a photo, the name linking to the
 * person's own page, and one line on what they are wanted for. Each card becomes one individual
 * tagged {@link RiskTopic#WANTED}, with that line as the remarks, the photo as an image and the
 * person's page as a link. Ids are {@code uk-nca-} plus the last part of the person's page address
 * ("charlie-salisbury").
 *
 * @see <a href="https://www.nationalcrimeagency.gov.uk/most-wanted">NCA Most wanted</a>
 */
public final class UkNcaMostWantedProvider extends AbstractListProvider {

    /** The most wanted page. */
    public static final String DEFAULT_URL = "https://www.nationalcrimeagency.gov.uk/most-wanted";

    private static final Pattern ITEM = Pattern.compile("itemprop=\"blogPost\"");
    private static final Pattern HEADER =
            Pattern.compile(
                    "(?is)<div class=\"page-header\">\\s*<h2>\\s*<a href=\"([^\"]*/most-wanted/([^\"/?#]+))\"[^>]*>(.*?)</a>");
    private static final Pattern IMG = Pattern.compile("(?is)<img src=\"([^\"]+)\"");
    private static final Pattern INTRO =
            Pattern.compile("(?is)<div class=\"intro-text\">(.*?)</div>");

    /** Creates a provider that reads the NCA most wanted page. */
    public UkNcaMostWantedProvider() {
        super(ListSource.UK_NCA_MOST_WANTED, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom page URI and HTTP client (for testing).
     *
     * @param pageUri the most wanted page
     * @param httpClient the HTTP client to use for requests
     */
    public UkNcaMostWantedProvider(URI pageUri, HttpClient httpClient) {
        super(
                ListSource.UK_NCA_MOST_WANTED,
                pageUri,
                "text/html",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        String html = new String(responseBody, StandardCharsets.UTF_8);
        Instant now = Instant.now();
        List<Integer> starts = new ArrayList<>();
        Matcher item = ITEM.matcher(html);
        while (item.find()) {
            starts.add(item.start());
        }
        Set<String> seen = new HashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (int i = 0; i < starts.size(); i++) {
            int end = i + 1 < starts.size() ? starts.get(i + 1) : html.length();
            SanctionedEntity entity = entity(html.substring(starts.get(i), end), seen, now);
            if (entity != null) {
                entities.add(entity);
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "No wanted persons found on the NCA most wanted page; the page layout may have"
                            + " changed",
                    ListSource.UK_NCA_MOST_WANTED);
        }
        return entities;
    }

    private SanctionedEntity entity(String card, Set<String> seen, Instant now) {
        Matcher header = HEADER.matcher(card);
        if (!header.find()) {
            return null;
        }
        String slug = header.group(2);
        String name = HtmlTables.text(header.group(3));
        if (name.isEmpty() || !seen.add(slug)) {
            return null;
        }
        String pageUrl = sourceUri().resolve(HtmlTables.text(header.group(1))).toString();
        Matcher intro = INTRO.matcher(card);
        String remarks = intro.find() ? HtmlTables.text(intro.group(1)) : "";

        List<EntityImage> images = new ArrayList<>();
        Matcher img = IMG.matcher(card.substring(0, header.start()));
        if (img.find()) {
            String src = HtmlTables.text(img.group(1));
            if (!src.isEmpty()) {
                images.add(
                        new EntityImage(
                                sourceUri().resolve(src.replace(" ", "%20")).toString(),
                                null,
                                pageUrl,
                                "National Crime Agency",
                                null));
            }
        }

        return new SanctionedEntity(
                        "uk-nca-" + slug,
                        EntityType.INDIVIDUAL,
                        ListSource.UK_NCA_MOST_WANTED,
                        new NameInfo(
                                name,
                                null,
                                null,
                                null,
                                null,
                                NameType.PRIMARY,
                                NameStrength.STRONG,
                                null),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        remarks.isEmpty() ? null : remarks,
                        List.of(),
                        null,
                        now,
                        Set.of(RiskTopic.WANTED),
                        List.of())
                .withImages(images)
                .withLinks(
                        List.of(
                                new EntityLink(
                                        pageUrl,
                                        "NCA most wanted page",
                                        LinkKind.SOURCE_PAGE,
                                        null)));
    }
}
