package dev.sieve.ingest.ch;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches FINMA's warning list: companies and websites that may be offering financial services in
 * or from Switzerland without the licence they need.
 *
 * <p>The warning-list page fills its table from FINMA's search endpoint ({@code
 * /en/api/search/getresult}, POST with the list's data source id), which answers every entry in one
 * JSON document: the title, the publication date, whether the company is entered in the commercial
 * register and the entry's page. A title joins the company's names and websites with {@code " / "};
 * names become the primary name and aliases, websites go into the remarks, and an entry with only
 * websites takes its first website as its name. Ids are {@code ch-finma-} plus the entry's id.
 * Entries are typed as organisations and tagged {@link RiskTopic#REGULATORY}.
 *
 * @see <a href="https://www.finma.ch/en/finma-public/warnungen/warning-list/">FINMA: warning
 *     list</a>
 */
public final class ChFinmaWarningListProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.finma.ch/en/api/search/getresult";
    private static final String SOURCE_ID = "{1C6B8731-638C-4003-A93C-A625BF7A6800}";
    private static final String PROGRAM = "CH-FINMA-WARNING";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final Pattern WEBSITE =
            Pattern.compile(
                    "(?i)^(?:https?://)?(?:www\\.)?[a-z0-9-]+(?:\\.[a-z0-9-]+)+(?:/\\S*)?$");
    private static final Pattern DATE = Pattern.compile("(\\d{1,2})\\.(\\d{1,2})\\.(\\d{4})");
    private static final Pattern GUID = Pattern.compile("\\{?([0-9A-Fa-f-]{36})\\}?");

    /** Creates a provider that reads FINMA's search endpoint. */
    public ChFinmaWarningListProvider() {
        super(ListSource.CH_FINMA_WARNING, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the search endpoint
     * @param httpClient the HTTP client to use
     */
    public ChFinmaWarningListProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.CH_FINMA_WARNING,
                uri,
                "application/json",
                httpClient,
                Duration.ofSeconds(120));
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        String form = "ds=" + URLEncoder.encode(SOURCE_ID, StandardCharsets.UTF_8) + "&Order=4";
        return builder.header("Content-Type", "application/x-www-form-urlencoded")
                .header("X-Requested-With", "XMLHttpRequest")
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        JsonNode items;
        try {
            items = MAPPER.readTree(body).path("Items");
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse FINMA warning list JSON: " + e.getMessage(),
                    ListSource.CH_FINMA_WARNING,
                    e);
        }
        if (!items.isArray() || items.isEmpty()) {
            throw new ListIngestionException(
                    "FINMA warning list answer holds no entries; the endpoint changed",
                    ListSource.CH_FINMA_WARNING);
        }
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode item : items) {
            SanctionedEntity e = entity(item);
            if (e != null) {
                entities.add(e);
            }
        }
        return entities;
    }

    private static SanctionedEntity entity(JsonNode item) {
        String title = text(item, "Title");
        Matcher guid = GUID.matcher(text(item, "Id") == null ? "" : text(item, "Id"));
        if (title == null || !guid.find()) {
            return null;
        }
        List<String> names = new ArrayList<>();
        List<String> websites = new ArrayList<>();
        for (String part : title.split("\\s+/\\s+")) {
            String p = part.replaceAll("\\s+", " ").strip();
            if (p.isEmpty()) {
                continue;
            }
            (WEBSITE.matcher(p).matches() ? websites : names).add(p);
        }
        if (names.isEmpty()) {
            if (websites.isEmpty()) {
                return null;
            }
            names.add(websites.get(0));
        }
        List<NameInfo> aliases = new ArrayList<>();
        for (String alias : names.subList(1, names.size())) {
            aliases.add(name(alias, NameType.AKA));
        }

        List<String> remarks = new ArrayList<>();
        if (!websites.isEmpty()) {
            remarks.add("Websites: " + String.join(", ", websites));
        }
        String register = text(item, "FacetColumn");
        if (register != null) {
            remarks.add("FINMA: " + register);
        }
        String link = text(item, "Link");
        if (link != null) {
            remarks.add("Entry: https://www.finma.ch" + link);
        }
        LocalDate published = date(text(item, "Date"));

        return new SanctionedEntity(
                "ch-finma-" + guid.group(1).toLowerCase(Locale.ROOT),
                EntityType.ENTITY,
                ListSource.CH_FINMA_WARNING,
                name(names.get(0), NameType.PRIMARY),
                aliases,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                String.join("\n", remarks),
                List.of(
                        new SanctionsProgram(
                                PROGRAM,
                                "FINMA warning list: possibly unauthorised financial market"
                                        + " providers",
                                ListSource.CH_FINMA_WARNING)),
                published == null ? null : published.atStartOfDay(ZoneOffset.UTC).toInstant(),
                Instant.now(),
                Set.of(RiskTopic.REGULATORY),
                List.of());
    }

    private static LocalDate date(String value) {
        if (value == null) {
            return null;
        }
        Matcher m = DATE.matcher(value);
        if (!m.find()) {
            return null;
        }
        try {
            return LocalDate.of(
                    Integer.parseInt(m.group(3)),
                    Integer.parseInt(m.group(2)),
                    Integer.parseInt(m.group(1)));
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static NameInfo name(String full, NameType type) {
        return new NameInfo(
                full, null, null, null, null, type, NameStrength.STRONG, ScriptType.LATIN);
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull()) {
            return null;
        }
        String s = v.asText().strip();
        return s.isEmpty() ? null : s;
    }
}
