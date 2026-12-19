package dev.sieve.ingest.adconsell;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityImage;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Gender;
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
 * Fetches the members of Andorra's parliament, the General Council (Consell General), from the
 * Council's page of current councillors, as politically exposed persons.
 *
 * <p>The page lists the 28 councillors with photo, name and office (síndic general, subsíndica,
 * secretary of the Sindicatura or conseller/consellera general, which gives the gender). Ids are
 * {@code ad-cg-} plus the key of the councillor's page on the Council's site. Tagged {@link
 * RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://www.consellgeneral.ad/ca/composicio-actual/consellers-generals">Consell
 *     General d'Andorra</a>
 */
public final class AdConsellGeneralProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.consellgeneral.ad/ca/composicio-actual/consellers-generals";
    private static final String PAGES =
            "https://www\\.consellgeneral\\.ad/ca/composicio-actual/consellers-generals/";
    private static final Pattern TILE =
            Pattern.compile(
                    "<img src=\"("
                            + PAGES
                            + "([^\"/]+)/foto_thumb)\"[^>]*class=\"tileImage\"[^>]*>"
                            + "\\s*</div>\\s*</div>\\s*<h3 class=\"tileHeadline\">\\s*"
                            + "<a href=\"("
                            + PAGES
                            + "([^\"/]+))\" class=\"summary url[^\"]*\">([^<]*)</a>"
                            + "\\s*</h3>\\s*(?:<p class=\"tileBody\">\\s*"
                            + "<span class=\"description\">([^<]*)</span>)?");

    /** Creates a provider that reads the Council's page of current councillors. */
    public AdConsellGeneralProvider() {
        super(ListSource.AD_CONSELL_GENERAL, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the page of councillors
     * @param httpClient the HTTP client to use
     */
    public AdConsellGeneralProvider(URI uri, HttpClient httpClient) {
        super(ListSource.AD_CONSELL_GENERAL, uri, "text/html", httpClient, Duration.ofSeconds(90));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the page of councillors.
     *
     * @param html the page
     * @return one entity per councillor
     */
    static List<SanctionedEntity> parse(String html) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher m = TILE.matcher(html);
        while (m.find()) {
            String key = m.group(4);
            String name = HtmlTables.text(m.group(5));
            if (!key.equals(m.group(2)) || name.isEmpty() || !seen.add(key)) {
                continue;
            }
            String office = m.group(6) == null ? "" : HtmlTables.text(m.group(6));
            StringBuilder role = new StringBuilder("Member of the General Council of Andorra");
            if (!office.isEmpty()
                    && !office.equalsIgnoreCase("Conseller general")
                    && !office.equalsIgnoreCase("Consellera general")) {
                role.append("; ").append(office);
            }
            SanctionedEntity entity =
                    new SanctionedEntity(
                                    "ad-cg-" + key,
                                    EntityType.INDIVIDUAL,
                                    ListSource.AD_CONSELL_GENERAL,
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
                                    List.of("AD"),
                                    List.of(),
                                    List.of(),
                                    List.of(),
                                    role.toString(),
                                    List.of(
                                            new SanctionsProgram(
                                                    "AD-CONSELL-GENERAL",
                                                    "Member of the General Council of Andorra",
                                                    ListSource.AD_CONSELL_GENERAL)),
                                    null,
                                    Instant.now(),
                                    Set.of(RiskTopic.PEP),
                                    List.of())
                            .withImages(
                                    List.of(
                                            new EntityImage(
                                                    m.group(1),
                                                    null,
                                                    m.group(3),
                                                    "Consell General d'Andorra",
                                                    null)));
            if (office.equalsIgnoreCase("Conseller general")) {
                entity = entity.withGender(Gender.MALE);
            } else if (office.equalsIgnoreCase("Consellera general")) {
                entity = entity.withGender(Gender.FEMALE);
            }
            entities.add(entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "General Council page had no councillors; the page changed",
                    ListSource.AD_CONSELL_GENERAL);
        }
        return entities;
    }
}
