package dev.sieve.ingest.btnc;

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
import dev.sieve.ingest.StableIds;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the members of Bhutan's National Council, the upper house of Parliament, from the content
 * API behind the National Council's website, as politically exposed persons.
 *
 * <p>The API ({@code cms.parliament.gov.bt/api/nc-members}) answers pages of 25 terms served: the
 * member's name with title ("H.E", "Hon.", "Dasho", "Dr."), dzongkhag (eminent members have none),
 * designation (member, eminent member, chairperson, deputy chairperson), parliament ({@code
 * parliament-1} to {@code parliament-4}) and its years. The provider reads the first page, then the
 * pages after it ({@code pagination[page]=2}, ...) up to the {@code pageCount} the first page
 * gives. A member who served several terms is one record; the titles are dropped from the name.
 * Loaded are the members of the latest parliament in the answer and of the one before it, as a PEP
 * stays exposed for some years after leaving office. Ids are {@code bt-nc-} plus a hash of the name
 * and dzongkhag. Tagged {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://parliament.gov.bt/">Parliament of Bhutan</a>
 */
public final class BtNationalCouncilProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://cms.parliament.gov.bt/api/nc-members";
    private static final int MAX_PAGES = 40;
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern TITLES =
            Pattern.compile(
                    "^(?:(?:H\\.?\\s?E\\.?|Hon'?ble|Hon\\.?|Dasho|Dr\\.?|Lyonpo|Aum)\\s+)+",
                    Pattern.CASE_INSENSITIVE);
    private static final Pattern PARLIAMENT = Pattern.compile("parliament-(\\d+)");

    private volatile List<byte[]> otherPages = List.of();

    /** Creates a provider that reads the National Council members API. */
    public BtNationalCouncilProvider() {
        super(ListSource.BT_NATIONAL_COUNCIL, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the members URL
     * @param httpClient the HTTP client to use
     */
    public BtNationalCouncilProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.BT_NATIONAL_COUNCIL,
                uri,
                "application/json",
                httpClient,
                Duration.ofSeconds(90));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        JsonNode first = MAPPER.readTree(get(client, sourceUri()));
        int last =
                Math.min(
                        first.path("meta").path("pagination").path("pageCount").asInt(1),
                        MAX_PAGES);
        String separator = sourceUri().getRawQuery() == null ? "?" : "&";
        List<byte[]> pages = new ArrayList<>();
        for (int p = 2; p <= last; p++) {
            pages.add(
                    get(client, URI.create(sourceUri() + separator + "pagination%5Bpage%5D=" + p)));
        }
        log.info("National Council member pages fetched [pages={}]", pages.size() + 1);
        otherPages = pages;
        return builder.uri(sourceUri()).GET().build();
    }

    private static byte[] get(HttpClient client, URI uri) throws IOException, InterruptedException {
        HttpResponse<byte[]> r =
                client.send(
                        HttpRequest.newBuilder(uri)
                                .timeout(Duration.ofSeconds(60))
                                .header("User-Agent", "sieve-aml/1.0")
                                .header("Accept", "application/json")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (r.statusCode() != 200) {
            throw new IOException(
                    "National Council member page failed [uri="
                            + uri
                            + ", status="
                            + r.statusCode()
                            + "]");
        }
        return r.body();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        try {
            List<JsonNode> pages = new ArrayList<>();
            pages.add(MAPPER.readTree(body));
            for (byte[] page : otherPages) {
                pages.add(MAPPER.readTree(page));
            }
            return parse(pages);
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse National Council JSON: " + e.getMessage(),
                    ListSource.BT_NATIONAL_COUNCIL,
                    e);
        }
    }

    private record Term(int parliament, String designation, String start, String end) {}

    private record Member(String name, String dzongkhag, List<Term> terms) {}

    /**
     * Builds the entities from the member pages.
     *
     * @param pages the answers, each with its terms under {@code data}
     * @return one entity per member of the latest two parliaments
     */
    static List<SanctionedEntity> parse(List<JsonNode> pages) {
        Map<String, Member> members = new LinkedHashMap<>();
        int latest = 0;
        for (JsonNode page : pages) {
            for (JsonNode row : page.path("data")) {
                String listed = text(row, "name");
                Matcher p = PARLIAMENT.matcher(String.valueOf(text(row, "parliament")));
                if (listed == null || !p.matches()) {
                    continue;
                }
                String name = TITLES.matcher(listed).replaceFirst("").strip();
                if (name.isEmpty()) {
                    continue;
                }
                int parliament = Integer.parseInt(p.group(1));
                latest = Math.max(latest, parliament);
                String dzongkhag = text(row, "dzongkhag");
                String key =
                        name.toLowerCase(Locale.ROOT)
                                + "|"
                                + (dzongkhag == null ? "" : dzongkhag.toLowerCase(Locale.ROOT));
                members.computeIfAbsent(key, k -> new Member(name, dzongkhag, new ArrayList<>()))
                        .terms()
                        .add(
                                new Term(
                                        parliament,
                                        text(row, "designation"),
                                        text(row, "start"),
                                        text(row, "end")));
            }
        }
        StableIds ids = new StableIds("bt-nc-");
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Member m : members.values()) {
            m.terms().sort(Comparator.comparingInt(Term::parliament).reversed());
            if (m.terms().get(0).parliament() < latest - 1) {
                continue;
            }
            entities.add(toEntity(ids.next(m.name(), m.dzongkhag()), m, latest));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "National Council API answered no members; the API changed",
                    ListSource.BT_NATIONAL_COUNCIL);
        }
        return entities;
    }

    private static SanctionedEntity toEntity(String id, Member m, int latest) {
        Term last = m.terms().get(0);
        String title = designation(last.designation()) + " of the National Council (Bhutan)";
        StringBuilder role =
                new StringBuilder(
                        last.parliament() < latest
                                ? "Former "
                                        + title.toLowerCase(Locale.ROOT).charAt(0)
                                        + title.substring(1)
                                : title);
        if (m.dzongkhag() != null) {
            role.append("; dzongkhag: ").append(m.dzongkhag());
        }
        List<String> terms = new ArrayList<>();
        for (Term t : m.terms()) {
            String years =
                    t.start() == null
                            ? "parliament " + t.parliament()
                            : t.start() + "-" + (t.end() == null ? "" : t.end());
            terms.add(years + " (" + designation(t.designation()).toLowerCase(Locale.ROOT) + ")");
        }
        role.append("; terms: ").append(String.join(", ", terms));
        return new SanctionedEntity(
                id,
                EntityType.INDIVIDUAL,
                ListSource.BT_NATIONAL_COUNCIL,
                new NameInfo(
                        m.name(),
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
                List.of("BT"),
                List.of(),
                List.of(),
                List.of(),
                role.toString(),
                List.of(
                        new SanctionsProgram(
                                "BT-NATIONAL-COUNCIL",
                                "Member of the National Council of Bhutan",
                                ListSource.BT_NATIONAL_COUNCIL)),
                null,
                Instant.now(),
                Set.of(RiskTopic.PEP),
                List.of());
    }

    private static String designation(String slug) {
        if (slug == null) {
            return "Member";
        }
        return switch (slug) {
            case "member" -> "Member";
            case "eminent-member" -> "Eminent member";
            case "chairperson" -> "Chairperson";
            case "deputy-chairperson" -> "Deputy chairperson";
            default -> {
                String s = slug.replace('-', ' ');
                yield Character.toUpperCase(s.charAt(0)) + s.substring(1);
            }
        };
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull() || v.isContainerNode()) {
            return null;
        }
        String s = v.asText().strip().replaceAll("\\s+", " ");
        return s.isEmpty() ? null : s;
    }
}
