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
 * Fetches the final rulings FINMA publishes under Article 34 FINMASA, naming the people and
 * companies involved, as regulatory records.
 *
 * <p>The page "Publication of final rulings" fills its table from FINMA's search endpoint ({@code
 * /en/api/search/getresult}, POST with the list's data source id), which answers every ruling in
 * one JSON document: the name of the person or company, the date of the ruling and the ruling's
 * page. Most of these rulings are cease and desist orders against people carrying on activities
 * that need a licence. A name written with a stray comma ("Giorgio Alessio, Keller") is read
 * without it. Names ending in a company form (AG, GmbH, SA, Ltd and the like) are typed as
 * organisations, others as people. The ruling's text on its own page (date of birth, nationality,
 * the measures) is not read. Ids are {@code ch-finma-ruling-} plus the entry's id. Tagged {@link
 * RiskTopic#REGULATORY}.
 *
 * @see <a
 *     href="https://www.finma.ch/en/enforcement/enforcement-tools/publication-of-final-rulings/">FINMA:
 *     publication of final rulings</a>
 */
public final class ChFinmaRulingsProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.finma.ch/en/api/search/getresult";
    private static final String SOURCE_ID = "{20B37C3A-01FC-42B8-A031-847154F8BBDF}";
    private static final String PROGRAM = "CH-FINMA-RULING";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final Pattern DATE = Pattern.compile("(\\d{1,2})\\.(\\d{1,2})\\.(\\d{4})");
    private static final Pattern GUID = Pattern.compile("\\{?([0-9A-Fa-f-]{36})\\}?");
    private static final Pattern COMPANY =
            Pattern.compile(
                    "(?i)\\b(AG|GmbH|SA|S\\.A\\.|Sàrl|Sarl|Ltd\\.?|Limited|Inc\\.?|LLC|Corp\\.?"
                            + "|Holding|Group|Trust|Bank|KG|SE|AB|BV|N\\.V\\.)$");

    /** Creates a provider that reads FINMA's search endpoint. */
    public ChFinmaRulingsProvider() {
        super(ListSource.CH_FINMA_RULINGS, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the search endpoint
     * @param httpClient the HTTP client to use
     */
    public ChFinmaRulingsProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.CH_FINMA_RULINGS,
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
                    "Failed to parse FINMA final rulings JSON: " + e.getMessage(),
                    ListSource.CH_FINMA_RULINGS,
                    e);
        }
        if (!items.isArray() || items.isEmpty()) {
            throw new ListIngestionException(
                    "FINMA final rulings answer holds no entries; the endpoint changed",
                    ListSource.CH_FINMA_RULINGS);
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
        String id = text(item, "Id");
        Matcher guid = GUID.matcher(id == null ? "" : id);
        if (title == null || !guid.find()) {
            return null;
        }
        String name = title.replace(",", " ").replaceAll("\\s+", " ").strip();
        if (name.isEmpty()) {
            return null;
        }
        boolean company = COMPANY.matcher(name).find();
        LocalDate ruled = date(text(item, "Date"));
        List<String> remarks = new ArrayList<>();
        remarks.add("Final ruling published by FINMA under Art. 34 FINMASA");
        if (ruled != null) {
            remarks.add("Ruling dated " + ruled);
        }
        String link = text(item, "Link");
        if (link != null) {
            remarks.add("Ruling: https://www.finma.ch" + link);
        }
        return new SanctionedEntity(
                "ch-finma-ruling-" + guid.group(1).toLowerCase(Locale.ROOT),
                company ? EntityType.ORGANIZATION : EntityType.INDIVIDUAL,
                ListSource.CH_FINMA_RULINGS,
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
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                String.join("\n", remarks),
                List.of(
                        new SanctionsProgram(
                                PROGRAM,
                                "FINMA final ruling published under Art. 34 FINMASA",
                                ListSource.CH_FINMA_RULINGS)),
                ruled == null ? null : ruled.atStartOfDay(ZoneOffset.UTC).toInstant(),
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

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull()) {
            return null;
        }
        String s = v.asText().strip();
        return s.isEmpty() ? null : s;
    }
}
