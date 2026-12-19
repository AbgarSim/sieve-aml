package dev.sieve.ingest.kimaneaba;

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
 * Fetches the members of Kiribati's parliament, the Maneaba ni Maungatabu, from the parliament's
 * current members page, as politically exposed persons.
 *
 * <p>The page carries one table with a row per member: name with photo, constituency and party
 * (blank for some members). The honorific before the name ({@code Hon.}, {@code H.E}, and a
 * following {@code Dr}) is moved to the name's title. The page publishes no ids, so ids are {@code
 * ki-mp-} plus a hash of the name. Tagged {@link RiskTopic#PEP}, so the public site does not
 * publish these records.
 *
 * @see <a href="https://www.parliament.gov.ki/index.php/members/current-members">Maneaba ni
 *     Maungatabu, current members</a>
 */
public final class KiManeabaProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.parliament.gov.ki/index.php/members/current-members";
    private static final URI BASE = URI.create(DEFAULT_URL);
    private static final Pattern HONORIFIC =
            Pattern.compile("^((?:Hon\\.?|H\\.\\s?E\\.?)(?:\\s*Dr\\.?(?=\\s))?)\\s*(.+)$");
    private static final Pattern IMAGE = Pattern.compile("<img\\b[^>]*\\bsrc=\"([^\"]+)\"");

    /** Creates a provider that reads the parliament's current members page. */
    public KiManeabaProvider() {
        super(ListSource.KI_MANEABA, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the current members page
     * @param httpClient the HTTP client to use
     */
    public KiManeabaProvider(URI uri, HttpClient httpClient) {
        super(ListSource.KI_MANEABA, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the current members page.
     *
     * @param html the page, decoded as UTF-8
     * @return one entity per member
     * @throws ListIngestionException if the page has no members table or no rows
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        StableIds ids = new StableIds("ki-mp-");
        List<SanctionedEntity> entities = new ArrayList<>();
        for (List<List<String>> table : HtmlTables.tables(html)) {
            if (table.isEmpty() || !HtmlTables.text(table.get(0).get(0)).equals("Member")) {
                continue;
            }
            for (List<String> row : table.subList(1, table.size())) {
                String shown = HtmlTables.text(row.get(0));
                if (row.size() < 2 || shown.isEmpty()) {
                    continue;
                }
                String title = null;
                String name = shown;
                Matcher h = HONORIFIC.matcher(shown);
                if (h.matches()) {
                    title = h.group(1).replaceAll("\\s+", " ").strip();
                    name = h.group(2).strip();
                }
                StringBuilder role = new StringBuilder("Member of the Maneaba ni Maungatabu");
                String constituency = HtmlTables.text(row.get(1));
                if (!constituency.isEmpty()) {
                    role.append(" for ").append(constituency);
                }
                role.append(" (Kiribati)");
                String party = row.size() > 2 ? HtmlTables.text(row.get(2)) : "";
                if (!party.isEmpty()) {
                    role.append("; party: ").append(party);
                }
                Matcher img = IMAGE.matcher(row.get(0));
                entities.add(
                        entity(
                                ids.next(name),
                                name,
                                title,
                                role.toString(),
                                img.find() ? img.group(1) : null));
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Current members page had no members table rows; the page changed",
                    ListSource.KI_MANEABA);
        }
        return entities;
    }

    private static SanctionedEntity entity(
            String id, String name, String title, String remarks, String image) {
        SanctionedEntity entity =
                new SanctionedEntity(
                        id,
                        EntityType.INDIVIDUAL,
                        ListSource.KI_MANEABA,
                        new NameInfo(
                                name,
                                null,
                                null,
                                null,
                                title,
                                NameType.PRIMARY,
                                NameStrength.STRONG,
                                ScriptType.LATIN),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of("KI"),
                        List.of(),
                        List.of(),
                        List.of(),
                        remarks,
                        List.of(
                                new SanctionsProgram(
                                        "KI-MANEABA",
                                        "Member of the Maneaba ni Maungatabu of Kiribati",
                                        ListSource.KI_MANEABA)),
                        null,
                        Instant.now(),
                        Set.of(RiskTopic.PEP),
                        List.of());
        String url = image == null ? "" : resolve(image.strip());
        if (url.startsWith("https://")) {
            entity =
                    entity.withImages(
                            List.of(
                                    new EntityImage(
                                            url,
                                            null,
                                            DEFAULT_URL,
                                            "Maneaba ni Maungatabu",
                                            null)));
        }
        return entity;
    }

    private static String resolve(String path) {
        try {
            return BASE.resolve(path).toString();
        } catch (IllegalArgumentException e) {
            return "";
        }
    }
}
