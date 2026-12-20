package dev.sieve.ingest.kyjudges;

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
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads one of the Cayman Islands Judicial Administration's pages of judicial officers, which share
 * one layout, as politically exposed persons.
 *
 * <p>Each page has one card per officer with a photo, the name as styled ("Hon. Justice Richard
 * Williams", "Rt. Hon. Sir Bernard Rix KC", "Her Hon. Ms. Vanessa Allard") and the position, such
 * as "Judge of the Grand Court" or "Former Magistrate of the Summary Court". The style ("Rt. Hon.",
 * "His Hon.", "Justice", "Sir") and post-nominals (KC, QC, KCMG, CBE, OBE, MBE, PC, JP) are left
 * out of the name; "His Hon." and "Her Hon." give the gender. A name with a familiar form in
 * brackets ("Robert (Robin) McMillan") gets that form as an alias. Ids are the page's prefix plus
 * the card's post id. Tagged {@link RiskTopic#PEP}, so the public site does not publish these
 * records. Each page is its own {@link ListSource}, read by its own subclass.
 */
abstract class KyCourtJudgesProvider extends AbstractListProvider {

    private static final Pattern CARD =
            Pattern.compile(
                    "<div class=\"[^\"]*\\brt-grid-item\" data-id=\"(\\d+)\">(.*?)(?=<div"
                            + " class=\"[^\"]*\\brt-grid-item\" data-id=|$)",
                    Pattern.DOTALL);
    private static final Pattern NAME =
            Pattern.compile("<span class=\"team-name\">(.*?)</span>", Pattern.DOTALL);
    private static final Pattern POSITION =
            Pattern.compile("<div class=\"tlp-position\">(.*?)</div>", Pattern.DOTALL);
    private static final Pattern IMAGE = Pattern.compile("<img\\b[^>]*?\\bsrc=\"([^\"]+)\"");
    private static final Pattern LINK = Pattern.compile("href=\"(https://judicial\\.ky/[^\"]+)\"");
    private static final Pattern STYLE =
            Pattern.compile(
                    "^(?:(?:The|Rt\\.?|His|Her)\\s+)*Hon(?:ourable)?\\.?\\s+"
                            + "(?:Mr\\.?\\s+|Mrs\\.?\\s+|Ms\\.?\\s+)?"
                            + "(?:Chief\\s+)?(?:Justice\\s+)?(?:Sir\\s+)?");
    private static final Pattern POST_NOMINALS =
            Pattern.compile("(?:,?\\s+(?:KC|QC|KCMG|CBE|OBE|MBE|PC|JP))+$");
    private static final Pattern FAMILIAR =
            Pattern.compile("^(.*?)(\\S+)\\s+\\(([^)]+)\\)\\s+(.+)$");

    /**
     * One page of judicial officers: its list, ids and wording.
     *
     * @param source the list the page's officers belong to
     * @param idPrefix the id prefix, such as {@code ky-gcj-}
     * @param programCode the program code, such as {@code KY-GRAND-COURT}
     * @param programName the program name, such as "Judge of the Grand Court of the Cayman Islands"
     * @param defaultPosition the position used when a card has none
     * @param pageUrl the page, linked from a photo when the card has no page of its own
     * @param label the page's subject in error messages, such as "Grand Court"
     */
    record Court(
            ListSource source,
            String idPrefix,
            String programCode,
            String programName,
            String defaultPosition,
            String pageUrl,
            String label) {

        Court {
            Objects.requireNonNull(source, "source must not be null");
            Objects.requireNonNull(idPrefix, "idPrefix must not be null");
            Objects.requireNonNull(programCode, "programCode must not be null");
            Objects.requireNonNull(programName, "programName must not be null");
            Objects.requireNonNull(defaultPosition, "defaultPosition must not be null");
            Objects.requireNonNull(pageUrl, "pageUrl must not be null");
            Objects.requireNonNull(label, "label must not be null");
        }
    }

    private final Court court;

    /**
     * Creates a provider that reads a page of judicial officers.
     *
     * @param court the page
     */
    KyCourtJudgesProvider(Court court) {
        super(court.source(), URI.create(court.pageUrl()), "text/html");
        this.court = court;
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param court the page
     * @param uri the page's address
     * @param httpClient the HTTP client to use
     */
    KyCourtJudgesProvider(Court court, URI uri, HttpClient httpClient) {
        super(court.source(), uri, "text/html", httpClient, Duration.ofSeconds(60));
        this.court = court;
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8), court);
    }

    /**
     * Builds the entities from a page of judicial officers.
     *
     * @param html the page
     * @param court the page's court
     * @return one entity per card, each once
     * @throws ListIngestionException if the page has no cards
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
            String styled = HtmlTables.text(title.group(1)).strip();
            String name =
                    POST_NOMINALS.matcher(STYLE.matcher(styled).replaceFirst("")).replaceFirst("");
            name = name.strip();
            if (name.isEmpty() || !seen.add(card.group(1))) {
                continue;
            }
            List<NameInfo> aliases = new ArrayList<>();
            Matcher familiar = FAMILIAR.matcher(name);
            if (familiar.matches()) {
                name = familiar.group(1) + familiar.group(2) + " " + familiar.group(4);
                aliases.add(
                        name(
                                familiar.group(1) + familiar.group(3) + " " + familiar.group(4),
                                NameType.AKA));
            }
            Matcher position = POSITION.matcher(c);
            String held = position.find() ? HtmlTables.text(position.group(1)).strip() : "";
            String role =
                    (held.isEmpty() ? court.defaultPosition() : held)
                            + " of the Cayman Islands; styled "
                            + styled;
            SanctionedEntity entity =
                    new SanctionedEntity(
                            court.idPrefix() + card.group(1),
                            EntityType.INDIVIDUAL,
                            court.source(),
                            name(name, NameType.PRIMARY),
                            aliases,
                            List.of(),
                            List.of(),
                            List.of(),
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
            if (styled.startsWith("His ")) {
                entity = entity.withGender(Gender.MALE);
            } else if (styled.startsWith("Her ")) {
                entity = entity.withGender(Gender.FEMALE);
            }
            Matcher img = IMAGE.matcher(c);
            Matcher link = LINK.matcher(c);
            if (img.find() && img.group(1).startsWith("https://") && !img.group(1).contains(" ")) {
                entity =
                        entity.withImages(
                                List.of(
                                        new EntityImage(
                                                img.group(1),
                                                null,
                                                link.find() ? link.group(1) : court.pageUrl(),
                                                "Cayman Islands Law Courts",
                                                null)));
            }
            entities.add(entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Cayman Islands " + court.label() + " page had no judges; the page changed",
                    court.source());
        }
        return entities;
    }

    private static NameInfo name(String full, NameType type) {
        return new NameInfo(
                full, null, null, null, null, type, NameStrength.STRONG, ScriptType.LATIN);
    }
}
