package dev.sieve.ingest.fmcongress;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import dev.sieve.ingest.StableIds;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the members of the Congress of the Federated States of Micronesia from the pages of the
 * Congress website (a WordPress site), as politically exposed persons.
 *
 * <p>The provider asks the site's page API for its pages and reads the page whose slug is the
 * members page of the latest Congress ({@code 24th-congress-members} on 20 December 2026, 14
 * members). The page shows one card per senator: photo, name with the honorific "T.H." (dropped
 * from the name) and either the office (Speaker, Vice Speaker, Floor Leader) or the state the
 * senator represents. The page gives no ids, so ids are {@code fm-cong-} plus a hash of the name.
 * Tagged {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://www.cfsm.gov.fm/">Congress of the Federated States of Micronesia</a>
 */
public final class FmCongressProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.cfsm.gov.fm/wp-json/wp/v2/pages?search=members";
    private static final Pattern MEMBERS_SLUG =
            Pattern.compile("(\\d+)(?:st|nd|rd|th)-congress-members");
    private static final Pattern CARD =
            Pattern.compile(
                    "<img\\b[^>]*?\\bsrc=\"([^\"]+)\"[^>]*>((?:(?!<img\\b).)*?)"
                            + "<h[56] class=\"elementor-image-box-title\">(.*?)</h[56]>\\s*"
                            + "<p class=\"elementor-image-box-description\">(.*?)</p>",
                    Pattern.DOTALL);
    private static final Pattern HONORIFIC = Pattern.compile("^T\\.\\s*H\\.\\s*");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Creates a provider that reads the Congress website's pages. */
    public FmCongressProvider() {
        super(ListSource.FM_CONGRESS, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the page API URL
     * @param httpClient the HTTP client to use
     */
    public FmCongressProvider(URI uri, HttpClient httpClient) {
        super(ListSource.FM_CONGRESS, uri, "application/json", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        try {
            return parse(MAPPER.readTree(body));
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse FSM Congress JSON: " + e.getMessage(),
                    ListSource.FM_CONGRESS,
                    e);
        }
    }

    /**
     * Builds the entities from the page API answer.
     *
     * @param pages the answer, an array of pages
     * @return one entity per member of the latest Congress
     */
    static List<SanctionedEntity> parse(JsonNode pages) {
        JsonNode members = null;
        int latest = -1;
        for (JsonNode p : pages) {
            Matcher slug = MEMBERS_SLUG.matcher(p.path("slug").asText(""));
            if (slug.matches() && Integer.parseInt(slug.group(1)) > latest) {
                latest = Integer.parseInt(slug.group(1));
                members = p;
            }
        }
        if (members == null) {
            throw new ListIngestionException(
                    "FSM Congress pages have no members page; the site changed",
                    ListSource.FM_CONGRESS);
        }
        String pageUrl = members.path("link").asText("https://www.cfsm.gov.fm/");
        String congress = ordinal(latest) + " Congress";
        StableIds ids = new StableIds("fm-cong-");
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher card = CARD.matcher(members.path("content").path("rendered").asText(""));
        while (card.find()) {
            String name = HONORIFIC.matcher(HtmlTables.text(card.group(3))).replaceFirst("");
            if (name.isEmpty()) {
                continue;
            }
            String seat = HtmlTables.text(card.group(4));
            StringBuilder role =
                    new StringBuilder(
                                    "Member of the Congress of the Federated States of Micronesia (")
                            .append(congress)
                            .append(')');
            if (seat.startsWith("State of ")) {
                role.append("; ").append(seat);
            } else if (!seat.isEmpty()) {
                role.append("; office: ").append(seat);
            }
            SanctionedEntity entity =
                    new SanctionedEntity(
                            ids.next(name),
                            EntityType.INDIVIDUAL,
                            ListSource.FM_CONGRESS,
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
                            List.of("FM"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "FM-CONGRESS",
                                            "Member of the Congress of the Federated States of"
                                                    + " Micronesia",
                                            ListSource.FM_CONGRESS)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            String photo = card.group(1);
            if (photo.startsWith("https://")) {
                entity =
                        entity.withImages(
                                List.of(
                                        new EntityImage(
                                                photo,
                                                null,
                                                pageUrl,
                                                "Congress of the Federated States of Micronesia",
                                                null)));
            }
            entities.add(entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "FSM Congress members page listed no members; the page changed",
                    ListSource.FM_CONGRESS);
        }
        return entities;
    }

    private static String ordinal(int n) {
        int mod100 = n % 100;
        if (mod100 >= 11 && mod100 <= 13) {
            return n + "th";
        }
        return switch (n % 10) {
            case 1 -> n + "st";
            case 2 -> n + "nd";
            case 3 -> n + "rd";
            default -> n + "th";
        };
    }
}
