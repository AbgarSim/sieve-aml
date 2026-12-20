package dev.sieve.ingest.smconsiglio;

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
 * Fetches the members of San Marino's Great and General Council (Consiglio Grande e Generale) from
 * the Council's list of members, as politically exposed persons.
 *
 * <p>The page (served as ISO-8859-1) shows the two Captains Regent and then every councillor as a
 * card with photo, name, office and parliamentary group. Ids are {@code sm-cgg-} plus the id of the
 * member's card. Tagged {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a
 *     href="https://www.consigliograndeegenerale.sm/on-line/home/composizione/elenco-consiglieri.html">Consiglio
 *     Grande e Generale</a>
 */
public final class SmConsiglioProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.consigliograndeegenerale.sm/on-line/home/composizione/elenco-consiglieri.html";
    private static final String SITE = "https://www.consigliograndeegenerale.sm";
    private static final Pattern CARD =
            Pattern.compile(
                    "<div id=\"card_(\\d+)\" class=\"membro\">"
                            + "(?:<div class=\"foto fl\"><a title=\"([^\"]*)\"[^>]*>"
                            + "<img alt=\"[^\"]*\" src=\"([^\"]*)\"\\s*/></a></div>)?"
                            + "<h3><a title=\"[^\"]*\" href=\"([^\"]*)\">([^<]*)</a><br/></h3>"
                            + "([^<]*)<br/><br/>"
                            + "(?:<a title=\"[^\"]*\" href=\"[^\"]*\">([^<]*)</a>)?");

    /** Creates a provider that reads the Council's list of members. */
    public SmConsiglioProvider() {
        super(ListSource.SM_CONSIGLIO_GRANDE_E_GENERALE, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the list of members
     * @param httpClient the HTTP client to use
     */
    public SmConsiglioProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.SM_CONSIGLIO_GRANDE_E_GENERALE,
                uri,
                "text/html",
                httpClient,
                Duration.ofSeconds(90));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.ISO_8859_1));
    }

    /**
     * Builds the entities from the list of members.
     *
     * @param html the page
     * @return one entity per member
     */
    static List<SanctionedEntity> parse(String html) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher m = CARD.matcher(html);
        while (m.find()) {
            String id = m.group(1);
            String full = HtmlTables.text(m.group(5));
            if (full.isEmpty() || !seen.add(id)) {
                continue;
            }
            String family = m.group(2) == null ? "" : HtmlTables.text(m.group(2));
            String given = null;
            if (!family.isEmpty() && !family.equals(full) && full.endsWith(" " + family)) {
                given = full.substring(0, full.length() - family.length() - 1);
            } else {
                family = null;
            }
            StringBuilder role =
                    new StringBuilder("Member of the Great and General Council of San Marino");
            String office = HtmlTables.text(m.group(6));
            if (!office.isEmpty() && !office.equals("Consigliere")) {
                role.append("; ").append(office);
            }
            String group = m.group(7) == null ? "" : HtmlTables.text(m.group(7));
            if (!group.isEmpty()) {
                role.append("; group: ").append(group);
            }
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "sm-cgg-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.SM_CONSIGLIO_GRANDE_E_GENERALE,
                            new NameInfo(
                                    full,
                                    given,
                                    family,
                                    null,
                                    null,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of("SM"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "SM-CONSIGLIO",
                                            "Member of the Great and General Council of San Marino",
                                            ListSource.SM_CONSIGLIO_GRANDE_E_GENERALE)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            if (m.group(3) != null && m.group(3).startsWith("/")) {
                entity =
                        entity.withImages(
                                List.of(
                                        new EntityImage(
                                                SITE + m.group(3),
                                                null,
                                                SITE + m.group(4),
                                                "Consiglio Grande e Generale",
                                                null)));
            }
            entities.add(entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Council list of members had no members; the page changed",
                    ListSource.SM_CONSIGLIO_GRANDE_E_GENERALE);
        }
        return entities;
    }
}
