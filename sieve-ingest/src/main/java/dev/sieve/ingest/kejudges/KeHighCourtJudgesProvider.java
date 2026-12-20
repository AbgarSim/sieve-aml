package dev.sieve.ingest.kejudges;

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
 * Fetches the judges of the High Court of Kenya from the Judiciary's page of High Court judges, as
 * politically exposed persons.
 *
 * <p>The page has one card per judge with a photo, the name as styled ("Hon. Lady Justice Dorah
 * Chepkwony", "Hon. Mr. Justice Kanyi Kimondo", "Hon. Justice (Dr) Joseph K. Sergon") and the
 * designation ("Judge, High Court", "Principal Judge, High Court"). The style, academic titles and
 * post-nominal honours (EBS, OGW, SC) are left out of the name and kept in the remarks; "Lady
 * Justice" and "Mr. Justice" give the gender. The biographies on the cards are not read. Ids are
 * {@code ke-hcj-} plus the card's post id. Tagged {@link RiskTopic#PEP}, so the public site does
 * not publish these records.
 *
 * @see <a href="https://judiciary.go.ke/high-court-judges/">The Judiciary of Kenya: High Court
 *     judges</a>
 */
public final class KeHighCourtJudgesProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://judiciary.go.ke/high-court-judges/";
    private static final Pattern CARD =
            Pattern.compile(
                    "<div class=\"wpb-team-default-item\\b[^\"]*\\bpost-(\\d+) wpb_team_members"
                            + "[^\"]*\">(.*?)(?=<div class=\"wpb-team-default-item\\b|$)",
                    Pattern.DOTALL);
    private static final Pattern NAME =
            Pattern.compile(
                    "<h5 class=\"wpb-otm-name\"><a href=\"([^\"]+)\">(.*?)</a>", Pattern.DOTALL);
    private static final Pattern DESIGNATION =
            Pattern.compile("<span class=\"designation\">(.*?)</span>", Pattern.DOTALL);
    private static final Pattern IMAGE = Pattern.compile("<img\\b[^>]*?\\bsrc=\"([^\"]+)\"");
    private static final Pattern STYLE =
            Pattern.compile(
                    "^Hon\\.?\\s*(Lady\\s+|Mr\\.?\\s+)?Justice\\s+"
                            + "(?:(?:Prof|Dr|Ms|Mrs|Mr)\\.?\\s+|\\((?:Prof|Dr)\\)\\.?\\s+)*");
    private static final Pattern HONOURS = Pattern.compile("(?:,\\s*[A-Z]{2,4})+$");
    private static final Pattern DASH = Pattern.compile("\\s*[–-]\\s*");

    /** Creates a provider that reads the Judiciary's page of High Court judges. */
    public KeHighCourtJudgesProvider() {
        super(ListSource.KE_HIGH_COURT_JUDGES, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the page of High Court judges
     * @param httpClient the HTTP client to use
     */
    public KeHighCourtJudgesProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.KE_HIGH_COURT_JUDGES,
                uri,
                "text/html",
                httpClient,
                Duration.ofSeconds(90));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the page of High Court judges.
     *
     * @param html the page
     * @return one entity per judge card, each once
     * @throws ListIngestionException if the page has no judge cards
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher card = CARD.matcher(html);
        while (card.find()) {
            String c = card.group(2);
            Matcher title = NAME.matcher(c);
            if (!title.find()) {
                continue;
            }
            String styled = HtmlTables.text(title.group(2)).strip();
            Matcher style = STYLE.matcher(styled);
            String prefix = null;
            String name = styled;
            if (style.find()) {
                prefix = style.group(1);
                name = styled.substring(style.end());
            }
            name = HONOURS.matcher(name.strip()).replaceFirst("");
            name = DASH.matcher(name).replaceAll("-").strip();
            if (name.isEmpty() || !seen.add(card.group(1))) {
                continue;
            }
            Matcher designation = DESIGNATION.matcher(c);
            String held = designation.find() ? HtmlTables.text(designation.group(1)).strip() : "";
            String role =
                    (held.isEmpty() ? "Judge, High Court" : held) + " of Kenya; styled " + styled;
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "ke-hcj-" + card.group(1),
                            EntityType.INDIVIDUAL,
                            ListSource.KE_HIGH_COURT_JUDGES,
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
                            List.of("KE"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role,
                            List.of(
                                    new SanctionsProgram(
                                            "KE-HIGH-COURT",
                                            "Judge of the High Court of Kenya",
                                            ListSource.KE_HIGH_COURT_JUDGES)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            if (prefix != null && prefix.startsWith("Lady")) {
                entity = entity.withGender(Gender.FEMALE);
            } else if (prefix != null && prefix.startsWith("Mr")) {
                entity = entity.withGender(Gender.MALE);
            }
            Matcher img = IMAGE.matcher(c);
            if (img.find() && img.group(1).startsWith("https://") && !img.group(1).contains(" ")) {
                entity =
                        entity.withImages(
                                List.of(
                                        new EntityImage(
                                                img.group(1),
                                                null,
                                                title.group(1),
                                                "The Judiciary of Kenya",
                                                null)));
            }
            entities.add(entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Kenya High Court page had no judges; the page changed",
                    ListSource.KE_HIGH_COURT_JUDGES);
        }
        return entities;
    }
}
