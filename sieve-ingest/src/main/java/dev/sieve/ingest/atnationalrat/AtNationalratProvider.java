package dev.sieve.ingest.atnationalrat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityLink;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.LinkKind;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.DebarmentNames;
import dev.sieve.ingest.HtmlTables;
import dev.sieve.ingest.HttpClientFactory;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the sitting members of Austria's Nationalrat from the Austrian Parliament's filter API,
 * as politically exposed persons.
 *
 * <p>The Parliament's page of members of the Nationalrat shows the query it sends under "API
 * query": a POST of a small JSON filter (Nationalrat, current legislative period, members in
 * office) to {@code /Filter/api/json/post}. The answer lists each member with name, parliamentary
 * club, constituency, federal state, a description block holding the given name, surname and
 * academic degrees, and the member's page. Ids are {@code at-nr-} plus the Parliament's person
 * number. Tagged {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * <p>The site refuses GitHub's cloud runners, so this list is fetched by the Blocked sources
 * workflow on the project's own runner.
 *
 * @see <a href="https://www.parlament.gv.at/recherchieren/personen/nationalrat/">Parlament
 *     Österreich: Abgeordnete zum Nationalrat</a>
 */
public final class AtNationalratProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.parlament.gv.at/Filter/api/json/post?jsMode=EVAL&FBEZ=WFW_002"
                    + "&listeId=undefined&showAll=true&export=true";
    private static final String SITE = "https://www.parlament.gv.at";

    /** The filter the members page sends: Nationalrat, current period, members in office. */
    static final String FILTER =
            "{\"STEP\":[\"1000\"],\"NRBR\":[\"NR\"],\"GP\":[\"AKT\"],\"R_WF\":[\"FR\"],"
                    + "\"R_PBW\":[\"WK\"],\"M\":[\"M\"],\"W\":[\"W\"]}";

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern TITLE = Pattern.compile("title=\"([^\"]*)\"");
    private static final Pattern PERSON = Pattern.compile("/person/(\\d+)");
    private static final SanctionsProgram PROGRAM =
            new SanctionsProgram(
                    "AT-NATIONALRAT",
                    "Member of the Nationalrat of Austria",
                    ListSource.AT_NATIONALRAT);

    /** Creates a provider that reads the Parliament's filter API. */
    public AtNationalratProvider() {
        this(URI.create(DEFAULT_URL), null);
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the filter API URL
     * @param httpClient the HTTP client to use, or {@code null} for the default
     */
    public AtNationalratProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.AT_NATIONALRAT,
                uri,
                "application/json",
                httpClient == null
                        ? HttpClientFactory.createTrustAllClient(Duration.ofSeconds(30))
                        : httpClient,
                Duration.ofSeconds(90));
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder) {
        return builder.header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(FILTER))
                .build();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        JsonNode root;
        try {
            root = MAPPER.readTree(body);
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Nationalrat JSON: " + e.getMessage(),
                    ListSource.AT_NATIONALRAT,
                    e);
        }
        Map<String, Integer> col = new HashMap<>();
        JsonNode header = root.path("header");
        for (int i = 0; i < header.size(); i++) {
            col.put(header.get(i).path("label").asText(), i);
        }
        for (String needed : List.of("Name", "Klub", "RSS-Description", "link")) {
            if (!col.containsKey(needed)) {
                throw new ListIngestionException(
                        "Nationalrat answer has no '" + needed + "' column; the API changed",
                        ListSource.AT_NATIONALRAT);
            }
        }
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode row : root.path("rows")) {
            String link = cell(row, col, "link");
            Matcher person = PERSON.matcher(link == null ? "" : link);
            if (!person.find() || !seen.add(person.group(1))) {
                continue;
            }
            Map<String, String> fields = fields(cell(row, col, "RSS-Description"));
            String given = fields.get("Vorname");
            String family = fields.get("Nachname");
            String listed = cell(row, col, "Name");
            String full =
                    given != null && family != null
                            ? given + " " + family
                            : listed == null ? null : listed.replaceFirst(",.*$", "");
            if (full == null) {
                continue;
            }
            List<String> degrees = new ArrayList<>();
            for (String key : List.of("Ak. Grad", "Ak. Grad nachg.")) {
                if (fields.get(key) != null) {
                    degrees.add(fields.get(key));
                }
            }
            entities.add(
                    entity(
                            person.group(1),
                            full,
                            given,
                            family,
                            degrees.isEmpty() ? null : String.join(" ", degrees),
                            role(row, col),
                            SITE + link));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Nationalrat answer has no members; the API changed",
                    ListSource.AT_NATIONALRAT);
        }
        return entities;
    }

    private static SanctionedEntity entity(
            String id,
            String full,
            String given,
            String family,
            String title,
            String role,
            String page) {
        return new SanctionedEntity(
                        "at-nr-" + id,
                        EntityType.INDIVIDUAL,
                        ListSource.AT_NATIONALRAT,
                        new NameInfo(
                                full,
                                given,
                                family,
                                null,
                                title,
                                NameType.PRIMARY,
                                NameStrength.STRONG,
                                DebarmentNames.script(full)),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of("AT"),
                        List.of(),
                        List.of(),
                        List.of(),
                        role,
                        List.of(PROGRAM),
                        null,
                        Instant.now(),
                        Set.of(RiskTopic.PEP),
                        List.of())
                .withLinks(List.of(new EntityLink(page, full, LinkKind.SOURCE_PAGE, null)));
    }

    /** The member's role: club (full name and short name), constituency and federal state. */
    private static String role(JsonNode row, Map<String, Integer> col) {
        StringBuilder role = new StringBuilder("Member of the Nationalrat (Austria)");
        String club = cell(row, col, "Klub");
        if (club != null) {
            String shortName = HtmlTables.text(club);
            Matcher title = TITLE.matcher(club);
            String longName = title.find() ? title.group(1).strip() : null;
            role.append("; club: ");
            if (longName != null && !longName.equals(shortName)) {
                role.append(longName).append(" (").append(shortName).append(')');
            } else {
                role.append(shortName);
            }
        }
        String constituency = cell(row, col, "Wahlkreis");
        if (constituency != null) {
            role.append("; constituency: ").append(HtmlTables.text(constituency));
        }
        String state = cell(row, col, "Bundesland");
        if (state != null) {
            Matcher title = TITLE.matcher(state);
            String name = title.find() ? title.group(1).strip() : HtmlTables.text(state);
            if (!name.isEmpty() && !name.equals("Bundeswahlvorschlag")) {
                role.append("; federal state: ").append(name);
            }
        }
        return role.toString();
    }

    /**
     * Reads the labelled lines of a member's description block ({@code Vorname:\nLisa\n<br />}).
     *
     * @param block the description, or {@code null}
     * @return the non-blank values by label
     */
    static Map<String, String> fields(String block) {
        Map<String, String> fields = new HashMap<>();
        if (block == null) {
            return fields;
        }
        for (String part : block.split("<br\\s*/?>")) {
            String text = part.strip();
            int colon = text.indexOf(":\n");
            if (colon < 0) {
                continue;
            }
            String value = HtmlTables.text(text.substring(colon + 2));
            if (!value.isEmpty()) {
                fields.put(text.substring(0, colon).strip(), value);
            }
        }
        return fields;
    }

    private static String cell(JsonNode row, Map<String, Integer> col, String name) {
        Integer i = col.get(name);
        if (i == null) {
            return null;
        }
        JsonNode v = row.get(i);
        if (v == null || v.isNull()) {
            return null;
        }
        String s = v.asText().strip();
        return s.isEmpty() ? null : s;
    }
}
