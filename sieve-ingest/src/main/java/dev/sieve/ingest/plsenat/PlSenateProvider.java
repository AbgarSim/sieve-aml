package dev.sieve.ingest.plsenat;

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
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the senators of the Republic of Poland from the Senate's list of senators, as politically
 * exposed persons.
 *
 * <p>The English list page shows every senator of the current term as a card with a photo and a
 * link to the senator's page, whose address carries the Senate's person id and the term number. Ids
 * are {@code pl-sen-} plus that person id. Tagged {@link RiskTopic#PEP}, so the public site does
 * not publish these records.
 *
 * @see <a href="https://www.senat.gov.pl/en/senators/lista-senatorow/">Senate of the Republic of
 *     Poland</a>
 */
public final class PlSenateProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.senat.gov.pl/en/senators/lista-senatorow/";
    private static final String SITE = "https://www.senat.gov.pl";
    private static final Pattern CARD =
            Pattern.compile(
                    "<div class=\"senator-kontener\">(.*?)<div class=\"wyroznienie\">",
                    Pattern.DOTALL);
    private static final Pattern LINK =
            Pattern.compile(
                    "<a href=\"(/en/senators/lista-senatorow/senator,(\\d+),(\\d+),[^\"]*)\">([^<]*)</a>");
    private static final Pattern PHOTO = Pattern.compile("<img src=\"(/gfx/[^\"]+)\"");

    /** Creates a provider that reads the Senate's list of senators. */
    public PlSenateProvider() {
        super(ListSource.PL_SENATE, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the list of senators
     * @param httpClient the HTTP client to use
     */
    public PlSenateProvider(URI uri, HttpClient httpClient) {
        super(ListSource.PL_SENATE, uri, "text/html", httpClient, Duration.ofSeconds(90));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the list page.
     *
     * @param html the page
     * @return one entity per senator
     */
    static List<SanctionedEntity> parse(String html) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher card = CARD.matcher(html);
        while (card.find()) {
            Matcher link = LINK.matcher(card.group(1));
            if (!link.find()) {
                continue;
            }
            String id = link.group(2);
            String name = HtmlTables.text(link.group(4));
            if (name.isEmpty() || !seen.add(id)) {
                continue;
            }
            String role =
                    "Senator of the Republic of Poland, term " + Integer.parseInt(link.group(3));
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "pl-sen-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.PL_SENATE,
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
                            List.of("PL"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role,
                            List.of(
                                    new SanctionsProgram(
                                            "PL-SENATE",
                                            "Senator of the Republic of Poland",
                                            ListSource.PL_SENATE)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            Matcher photo = PHOTO.matcher(card.group(1));
            if (photo.find()) {
                entity =
                        entity.withImages(
                                List.of(
                                        new EntityImage(
                                                SITE + photo.group(1),
                                                null,
                                                SITE + link.group(1),
                                                "Senate of the Republic of Poland",
                                                null)));
            }
            entities.add(entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Senate list of senators had no senators; the page changed",
                    ListSource.PL_SENATE);
        }
        return entities;
    }
}
