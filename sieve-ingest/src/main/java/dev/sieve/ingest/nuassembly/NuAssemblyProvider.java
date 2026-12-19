package dev.sieve.ingest.nuassembly;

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
import java.net.URI;
import java.net.http.HttpClient;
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
 * Fetches the members of the Niue Assembly, and its Speaker, from the Government of Niue's
 * government page, as politically exposed persons.
 *
 * <p>The page's "Elected Representatives" section has one card per member with a photo, the village
 * constituency or "Common Roll", and the name (styled "Hon" for some). The "Speaker of the
 * Assembly" section names the Speaker, who is elected from outside the members. The style is
 * removed from the name. Ids are {@code nu-mp-} plus the card's anchor with any leading {@code
 * hon-} removed, and for the Speaker the name in the same form. Tagged {@link RiskTopic#PEP}, so
 * the public site does not publish these records.
 *
 * @see <a href="https://www.gov.nu/government">Government of Niue, government</a>
 */
public final class NuAssemblyProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.gov.nu/government";
    private static final Pattern CARD =
            Pattern.compile(
                    "<div class=\"[^\"]*\\bcabinet-member\" id=\"([a-z0-9-]+)\"[^>]*>(.*?)</div>",
                    Pattern.DOTALL);
    private static final Pattern IMAGE = Pattern.compile("<img\\s+src=\"(https://[^\"]+)\"");
    private static final Pattern POSITION =
            Pattern.compile("<p class=\"position\">(.*?)</p>", Pattern.DOTALL);
    private static final Pattern HEADING = Pattern.compile("<h4>(.*?)</h4>", Pattern.DOTALL);
    private static final Pattern SPEAKER =
            Pattern.compile("Speaker of the Assembly</p>.*?<h4>(.*?)</h4>", Pattern.DOTALL);
    private static final Pattern STYLE = Pattern.compile("^(?:(?:Hon\\.?|Honourable)\\s+)+");

    /** Creates a provider that reads the Government of Niue's government page. */
    public NuAssemblyProvider() {
        super(ListSource.NU_ASSEMBLY, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the government page
     * @param httpClient the HTTP client to use
     */
    public NuAssemblyProvider(URI uri, HttpClient httpClient) {
        super(ListSource.NU_ASSEMBLY, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the members' cards and the Speaker's section.
     *
     * @param html the page
     * @return one entity per member, then the Speaker
     * @throws ListIngestionException if the page lists no members
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher card = CARD.matcher(html);
        while (card.find()) {
            Matcher h = HEADING.matcher(card.group(2));
            String name = h.find() ? name(h.group(1)) : "";
            String key = card.group(1).replaceFirst("^hon-", "");
            if (name.isEmpty() || !seen.add(key)) {
                continue;
            }
            Matcher p = POSITION.matcher(card.group(2));
            String seat = p.find() ? HtmlTables.text(p.group(1)) : "";
            String remarks =
                    seat.isEmpty()
                            ? "Member of the Niue Assembly"
                            : seat.equalsIgnoreCase("Common Roll")
                                    ? "Member of the Niue Assembly (common roll)"
                                    : "Member of the Niue Assembly; constituency: " + seat;
            Matcher img = IMAGE.matcher(card.group(2));
            entities.add(entity("nu-mp-" + key, name, remarks, img.find() ? img.group(1) : null));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Niue government page listed no Assembly members; the page changed",
                    ListSource.NU_ASSEMBLY);
        }
        Matcher speaker = SPEAKER.matcher(html);
        if (speaker.find()) {
            String name = name(speaker.group(1));
            String key = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-");
            if (!name.isEmpty() && seen.add(key)) {
                entities.add(entity("nu-mp-" + key, name, "Speaker of the Niue Assembly", null));
            }
        }
        return entities;
    }

    private static String name(String html) {
        return STYLE.matcher(HtmlTables.text(html)).replaceAll("").strip();
    }

    private static SanctionedEntity entity(String id, String name, String remarks, String image) {
        SanctionedEntity entity =
                new SanctionedEntity(
                        id,
                        EntityType.INDIVIDUAL,
                        ListSource.NU_ASSEMBLY,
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
                        List.of("NU"),
                        List.of(),
                        List.of(),
                        List.of(),
                        remarks,
                        List.of(
                                new SanctionsProgram(
                                        "NU-ASSEMBLY",
                                        "Member of the Niue Assembly",
                                        ListSource.NU_ASSEMBLY)),
                        null,
                        Instant.now(),
                        Set.of(RiskTopic.PEP),
                        List.of());
        if (image == null) {
            return entity;
        }
        return entity.withImages(
                List.of(new EntityImage(image, null, DEFAULT_URL, "Government of Niue", null)));
    }
}
