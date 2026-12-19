package dev.sieve.ingest.my;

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
import dev.sieve.core.model.Relation;
import dev.sieve.core.model.RelationType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.core.model.ScriptType;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.HtmlTables;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches Bank Negara Malaysia's Financial Consumer Alert List: companies, schemes, websites and
 * social-media accounts that may falsely claim to be licensed, authorised or regulated by the bank.
 *
 * <p>The alert-list page fills its table from the site's data-table endpoint ({@code
 * /api/v1/data-table/render}, keyed by the listing and table block ids written in the page), which
 * answers every row in one JSON document when asked for a large page. Each row has a number, the
 * name cell, a cell of websites and accounts grouped under platform labels, and the date the entry
 * was added. A name cell can hold several names on separate lines: the first is the primary name,
 * the others aliases, except names marked "(Collecting agent of ...)", which become records of
 * their own linked to the row's record. The marks "(potential clone entity)" and "(not related to
 * ...)" are taken off the names and kept in the remarks. Ids are {@code my-bnm-} plus the slug of
 * the entry's page. The list does not say which entries are people, so every record is typed as an
 * entity. Records are tagged {@link RiskTopic#REGULATORY}.
 *
 * <p>The site refuses GitHub's cloud runners, so this list is fetched by the Blocked sources
 * workflow on the project's own runner.
 *
 * @see <a href="https://www.bnm.gov.my/financial-consumer-alert-list">BNM: Financial Consumer Alert
 *     List</a>
 */
public final class MyBnmAlertProvider extends AbstractListProvider {

    private static final String SITE = "https://www.bnm.gov.my";

    /** Rows asked for in one page; the list held 624 rows in December 2026. */
    static final int PAGE_SIZE = 5000;

    private static final String DEFAULT_URL =
            SITE
                    + "/api/v1/data-table/render?hostKey=6fb4baa7-42da-4cb5-a0a7-305330b23a5b"
                    + "&blockKey=fca63dad-7f3c-429c-a0d6-0c375c793ca3&culture=en-US&searchTerm="
                    + "&sort=&pageNumber=1&pageSize="
                    + PAGE_SIZE;

    private static final String PROGRAM = "MY-BNM-FCA";
    private static final String PROGRAM_NAME =
            "BNM Financial Consumer Alert List: entities and schemes not authorised by Bank Negara"
                    + " Malaysia";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("d MMM uuuu", Locale.ENGLISH);

    private static final Pattern HREF = Pattern.compile("href=\"([^\"]+)\"");
    private static final Pattern URL = Pattern.compile("(?i)^https?://\\S+$");
    private static final Pattern CLONE =
            Pattern.compile("(?i)\\(\\s*potential\\s+clone\\s+entity\\s*\\)");
    private static final Pattern NOT_RELATED =
            Pattern.compile("(?i)\\(\\s*(not\\s+related\\s+to\\s+[^)]*?)\\s*\\)");
    private static final Pattern AGENT =
            Pattern.compile("(?i)\\(\\s*(collecting\\s+agent\\s+of\\s+[^)]*?)\\s*\\)");

    /** Creates a provider that reads the bank's data-table endpoint. */
    public MyBnmAlertProvider() {
        super(ListSource.MY_BNM_ALERT, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the data-table endpoint with its query
     * @param httpClient the HTTP client to use
     */
    public MyBnmAlertProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.MY_BNM_ALERT,
                uri,
                "application/json",
                httpClient,
                Duration.ofSeconds(120));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        JsonNode rows;
        try {
            rows = MAPPER.readTree(body).path("data").path("rows");
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse BNM alert list JSON: " + e.getMessage(),
                    ListSource.MY_BNM_ALERT,
                    e);
        }
        if (!rows.isArray() || rows.isEmpty()) {
            throw new ListIngestionException(
                    "BNM alert list answer holds no rows; the endpoint changed",
                    ListSource.MY_BNM_ALERT);
        }
        if (rows.size() >= PAGE_SIZE) {
            throw new ListIngestionException(
                    "BNM alert list filled a whole page of " + PAGE_SIZE + " rows; raise the size",
                    ListSource.MY_BNM_ALERT);
        }
        List<SanctionedEntity> entities = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (JsonNode row : rows) {
            for (SanctionedEntity e : row(row)) {
                if (seen.add(e.id())) {
                    entities.add(e);
                }
            }
        }
        return entities;
    }

    private static List<SanctionedEntity> row(JsonNode row) {
        JsonNode cells = row.path("cells");
        if (row.path("isHeader").asBoolean(false) || cells.size() < 4) {
            return List.of();
        }
        String nameHtml = cells.get(1).path("html").asText("");
        Matcher href = HREF.matcher(nameHtml);
        String path = href.find() ? href.group(1) : null;
        List<String> lines = HtmlTables.lines(nameHtml);
        if (lines.isEmpty()) {
            return List.of();
        }
        String slug = slug(path, lines.get(0));
        String id = "my-bnm-" + slug;
        String page = path == null ? null : path.startsWith("/") ? SITE + path : path;
        LocalDate added = date(HtmlTables.text(cells.get(3).path("html").asText("")));
        List<EntityLink> websites = websites(cells.get(2).path("html").asText(""));

        List<String> names = new ArrayList<>();
        List<String[]> agents = new ArrayList<>();
        List<String> remarks = new ArrayList<>();
        boolean clone = false;
        for (String line : lines) {
            String name = line;
            Matcher agent = AGENT.matcher(name);
            String agentOf = null;
            if (agent.find()) {
                agentOf = capitalise(agent.group(1));
                name = agent.replaceAll("");
            }
            if (CLONE.matcher(name).find()) {
                clone = true;
                name = CLONE.matcher(name).replaceAll("");
            }
            Matcher notRelated = NOT_RELATED.matcher(name);
            while (notRelated.find()) {
                remarks.add(capitalise(notRelated.group(1)));
            }
            name = NOT_RELATED.matcher(name).replaceAll("").replaceAll("\\s+", " ").strip();
            if (name.isEmpty()) {
                continue;
            }
            if (agentOf != null) {
                agents.add(new String[] {name, agentOf});
            } else {
                names.add(name);
            }
        }
        if (names.isEmpty()) {
            return List.of();
        }
        if (clone) {
            remarks.add(
                    0,
                    "Potential clone entity: may impersonate a legitimate organisation or entity");
        }
        if (!websites.isEmpty()) {
            List<String> urls = websites.stream().map(EntityLink::url).toList();
            remarks.add("Websites and accounts: " + String.join(", ", urls));
        }
        List<EntityLink> links = new ArrayList<>();
        if (page != null) {
            links.add(new EntityLink(page, "BNM alert list entry", LinkKind.SOURCE_PAGE, added));
        }
        links.addAll(websites);

        List<NameInfo> aliases = new ArrayList<>();
        for (String alias : names.subList(1, names.size())) {
            aliases.add(name(alias, NameType.AKA));
        }
        List<SanctionedEntity> out = new ArrayList<>();
        out.add(
                entity(id, name(names.get(0), NameType.PRIMARY), aliases, remarks, added, List.of())
                        .withLinks(links));
        for (String[] agent : agents) {
            List<String> agentRemarks = new ArrayList<>();
            agentRemarks.add(agent[1]);
            out.add(
                    entity(
                                    id + "-" + slug(null, agent[0]),
                                    name(agent[0], NameType.PRIMARY),
                                    List.of(),
                                    agentRemarks,
                                    added,
                                    List.of(
                                            new Relation(
                                                    RelationType.ASSOCIATE,
                                                    id,
                                                    "collecting agent",
                                                    null,
                                                    null,
                                                    null)))
                            .withLinks(page == null ? List.of() : links.subList(0, 1)));
        }
        return out;
    }

    private static SanctionedEntity entity(
            String id,
            NameInfo primary,
            List<NameInfo> aliases,
            List<String> remarks,
            LocalDate added,
            List<Relation> relations) {
        return new SanctionedEntity(
                id,
                EntityType.ENTITY,
                ListSource.MY_BNM_ALERT,
                primary,
                aliases,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                String.join("\n", remarks),
                List.of(new SanctionsProgram(PROGRAM, PROGRAM_NAME, ListSource.MY_BNM_ALERT)),
                added == null ? null : added.atStartOfDay(ZoneOffset.UTC).toInstant(),
                Instant.now(),
                Set.of(RiskTopic.REGULATORY),
                relations);
    }

    /** Reads the websites cell: platform labels, each followed by its addresses. */
    static List<EntityLink> websites(String html) {
        List<EntityLink> links = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        String label = "Website";
        for (String line : HtmlTables.lines(html)) {
            if (URL.matcher(line).matches()) {
                String url = "http" + line.substring(4);
                if (seen.add(url)) {
                    links.add(new EntityLink(url, label, LinkKind.WEBSITE, null));
                }
            } else {
                label = line;
            }
        }
        return links;
    }

    /** The last part of the entry page's path, or the name made into a slug when there is none. */
    static String slug(String path, String name) {
        if (path != null) {
            String p = path.replaceAll("/+$", "");
            String last = p.substring(p.lastIndexOf('/') + 1);
            if (!last.isBlank()) {
                return last.toLowerCase(Locale.ROOT);
            }
        }
        return name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
    }

    private static LocalDate date(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(value.strip(), DATE);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String capitalise(String s) {
        String t = s.replaceAll("\\s+", " ").strip();
        return t.isEmpty() ? t : Character.toUpperCase(t.charAt(0)) + t.substring(1);
    }

    private static NameInfo name(String full, NameType type) {
        return new NameInfo(
                full, null, null, null, null, type, NameStrength.STRONG, ScriptType.LATIN);
    }
}
