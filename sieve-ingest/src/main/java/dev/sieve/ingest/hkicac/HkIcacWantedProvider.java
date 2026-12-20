package dev.sieve.ingest.hkicac;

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
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the Hong Kong Independent Commission Against Corruption's (ICAC) list of wanted persons.
 *
 * <p>The ICAC's wanted persons page lists everyone on its main wanted list as a card with the name,
 * the family name and a photo, each linking to a case page numbered by the ICAC. Each card becomes
 * one individual tagged {@link RiskTopic#WANTED}. Names are written "FAMILY Given" with an English
 * name after a comma ("LEE Man-ho, Leos"): the name before the comma is the primary name, split
 * into family and given name, and the English name with the family name is a strong alias.
 * Placeholder "No photo available" images are left out. Ids are {@code hk-icac-} plus the ICAC's
 * own number from the case page's address.
 *
 * @see <a href="https://www.icac.org.hk/en/rc/wanted/index.html">ICAC Wanted Persons</a>
 */
public final class HkIcacWantedProvider extends AbstractListProvider {

    /** The wanted persons page. */
    public static final String DEFAULT_URL = "https://www.icac.org.hk/en/rc/wanted/index.html";

    private static final Pattern CARD =
            Pattern.compile(
                    "(?is)<a href=\"([^\"]*index_id_(\\d+)\\.html)\" class=\"main_wanted\"[^>]*>(.*?)</a>");
    private static final Pattern NAME = Pattern.compile("(?is)<strong>(.*?)</strong>");
    private static final Pattern FAMILY =
            Pattern.compile("(?is)<span[^>]*class=\"hf_family_name\"[^>]*>(.*?)</span>");
    private static final Pattern IMG = Pattern.compile("(?is)<img src=\"([^\"]+)\"");

    /** Creates a provider that reads the ICAC wanted persons page. */
    public HkIcacWantedProvider() {
        super(ListSource.HK_ICAC_WANTED, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom page URI and HTTP client (for testing).
     *
     * @param pageUri the wanted persons page
     * @param httpClient the HTTP client to use for requests
     */
    public HkIcacWantedProvider(URI pageUri, HttpClient httpClient) {
        super(ListSource.HK_ICAC_WANTED, pageUri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        String html = new String(responseBody, StandardCharsets.UTF_8);
        Instant now = Instant.now();
        Set<String> seen = new HashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher card = CARD.matcher(html);
        while (card.find()) {
            if (!seen.add(card.group(2))) {
                continue;
            }
            SanctionedEntity entity = entity(card.group(1), card.group(2), card.group(3), now);
            if (entity != null) {
                entities.add(entity);
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "No wanted persons found on the ICAC page; the page layout may have changed",
                    ListSource.HK_ICAC_WANTED);
        }
        return entities;
    }

    private SanctionedEntity entity(String href, String number, String card, Instant now) {
        Matcher nameMatch = NAME.matcher(card);
        if (!nameMatch.find()) {
            return null;
        }
        String written = HtmlTables.text(nameMatch.group(1));
        if (written.isEmpty()) {
            return null;
        }
        String name = written;
        String english = null;
        int comma = written.indexOf(',');
        if (comma > 0) {
            name = written.substring(0, comma).strip();
            english = written.substring(comma + 1).strip();
        }
        Matcher familyMatch = FAMILY.matcher(card);
        String family = familyMatch.find() ? HtmlTables.text(familyMatch.group(1)) : "";
        String given = null;
        if (!family.isEmpty()
                && name.toUpperCase(Locale.ROOT)
                        .startsWith(family.toUpperCase(Locale.ROOT) + " ")) {
            given = name.substring(family.length()).strip();
        } else {
            family = "";
        }
        NameInfo primary =
                new NameInfo(
                        name,
                        given,
                        family.isEmpty() ? null : family,
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        null);
        List<NameInfo> aliases = new ArrayList<>();
        if (english != null && !english.isEmpty()) {
            String alias = family.isEmpty() ? english : english + " " + family;
            aliases.add(
                    new NameInfo(
                            alias,
                            english,
                            family.isEmpty() ? null : family,
                            null,
                            null,
                            NameType.AKA,
                            NameStrength.STRONG,
                            null));
        }

        String pageUrl = sourceUri().resolve(href).toString();
        List<EntityImage> images = new ArrayList<>();
        Matcher img = IMG.matcher(card);
        if (img.find()) {
            String src = HtmlTables.text(img.group(1));
            if (!src.isEmpty() && !src.toLowerCase(Locale.ROOT).contains("no%20photo")) {
                images.add(
                        new EntityImage(
                                sourceUri().resolve(src.replace(" ", "%20")).toString(),
                                null,
                                pageUrl,
                                "ICAC",
                                null));
            }
        }

        return new SanctionedEntity(
                        "hk-icac-" + number,
                        EntityType.INDIVIDUAL,
                        ListSource.HK_ICAC_WANTED,
                        primary,
                        aliases,
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        null,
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
                                        "ICAC wanted person page",
                                        LinkKind.SOURCE_PAGE,
                                        null)));
    }
}
