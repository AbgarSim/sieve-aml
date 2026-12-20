package dev.sieve.ingest.kyjudges;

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
 * Fetches the judges of the Grand Court of the Cayman Islands, sitting and former, from the
 * Judicial Administration's page of Grand Court judges, as politically exposed persons.
 *
 * <p>The page has one card per judge with a photo, the name as styled ("Hon. Justice Richard
 * Williams", "Hon. Nigel Clifford KC") and the position: "Judge of the Grand Court" for the sitting
 * judges and, in a folded section below them, "Former Judge of the Grand Court". The style ("Hon.",
 * "Justice") and post-nominals (KC, QC, CBE, OBE, MBE) are left out of the name; a name with a
 * familiar form in brackets ("Robert (Robin) McMillan") gets that form as an alias. Ids are {@code
 * ky-gcj-} plus the card's post id. Tagged {@link RiskTopic#PEP}, so the public site does not
 * publish these records.
 *
 * @see <a href="https://judicial.ky/grand-court-judges/">Cayman Islands Law Courts: Judges of the
 *     Grand Court</a>
 */
public final class KyGrandCourtJudgesProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://judicial.ky/grand-court-judges/";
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
                    "^(?:The\\s+)?Hon(?:ourable)?\\.?\\s+(?:Mr\\.?\\s+|Mrs\\.?\\s+|Ms\\.?\\s+)?"
                            + "(?:Chief\\s+)?(?:Justice\\s+)?");
    private static final Pattern POST_NOMINALS =
            Pattern.compile("(?:,?\\s+(?:KC|QC|CBE|OBE|MBE|JP))+$");
    private static final Pattern FAMILIAR =
            Pattern.compile("^(.*?)(\\S+)\\s+\\(([^)]+)\\)\\s+(.+)$");

    /** Creates a provider that reads the page of Grand Court judges. */
    public KyGrandCourtJudgesProvider() {
        super(ListSource.KY_GRAND_COURT_JUDGES, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the page of Grand Court judges
     * @param httpClient the HTTP client to use
     */
    public KyGrandCourtJudgesProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.KY_GRAND_COURT_JUDGES,
                uri,
                "text/html",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the page of Grand Court judges.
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
                    (held.isEmpty() ? "Judge of the Grand Court" : held)
                            + " of the Cayman Islands; styled "
                            + styled;
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "ky-gcj-" + card.group(1),
                            EntityType.INDIVIDUAL,
                            ListSource.KY_GRAND_COURT_JUDGES,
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
                                            "KY-GRAND-COURT",
                                            "Judge of the Grand Court of the Cayman Islands",
                                            ListSource.KY_GRAND_COURT_JUDGES)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            Matcher img = IMAGE.matcher(c);
            Matcher link = LINK.matcher(c);
            if (img.find() && img.group(1).startsWith("https://") && !img.group(1).contains(" ")) {
                entity =
                        entity.withImages(
                                List.of(
                                        new EntityImage(
                                                img.group(1),
                                                null,
                                                link.find() ? link.group(1) : DEFAULT_URL,
                                                "Cayman Islands Law Courts",
                                                null)));
            }
            entities.add(entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Cayman Islands Grand Court page had no judges; the page changed",
                    ListSource.KY_GRAND_COURT_JUDGES);
        }
        return entities;
    }

    private static NameInfo name(String full, NameType type) {
        return new NameInfo(
                full, null, null, null, null, type, NameStrength.STRONG, ScriptType.LATIN);
    }
}
