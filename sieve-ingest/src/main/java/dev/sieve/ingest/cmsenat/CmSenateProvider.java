package dev.sieve.ingest.cmsenat;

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
 * Fetches the senators of Cameroon from the Senate's page of senators, as politically exposed
 * persons.
 *
 * <p>The page ("Les Sénateurs") shows every senator on one page as a card with a photo, the name,
 * the office or committee seats ("Président du Sénat", "Membre de la commission des Finances ...")
 * and, for some, a short note. The cards of senators who have died stay on the page with "Décédé"
 * or "Décédée" as their office or note; they are kept and marked deceased. Royal styles written
 * before some names ("Sa Majesté", "H.M.") are left out of the name and kept in the remarks. Ids
 * are {@code cm-sen-} plus the member slug the card links to ({@code ?sptp_member=nkili-robert}).
 * Tagged {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://senat.cm/?page_id=869">Sénat du Cameroun: Les Sénateurs</a>
 */
public final class CmSenateProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://senat.cm/?page_id=869";
    private static final Pattern CARD =
            Pattern.compile(
                    "<div class=\"sp-team-item\\b(.*?)(?=<div class=\"sp-team-item\\b|$)",
                    Pattern.DOTALL);
    private static final Pattern SLUG = Pattern.compile("[?&]sptp_member=([A-Za-z0-9_-]+)");
    private static final Pattern NAME =
            Pattern.compile("<h2 class='sptp-member-name-title'>(.*?)</h2>", Pattern.DOTALL);
    private static final Pattern OFFICE =
            Pattern.compile("<h4 class=\"sptp-jop-title\">(.*?)</h4>", Pattern.DOTALL);
    private static final Pattern NOTE =
            Pattern.compile("<div class=\"sptp-member-desc\">(.*?)</div>", Pattern.DOTALL);
    private static final Pattern IMAGE = Pattern.compile("<img\\b[^>]*?\\bsrc=\"([^\"]+)\"");
    private static final Pattern DECEASED =
            Pattern.compile("^D[ée]c[ée]d[ée]e?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern STYLE = Pattern.compile("^(Sa Majesté|S\\.M\\.|H\\.M\\.)\\s+");

    /** Creates a provider that reads the Senate's page of senators. */
    public CmSenateProvider() {
        super(ListSource.CM_SENATE, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the page of senators
     * @param httpClient the HTTP client to use
     */
    public CmSenateProvider(URI uri, HttpClient httpClient) {
        super(ListSource.CM_SENATE, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the page of senators.
     *
     * @param html the page
     * @return one entity per senator card, each once
     * @throws ListIngestionException if the page has no senator cards
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher card = CARD.matcher(html);
        while (card.find()) {
            String c = card.group(1);
            Matcher slug = SLUG.matcher(c);
            Matcher title = NAME.matcher(c);
            if (!slug.find() || !title.find()) {
                continue;
            }
            String name = HtmlTables.text(title.group(1)).strip();
            if (name.isEmpty() || !seen.add(slug.group(1))) {
                continue;
            }
            StringBuilder role = new StringBuilder("Senator of Cameroon");
            Matcher style = STYLE.matcher(name);
            if (style.find()) {
                role.append("; styled ").append(style.group(1));
                name = name.substring(style.end()).strip();
            }
            boolean deceased = false;
            for (Matcher m : List.of(OFFICE.matcher(c), NOTE.matcher(c))) {
                if (!m.find()) {
                    continue;
                }
                String text = HtmlTables.text(m.group(1)).strip();
                if (DECEASED.matcher(text).matches()) {
                    deceased = true;
                } else if (!text.isEmpty()) {
                    role.append("; ").append(text);
                }
            }
            if (deceased) {
                role.append("; marked deceased (Décédé) on the Senate's page");
            }
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "cm-sen-" + slug.group(1),
                            EntityType.INDIVIDUAL,
                            ListSource.CM_SENATE,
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
                            List.of("CM"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "CM-SENATE",
                                            "Senator of Cameroon",
                                            ListSource.CM_SENATE)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            if (deceased) {
                entity = entity.withDeceased(Boolean.TRUE);
            }
            Matcher img = IMAGE.matcher(c);
            if (img.find() && img.group(1).startsWith("https://") && !img.group(1).contains(" ")) {
                entity =
                        entity.withImages(
                                List.of(
                                        new EntityImage(
                                                img.group(1),
                                                null,
                                                DEFAULT_URL,
                                                "Sénat du Cameroun",
                                                null)));
            }
            entities.add(entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Cameroon Senate page had no senators; the page changed", ListSource.CM_SENATE);
        }
        return entities;
    }
}
