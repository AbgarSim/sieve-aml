package dev.sieve.ingest.bysovrep;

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
 * Fetches the members of the Council of the Republic of the National Assembly of Belarus from the
 * Council's English list of senators, as politically exposed persons.
 *
 * <p>The page lists every senator alphabetically with photo, name (family name first, in English
 * transliteration), committee post and how the senator was elected or appointed. Ids are {@code
 * by-cr-} plus the Council's id at the end of the senator's page address. Tagged {@link
 * RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://sovrep.gov.by/en/senators-en/">Council of the Republic of the National
 *     Assembly of the Republic of Belarus</a>
 */
public final class ByCouncilOfTheRepublicProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://sovrep.gov.by/en/senators-en/";
    private static final String ROLE = "Member of the Council of the Republic of Belarus";
    private static final Pattern ITEM_START = Pattern.compile("<div class=\"senator_item\">");
    private static final Pattern ITEM_END =
            Pattern.compile("<a\\s+name=\"letter_|<div class=\"pages\">");
    private static final Pattern TITLE =
            Pattern.compile(
                    "<a class=\"senator_item_title\" href=\"(https://sovrep\\.gov\\.by/en/senators-en/"
                            + "view/[a-z0-9-]*?-(\\d+)/)\"\\s*title=\"([^\"]*)\">([^<]*)</a>");
    private static final Pattern PHOTO = Pattern.compile("<img src=\"(https://[^\"]+)\"");
    private static final String TEXT = "<div class=\"senator_item_text\">";

    /** Creates a provider that reads the Council's list of senators. */
    public ByCouncilOfTheRepublicProvider() {
        super(ListSource.BY_COUNCIL_OF_THE_REPUBLIC, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the list of senators
     * @param httpClient the HTTP client to use
     */
    public ByCouncilOfTheRepublicProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.BY_COUNCIL_OF_THE_REPUBLIC,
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
     * Builds the entities from the list of senators.
     *
     * @param html the page
     * @return one entity per senator
     */
    static List<SanctionedEntity> parse(String html) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        List<Integer> starts = new ArrayList<>();
        Matcher s = ITEM_START.matcher(html);
        while (s.find()) {
            starts.add(s.end());
        }
        for (int i = 0; i < starts.size(); i++) {
            int end = i + 1 < starts.size() ? starts.get(i + 1) : html.length();
            String block = html.substring(starts.get(i), end);
            Matcher cut = ITEM_END.matcher(block);
            if (cut.find()) {
                block = block.substring(0, cut.start());
            }
            Matcher title = TITLE.matcher(block);
            if (!title.find()) {
                continue;
            }
            String id = title.group(2);
            String full = HtmlTables.text(title.group(4));
            if (full.isEmpty() || !seen.add(id)) {
                continue;
            }
            String family = HtmlTables.text(title.group(3));
            String given = null;
            if (!family.isEmpty() && full.startsWith(family + " ")) {
                given = full.substring(family.length() + 1);
            } else {
                family = null;
            }
            int text = block.indexOf(TEXT);
            List<String> lines =
                    text < 0 ? List.of() : HtmlTables.lines(block.substring(text + TEXT.length()));
            String remarks = lines.isEmpty() ? ROLE : ROLE + "; " + String.join("; ", lines);
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "by-cr-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.BY_COUNCIL_OF_THE_REPUBLIC,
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
                            List.of("BY"),
                            List.of(),
                            List.of(),
                            List.of(),
                            remarks,
                            List.of(
                                    new SanctionsProgram(
                                            "BY-COUNCIL-OF-THE-REPUBLIC",
                                            ROLE,
                                            ListSource.BY_COUNCIL_OF_THE_REPUBLIC)),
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
                                                photo.group(1),
                                                null,
                                                title.group(1),
                                                "Council of the Republic of the National Assembly"
                                                        + " of the Republic of Belarus",
                                                null)));
            }
            entities.add(entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Council of the Republic list had no senators; the page changed",
                    ListSource.BY_COUNCIL_OF_THE_REPUBLIC);
        }
        return entities;
    }
}
