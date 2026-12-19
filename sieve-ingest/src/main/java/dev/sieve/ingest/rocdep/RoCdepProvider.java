package dev.sieve.ingest.rocdep;

import dev.sieve.core.ListIngestionException;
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
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the sitting members of Romania's Chamber of Deputies (Camera Deputaților) from the
 * Chamber's English list of deputies in alphabetical order, as politically exposed persons.
 *
 * <p>The page has two tables: the deputies in office, then the deputies who left before the end of
 * the legislature. Only the first is read. Each row gives the name (family name first, as listed),
 * the constituency (number and name; empty for the seats of national minorities), the parliamentary
 * group and, for deputies who took a seat during the legislature, the date they did. Ids are {@code
 * ro-cdep-} plus the legislature and the Chamber's member number. Tagged {@link RiskTopic#PEP}, so
 * the public site does not publish these records.
 *
 * @see <a href="https://www.cdep.ro/ords/pls/parlam/structura2015.de?idl=2">Chamber of Deputies,
 *     deputies by alphabetical order</a>
 */
public final class RoCdepProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.cdep.ro/ords/pls/parlam/structura2015.de?idl=2";
    private static final DateTimeFormatter DMY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final String FORMER = "finished the mandate before";
    private static final Pattern ROW =
            Pattern.compile(
                    "structura2015\\.mp\\?idm=(\\d+)&amp;cam=2&amp;leg=(\\d+)[^\"]*\">([^<]+)</a>"
                            + "</b></td>\\s*<td colspan=\"2\">(.*?)</td>\\s*<td>(.*?)</td>"
                            + "\\s*<td nowrap=\"\">([^<]*)</td>",
                    Pattern.DOTALL);

    /** Creates a provider that reads the Chamber's English list of deputies. */
    public RoCdepProvider() {
        super(ListSource.RO_CDEP, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the list of deputies
     * @param httpClient the HTTP client to use
     */
    public RoCdepProvider(URI uri, HttpClient httpClient) {
        super(ListSource.RO_CDEP, uri, "text/html", httpClient, Duration.ofSeconds(90));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the list of deputies.
     *
     * @param html the page
     * @return one entity per deputy in office
     */
    static List<SanctionedEntity> parse(String html) {
        int former = html.indexOf(FORMER);
        String current = former < 0 ? html : html.substring(0, former);
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher m = ROW.matcher(current);
        while (m.find()) {
            String id = "ro-cdep-" + m.group(2) + "-" + m.group(1);
            String name = clean(m.group(3));
            if (name.isEmpty() || !seen.add(id)) {
                continue;
            }
            StringBuilder role = new StringBuilder("Member of the Chamber of Deputies of Romania");
            String constituency = clean(m.group(4));
            if (!constituency.isEmpty()) {
                role.append(" for constituency ").append(constituency);
            }
            String group = clean(m.group(5));
            if (!group.isEmpty()) {
                role.append("; group: ").append(group);
            }
            LocalDate since = date(clean(m.group(6)));
            if (since != null) {
                role.append("; since ").append(since);
            }
            entities.add(
                    new SanctionedEntity(
                            id,
                            EntityType.INDIVIDUAL,
                            ListSource.RO_CDEP,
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
                            List.of("RO"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "RO-CDEP",
                                            "Member of the Chamber of Deputies of Romania",
                                            ListSource.RO_CDEP)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Chamber of Deputies list had no deputies; the page changed",
                    ListSource.RO_CDEP);
        }
        return entities;
    }

    private static LocalDate date(String s) {
        if (s.isEmpty()) {
            return null;
        }
        try {
            return LocalDate.parse(s, DMY);
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static String clean(String s) {
        return s.replaceAll("<[^>]+>", " ")
                .replace("&nbsp;", " ")
                .replace("&quot;", "\"")
                .replace("&amp;", "&")
                .replaceAll("\\s+", " ")
                .strip();
    }
}
