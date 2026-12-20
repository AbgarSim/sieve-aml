package dev.sieve.ingest.sbparl;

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
 * Fetches the members of the National Parliament of Solomon Islands from the Parliament's list of
 * current members, as politically exposed persons.
 *
 * <p>The page ("Current Members of Parliament (2024 - 2028)") has one card per member with a photo,
 * the name styled "Hon." and the constituency ("Member of Parliament for ... Constituency"). A
 * member who died in office keeps the card with a note such as "(Died in Office - 15th Oct, 2026)";
 * such members are marked deceased and the note is kept in the remarks. The page gives no ids, so
 * ids are {@code sb-mp-} plus a hash of the name. Tagged {@link RiskTopic#PEP}, so the public site
 * does not publish these records.
 *
 * @see <a href="https://parliament.gov.sb/members/themembers/">National Parliament of Solomon
 *     Islands, current members</a>
 */
public final class SbParliamentProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://parliament.gov.sb/members/themembers/";
    private static final Pattern CARD =
            Pattern.compile(
                    "<div class=\"mp-card\"[^>]*>(.*?)<p class=\"card-text\">(.*?)</p>",
                    Pattern.DOTALL);
    private static final Pattern TITLE =
            Pattern.compile("<h5 class=\"card-title\">(.*?)</h5>", Pattern.DOTALL);
    private static final Pattern NOTE = Pattern.compile("<h6>(.*?)</h6>", Pattern.DOTALL);
    private static final Pattern IMAGE = Pattern.compile("<img\\s+src=\"([^\"]+)\"");
    private static final Pattern STYLE = Pattern.compile("^(?:(?:Hon\\.?|Honourable|Dr\\.?)\\s+)+");
    private static final Pattern SEAT =
            Pattern.compile("^Member of Parliament for\\s+(.*?)(?:\\s+Constituency)?$");

    /** Creates a provider that reads the Parliament's list of current members. */
    public SbParliamentProvider() {
        super(ListSource.SB_NATIONAL_PARLIAMENT, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the list of current members
     * @param httpClient the HTTP client to use
     */
    public SbParliamentProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.SB_NATIONAL_PARLIAMENT,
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
     * Builds the entities from the member cards of the page.
     *
     * @param html the page
     * @return one entity per member
     * @throws ListIngestionException if the page lists no members
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        StableIds ids = new StableIds("sb-mp-");
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher card = CARD.matcher(html);
        while (card.find()) {
            Matcher title = TITLE.matcher(card.group(1));
            if (!title.find()) {
                continue;
            }
            String name = STYLE.matcher(HtmlTables.text(title.group(1))).replaceAll("").strip();
            if (name.isEmpty()) {
                continue;
            }
            StringBuilder role =
                    new StringBuilder("Member of the National Parliament of Solomon Islands");
            Matcher seat = SEAT.matcher(HtmlTables.text(card.group(2)));
            if (seat.find()) {
                role.append("; constituency: ").append(seat.group(1));
            }
            Matcher note = NOTE.matcher(card.group(1));
            String noted = note.find() ? HtmlTables.text(note.group(1)) : "";
            if (!noted.isEmpty()) {
                role.append("; ").append(noted.replaceAll("^\\(|\\)$", ""));
            }
            SanctionedEntity entity = entity(ids.next(name), name, role.toString());
            if (noted.toLowerCase(java.util.Locale.ROOT).contains("died")) {
                entity = entity.withDeceased(Boolean.TRUE);
            }
            Matcher img = IMAGE.matcher(card.group(1));
            if (img.find()) {
                entity =
                        entity.withImages(
                                List.of(
                                        new EntityImage(
                                                URI.create(DEFAULT_URL)
                                                        .resolve(img.group(1).replace(" ", "%20"))
                                                        .toString(),
                                                null,
                                                DEFAULT_URL,
                                                "National Parliament of Solomon Islands",
                                                null)));
            }
            entities.add(entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Solomon Islands Parliament page listed no members; the page changed",
                    ListSource.SB_NATIONAL_PARLIAMENT);
        }
        return entities;
    }

    private static SanctionedEntity entity(String id, String name, String remarks) {
        return new SanctionedEntity(
                id,
                EntityType.INDIVIDUAL,
                ListSource.SB_NATIONAL_PARLIAMENT,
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
                List.of("SB"),
                List.of(),
                List.of(),
                List.of(),
                remarks,
                List.of(
                        new SanctionsProgram(
                                "SB-NATIONAL-PARLIAMENT",
                                "Member of the National Parliament of Solomon Islands",
                                ListSource.SB_NATIONAL_PARLIAMENT)),
                null,
                Instant.now(),
                Set.of(RiskTopic.PEP),
                List.of());
    }
}
