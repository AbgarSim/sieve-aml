package dev.sieve.ingest.qashura;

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
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the members of Qatar's Shura Council from the Council's page of its President and
 * members, as politically exposed persons.
 *
 * <p>The page lists the members of one session, chosen by {@code SessionNumber} in the URL (55 on
 * 19 December 2026). Each card gives a photo, the name styled "H.E. Mr./Ms./Dr. ..." with a
 * trailing slash, the office (Speaker, Deputy Speaker or member) and a link to the member's page.
 * The style is removed from the name; "Mr." and "Ms." give the gender. Ids are {@code qa-shura-}
 * plus the member page's slug in lower case. Tagged {@link RiskTopic#PEP}, so the public site does
 * not publish these records. The session number in the URL changes with each new session.
 *
 * @see <a href="https://www.shura.qa/en/Pages/About-Council/President-and-Members">Shura Council,
 *     President and members</a>
 */
public final class QaShuraCouncilProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.shura.qa/en/Pages/About-Council/President-and-Members?SessionNumber=55";
    private static final Pattern CARD =
            Pattern.compile(
                    "<div class=\"card-header\">\\s*<img\\s+src=\"([^\"]+)\"(.*?)"
                            + "href=\"/en/Pages/About-Council/President-and-Members/Members/([^\"]+)\""
                            + ".*?<span class=\"h5\">(.*?)</span>.*?<h4>(.*?)</h4>",
                    Pattern.DOTALL);
    private static final Pattern STYLE =
            Pattern.compile("^(?:H\\.\\s?E\\.?|Mr\\.?|Mrs\\.?|Ms\\.?|Dr\\.?|Eng\\.?|Prof\\.?)\\s+");

    /** Creates a provider that reads the Council's page of members. */
    public QaShuraCouncilProvider() {
        super(ListSource.QA_SHURA_COUNCIL, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the page of members
     * @param httpClient the HTTP client to use
     */
    public QaShuraCouncilProvider(URI uri, HttpClient httpClient) {
        super(ListSource.QA_SHURA_COUNCIL, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the member cards of the page.
     *
     * @param html the page
     * @return one entity per member, each once
     * @throws ListIngestionException if the page lists no members
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher card = CARD.matcher(html);
        while (card.find()) {
            String slug = card.group(3).strip().toLowerCase(Locale.ROOT);
            String styled = HtmlTables.text(card.group(4)).replaceAll("\\s*/$", "");
            if (styled.isEmpty() || !seen.add(slug)) {
                continue;
            }
            Gender gender = null;
            String name = styled;
            for (Matcher m = STYLE.matcher(name); m.find(); m = STYLE.matcher(name)) {
                String style = m.group().strip();
                if (style.equals("Mr.") || style.equals("Mr")) {
                    gender = Gender.MALE;
                } else if (style.startsWith("Ms") || style.startsWith("Mrs")) {
                    gender = Gender.FEMALE;
                }
                name = name.substring(m.end());
            }
            String office = HtmlTables.text(card.group(5));
            String remarks =
                    office.isEmpty() || office.equals("Member of the Shura Council")
                            ? "Member of the Shura Council of Qatar"
                            : office + ", Shura Council of Qatar";
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "qa-shura-" + slug,
                            EntityType.INDIVIDUAL,
                            ListSource.QA_SHURA_COUNCIL,
                            new NameInfo(
                                    name.strip(),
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
                            List.of("QA"),
                            List.of(),
                            List.of(),
                            List.of(),
                            remarks,
                            List.of(
                                    new SanctionsProgram(
                                            "QA-SHURA-COUNCIL",
                                            "Member of the Shura Council of Qatar",
                                            ListSource.QA_SHURA_COUNCIL)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            if (gender != null) {
                entity = entity.withGender(gender);
            }
            String image = HtmlTables.text(card.group(1));
            if (image.startsWith("https://")) {
                entity =
                        entity.withImages(
                                List.of(
                                        new EntityImage(
                                                image,
                                                null,
                                                "https://www.shura.qa/en/Pages/About-Council/"
                                                        + "President-and-Members/Members/"
                                                        + card.group(3).strip(),
                                                "Shura Council of Qatar",
                                                null)));
            }
            entities.add(entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Shura Council page listed no members; the page changed",
                    ListSource.QA_SHURA_COUNCIL);
        }
        return entities;
    }
}
