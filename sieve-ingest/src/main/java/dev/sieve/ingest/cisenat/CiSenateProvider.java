package dev.sieve.ingest.cisenat;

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
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the members of the Senate of Côte d'Ivoire from the Senate's list of senators, as
 * politically exposed persons.
 *
 * <p>The page's first tab ("Sénateurs de la deuxième législature") shows the President of the
 * Senate on top and then one card per senator with a photo and the name in capitals, as published
 * (married women as "NAME EPSE NAME"). The other tabs (bureau, groups, committees) repeat the same
 * people and are not read. The page gives no ids, so ids are {@code ci-sen-} plus a hash of the
 * name. Tagged {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://www.senat.ci/les-senateurs">Sénat de Côte d'Ivoire, les sénateurs</a>
 */
public final class CiSenateProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.senat.ci/les-senateurs";
    private static final String PAGE = "https://www.senat.ci/les-senateurs";
    private static final Pattern CARD =
            Pattern.compile(
                    "<img\\b[^>]*?\\bsrc=\"([^\"]+)\"[^>]*>((?:(?!<img\\b).)*?)"
                            + "<h[56] class=\"card-title[^\"]*\">(.*?)</h[56]>",
                    Pattern.DOTALL);
    private static final Pattern SUBTITLE =
            Pattern.compile("class=\"subtitle\">(.*?)</div>", Pattern.DOTALL);

    /** Creates a provider that reads the Senate's list of senators. */
    public CiSenateProvider() {
        super(ListSource.CI_SENATE, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the list of senators
     * @param httpClient the HTTP client to use
     */
    public CiSenateProvider(URI uri, HttpClient httpClient) {
        super(ListSource.CI_SENATE, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the senators tab of the page.
     *
     * @param html the page
     * @return one entity per senator
     * @throws ListIngestionException if the page lists no senators
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        int start = html.indexOf("id=\"bloc-senateur\"");
        int end = html.indexOf("id=\"bloc-bureau\"");
        if (start < 0) {
            throw new ListIngestionException(
                    "Senate of Côte d'Ivoire page has no senators tab; the page changed",
                    ListSource.CI_SENATE);
        }
        String tab = html.substring(start, end > start ? end : html.length());
        StableIds ids = new StableIds("ci-sen-");
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher card = CARD.matcher(tab);
        while (card.find()) {
            String name = HtmlTables.text(card.group(3));
            if (name.isEmpty()) {
                continue;
            }
            Matcher sub = SUBTITLE.matcher(card.group(2));
            String office = sub.find() ? HtmlTables.text(sub.group(1)) : "";
            String remarks =
                    office.isEmpty()
                            ? "Member of the Senate of Côte d'Ivoire"
                            : office + " (Côte d'Ivoire)";
            entities.add(entity(ids.next(name), name, remarks, card.group(1)));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Senate of Côte d'Ivoire page listed no senators; the page changed",
                    ListSource.CI_SENATE);
        }
        return entities;
    }

    private static SanctionedEntity entity(String id, String name, String remarks, String image) {
        SanctionedEntity entity =
                new SanctionedEntity(
                        id,
                        EntityType.INDIVIDUAL,
                        ListSource.CI_SENATE,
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
                        List.of("CI"),
                        List.of(),
                        List.of(),
                        List.of(),
                        remarks,
                        List.of(
                                new SanctionsProgram(
                                        "CI-SENATE",
                                        "Member of the Senate of Côte d'Ivoire",
                                        ListSource.CI_SENATE)),
                        null,
                        Instant.now(),
                        Set.of(RiskTopic.PEP),
                        List.of());
        if (!image.startsWith("https://")) {
            return entity;
        }
        return entity.withImages(
                List.of(new EntityImage(image, null, PAGE, "Sénat de Côte d'Ivoire", null)));
    }
}
