package dev.sieve.ingest.usss;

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
 * Fetches the U.S. Secret Service's most wanted fugitives.
 *
 * <p>The Secret Service's most wanted page shows every fugitive as a card with a photo, the reward
 * offered (when there is one), the name and a link to the fugitive's own page. Each card becomes
 * one individual tagged {@link RiskTopic#WANTED}. Names are written "Given Names FAMILY": the
 * trailing all-capitals words are the family name. The reward goes into the remarks, the photo is
 * kept and the fugitive's page is linked. Ids are {@code us-usss-} plus the last part of that
 * page's address ("ivanov").
 *
 * @see <a href="https://www.secretservice.gov/investigations/mostwanted">Most Wanted Fugitives</a>
 */
public final class UsSecretServiceWantedProvider extends AbstractListProvider {

    /** The most wanted page. */
    public static final String DEFAULT_URL =
            "https://www.secretservice.gov/investigations/mostwanted";

    private static final Pattern CARD = Pattern.compile("<div class=\"wanted-card");
    private static final Pattern NAME = Pattern.compile("(?is)<h3>(.*?)</h3>");
    private static final Pattern LINK =
            Pattern.compile("(?is)<a[^>]*href=\"([^\"]*/mostwanted/([^\"/?#]+))\"");
    private static final Pattern IMG = Pattern.compile("(?is)<img\\b[^>]*\\bsrc=\"([^\"]+)\"");
    private static final Pattern REWARD = Pattern.compile("(?is)<div class=\"reward\">(.*?)</div>");

    /** Creates a provider that reads the Secret Service most wanted page. */
    public UsSecretServiceWantedProvider() {
        super(ListSource.US_SECRET_SERVICE_WANTED, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom page URI and HTTP client (for testing).
     *
     * @param pageUri the most wanted page
     * @param httpClient the HTTP client to use for requests
     */
    public UsSecretServiceWantedProvider(URI pageUri, HttpClient httpClient) {
        super(
                ListSource.US_SECRET_SERVICE_WANTED,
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
        Matcher card = CARD.matcher(html);
        while (card.find()) {
            starts.add(card.start());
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
                    "No fugitives found on the Secret Service most wanted page; the page layout"
                            + " may have changed",
                    ListSource.US_SECRET_SERVICE_WANTED);
        }
        return entities;
    }

    private SanctionedEntity entity(String card, Set<String> seen, Instant now) {
        Matcher nameMatch = NAME.matcher(card);
        Matcher link = LINK.matcher(card);
        if (!nameMatch.find() || !link.find()) {
            return null;
        }
        String name = HtmlTables.text(nameMatch.group(1));
        String slug = link.group(2);
        if (name.isEmpty() || !seen.add(slug)) {
            return null;
        }
        String[] words = name.split(" ");
        int split = words.length;
        while (split > 1 && isUpper(words[split - 1])) {
            split--;
        }
        String given = String.join(" ", List.of(words).subList(0, split));
        String family = String.join(" ", List.of(words).subList(split, words.length));
        NameInfo primary =
                new NameInfo(
                        name,
                        family.isEmpty() ? null : given,
                        family.isEmpty() ? null : family,
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        null);

        String pageUrl = sourceUri().resolve(HtmlTables.text(link.group(1))).toString();
        Matcher reward = REWARD.matcher(card);
        String remarks = null;
        if (reward.find()) {
            String text = HtmlTables.text(reward.group(1)).replaceAll("(?i)\\s*reward$", "");
            if (!text.isEmpty()) {
                remarks = "Reward offered: " + text;
            }
        }
        List<EntityImage> images = new ArrayList<>();
        Matcher img = IMG.matcher(card);
        if (img.find()) {
            String src = HtmlTables.text(img.group(1));
            if (!src.isEmpty()) {
                images.add(
                        new EntityImage(
                                sourceUri().resolve(src.replace(" ", "%20")).toString(),
                                null,
                                pageUrl,
                                "U.S. Secret Service",
                                null));
            }
        }

        return new SanctionedEntity(
                        "us-usss-" + slug,
                        EntityType.INDIVIDUAL,
                        ListSource.US_SECRET_SERVICE_WANTED,
                        primary,
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        remarks,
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
                                        "Secret Service most wanted page",
                                        LinkKind.SOURCE_PAGE,
                                        null)));
    }

    private static boolean isUpper(String word) {
        boolean letter = false;
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            if (Character.isLetter(c)) {
                letter = true;
                if (Character.isLowerCase(c)) {
                    return false;
                }
            }
        }
        return letter;
    }
}
