package dev.sieve.ingest.pksenate;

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
 * Fetches the members of the Senate of Pakistan from the Senate's current members page, as
 * politically exposed persons.
 *
 * <p>The page ({@code /en/current_members.php}) carries one table with a row for every sitting
 * senator: name, a note under the name (the senator replaced, or an office such as Chairman or
 * Federal Minister), tenure, party, province and photo. Ids are {@code pk-sen-} plus the uid of the
 * senator's profile link. Tagged {@link RiskTopic#PEP}, so the public site does not publish these
 * records.
 *
 * @see <a href="https://senate.gov.pk/en/current_members.php">Senate of Pakistan, senators</a>
 */
public final class PkSenateProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://senate.gov.pk/en/current_members.php";
    private static final URI BASE = URI.create(DEFAULT_URL);
    private static final Pattern UID = Pattern.compile("profile\\.php\\?uid=(\\d+)");
    private static final Pattern IMAGE = Pattern.compile("<img\\b[^>]*\\bsrc=\"([^\"]+)\"");

    /** Creates a provider that reads the Senate's current members page. */
    public PkSenateProvider() {
        super(ListSource.PK_SENATE, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the current members page
     * @param httpClient the HTTP client to use
     */
    public PkSenateProvider(URI uri, HttpClient httpClient) {
        super(ListSource.PK_SENATE, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the current members page.
     *
     * @param html the page, decoded as UTF-8
     * @return one entity per senator
     * @throws ListIngestionException if the page has no senators table or no rows
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (List<List<String>> table : HtmlTables.tables(html)) {
            for (List<String> row : table) {
                if (row.size() < 5) {
                    continue;
                }
                Matcher uid = UID.matcher(row.get(1));
                List<String> lines = HtmlTables.lines(row.get(1));
                if (!uid.find() || lines.isEmpty() || !seen.add(uid.group(1))) {
                    continue;
                }
                String note =
                        lines.size() > 1
                                ? unwrap(String.join(" ", lines.subList(1, lines.size())))
                                : "";
                StringBuilder role = new StringBuilder("Senator (Pakistan)");
                if (note.startsWith("In vice of ")) {
                    role.append("; elected in place of ").append(note.substring(11).strip());
                } else if (!note.isEmpty()) {
                    role.append("; office: ").append(note);
                }
                append(role, "tenure", HtmlTables.text(row.get(2)));
                append(role, "party", HtmlTables.text(row.get(3)));
                append(role, "province", HtmlTables.text(row.get(4)));
                Matcher img = row.size() > 5 ? IMAGE.matcher(row.get(5)) : null;
                entities.add(
                        entity(
                                uid.group(1),
                                lines.get(0),
                                role.toString(),
                                img != null && img.find() ? img.group(1) : null));
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Senate members page had no senators table rows; the page changed",
                    ListSource.PK_SENATE);
        }
        return entities;
    }

    private static void append(StringBuilder role, String label, String value) {
        if (!value.isEmpty()) {
            role.append("; ").append(label).append(": ").append(value);
        }
    }

    private static String unwrap(String s) {
        String t = s.strip();
        if (t.startsWith("(") && t.endsWith(")")) {
            t = t.substring(1, t.length() - 1);
        }
        return t.strip();
    }

    private static SanctionedEntity entity(String uid, String name, String remarks, String image) {
        SanctionedEntity entity =
                new SanctionedEntity(
                        "pk-sen-" + uid,
                        EntityType.INDIVIDUAL,
                        ListSource.PK_SENATE,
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
                        List.of("PK"),
                        List.of(),
                        List.of(),
                        List.of(),
                        remarks,
                        List.of(
                                new SanctionsProgram(
                                        "PK-SENATE",
                                        "Member of the Senate of Pakistan",
                                        ListSource.PK_SENATE)),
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
                                            url, null, DEFAULT_URL, "Senate of Pakistan", null)));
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
