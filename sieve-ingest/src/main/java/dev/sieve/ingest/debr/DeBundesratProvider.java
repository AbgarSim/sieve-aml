package dev.sieve.ingest.debr;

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
 * Fetches the members of the German Bundesrat from the Bundesrat's members page, as politically
 * exposed persons.
 *
 * <p>The page with the filter "Alle" lists every member and deputy member the state governments
 * have appointed, with photo, name, party, state and government offices. Ids are {@code de-br-}
 * plus the state code and the key of the member's page on the Bundesrat's site. Tagged {@link
 * RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://www.bundesrat.de/DE/bundesrat/mitglieder/mitglieder-node.html">Bundesrat
 *     members</a>
 */
public final class DeBundesratProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.bundesrat.de/DE/bundesrat/mitglieder/mitglieder-node.html"
                    + "?param3=Alle&param2=member&param1=state-1";
    private static final Pattern CARD =
            Pattern.compile("<li class=\"(?:even|odd)\">(.*?)</li>", Pattern.DOTALL);
    private static final Pattern PAGE =
            Pattern.compile(
                    "<h2>\\s*<a href=\"(https://www\\.bundesrat\\.de/SharedDocs/personen/DE/laender/"
                            + "([a-z]{2})/([a-z0-9-]+)\\.html)\">(.*?)</a>",
                    Pattern.DOTALL);
    private static final Pattern PARTY =
            Pattern.compile("<span class=\"organization-name\">([^<]*)</span>");
    private static final Pattern STATE = Pattern.compile("<p class=\"state\">([^<]*)</p>");
    private static final Pattern OFFICE = Pattern.compile("<h3>([^<]*)</h3>");
    private static final Pattern PHOTO =
            Pattern.compile(
                    "<img src=\"(https://www\\.bundesrat\\.de/[^\"]+)\"[^>]*class=\"photo\"");
    private static final Pattern TITLES = Pattern.compile("^(?:(?:Prof|Dr)\\.\\s+)+");

    /** Creates a provider that reads the Bundesrat's members page. */
    public DeBundesratProvider() {
        super(ListSource.DE_BUNDESRAT, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the members page
     * @param httpClient the HTTP client to use
     */
    public DeBundesratProvider(URI uri, HttpClient httpClient) {
        super(ListSource.DE_BUNDESRAT, uri, "text/html", httpClient, Duration.ofSeconds(90));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the members page.
     *
     * @param html the page
     * @return one entity per member
     */
    static List<SanctionedEntity> parse(String html) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher card = CARD.matcher(html);
        while (card.find()) {
            String block = card.group(1);
            Matcher page = PAGE.matcher(block);
            if (!page.find()) {
                continue;
            }
            String id = "de-br-" + page.group(2) + "-" + page.group(3);
            String shown = page.group(4);
            int bar = shown.indexOf("&nbsp;&#x007C;");
            String name =
                    TITLES.matcher(HtmlTables.text(bar < 0 ? shown : shown.substring(0, bar)))
                            .replaceFirst("");
            if (name.isEmpty() || !seen.add(id)) {
                continue;
            }
            StringBuilder role = new StringBuilder("Member of the Bundesrat of Germany");
            Matcher state = STATE.matcher(block);
            if (state.find() && !HtmlTables.text(state.group(1)).isEmpty()) {
                role.append(" for ").append(HtmlTables.text(state.group(1)));
            }
            Matcher office = OFFICE.matcher(block);
            while (office.find()) {
                String o = HtmlTables.text(office.group(1));
                if (!o.isEmpty()) {
                    role.append("; ").append(o);
                }
            }
            Matcher party = PARTY.matcher(block);
            if (party.find() && !HtmlTables.text(party.group(1)).isEmpty()) {
                role.append("; party: ").append(HtmlTables.text(party.group(1)));
            }
            SanctionedEntity entity =
                    new SanctionedEntity(
                            id,
                            EntityType.INDIVIDUAL,
                            ListSource.DE_BUNDESRAT,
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
                            List.of("DE"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "DE-BUNDESRAT",
                                            "Member of the Bundesrat of Germany",
                                            ListSource.DE_BUNDESRAT)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            Matcher photo = PHOTO.matcher(block);
            if (photo.find()) {
                entity =
                        entity.withImages(
                                List.of(
                                        new EntityImage(
                                                photo.group(1).replace("&amp;", "&"),
                                                null,
                                                page.group(1),
                                                "Bundesrat",
                                                null)));
            }
            entities.add(entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Bundesrat members page had no members; the page changed",
                    ListSource.DE_BUNDESRAT);
        }
        return entities;
    }
}
