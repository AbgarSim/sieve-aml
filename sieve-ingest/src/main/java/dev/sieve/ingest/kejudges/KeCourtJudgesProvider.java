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
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads one of the Judiciary of Kenya's pages of judges, which share one layout, as politically
 * exposed persons.
 *
 * <p>Each page has one card per judge with a photo, the name as styled ("Hon. Lady Justice Dorah
 * Chepkwony", "Hon. Mr. Justice Kanyi Kimondo", "Hon. Justice (Dr) Joseph K. Sergon") and the
 * designation ("Judge, High Court", "Judge, Court of Appeal"). The style, academic titles and
 * post-nominal honours (EBS, OGW, SC, JA, FCIArb) are left out of the name and kept in the remarks;
 * "Lady Justice" and "Mr. Justice" give the gender. The biographies on the cards are not read. Ids
 * are the court's prefix plus the card's post id. Tagged {@link RiskTopic#PEP}, so the public site
 * does not publish these records. Each court is its own {@link ListSource}, read by its own
 * subclass.
 */
abstract class KeCourtJudgesProvider extends AbstractListProvider {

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
                    "^(?:Hon\\.?\\s*)?(?:\\((?:Prof|Dr)\\)\\.?\\s*)?((?i:lady)\\s+|Mr\\.?\\s+)?"
                            + "Justice\\s+"
                            + "(?:(?:Prof|Dr|Ms|Mrs|Mr)\\.?\\s+|\\((?:Prof|Dr)\\)\\.?\\s+)*");
    private static final Pattern HONOURS = Pattern.compile("(?:,\\s*(?:[A-Z]{2,4}|FCIArb))+$");
    private static final Pattern DASH = Pattern.compile("\\s*[–-]\\s*");

    /**
     * One court's page: its list, ids and wording.
     *
     * @param source the list the court's judges belong to
     * @param idPrefix the id prefix, such as {@code ke-hcj-}
     * @param programCode the program code, such as {@code KE-HIGH-COURT}
     * @param programName the program name, such as "Judge of the High Court of Kenya"
     * @param defaultDesignation the designation used when a card has none
     * @param designationSuffix what follows the designation in the remarks, such as " of Kenya"
     * @param label the court's name in error messages, such as "High Court"
     */
    record Court(
            ListSource source,
            String idPrefix,
            String programCode,
            String programName,
            String defaultDesignation,
            String designationSuffix,
            String label) {

        Court {
            Objects.requireNonNull(source, "source must not be null");
            Objects.requireNonNull(idPrefix, "idPrefix must not be null");
            Objects.requireNonNull(programCode, "programCode must not be null");
            Objects.requireNonNull(programName, "programName must not be null");
            Objects.requireNonNull(defaultDesignation, "defaultDesignation must not be null");
            Objects.requireNonNull(designationSuffix, "designationSuffix must not be null");
            Objects.requireNonNull(label, "label must not be null");
        }
    }

    private final Court court;

    /**
     * Creates a provider that reads a court's page.
     *
     * @param court the court
     * @param uri the court's page of judges
     */
    KeCourtJudgesProvider(Court court, URI uri) {
        super(court.source(), uri, "text/html");
        this.court = court;
    }

    /**
     * Creates a provider with a custom HTTP client (for testing).
     *
     * @param court the court
     * @param uri the court's page of judges
     * @param httpClient the HTTP client to use
     */
    KeCourtJudgesProvider(Court court, URI uri, HttpClient httpClient) {
        super(court.source(), uri, "text/html", httpClient, Duration.ofSeconds(90));
        this.court = court;
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8), court);
    }

    /**
     * Builds the entities from a court's page of judges.
     *
     * @param html the page
     * @param court the court the page lists
     * @return one entity per judge card, each once
     * @throws ListIngestionException if the page has no judge cards
     */
    static List<SanctionedEntity> parse(String html, Court court) throws ListIngestionException {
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
                    (held.isEmpty() ? court.defaultDesignation() : held)
                            + court.designationSuffix()
                            + "; styled "
                            + styled;
            SanctionedEntity entity =
                    new SanctionedEntity(
                            court.idPrefix() + card.group(1),
                            EntityType.INDIVIDUAL,
                            court.source(),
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
                                            court.programCode(),
                                            court.programName(),
                                            court.source())),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            String p = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
            if (p.startsWith("lady")) {
                entity = entity.withGender(Gender.FEMALE);
            } else if (p.startsWith("mr")) {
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
                    "Kenya " + court.label() + " page had no judges; the page changed",
                    court.source());
        }
        return entities;
    }
}
