package dev.sieve.ingest.ebrd;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.DebarmentNames;
import dev.sieve.ingest.StableIds;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the firms and individuals the European Bank for Reconstruction and Development (EBRD) has
 * declared ineligible to take part in the projects it finances.
 *
 * <p>The EBRD's ineligible-entities page has no file to download that works without a session: its
 * CSV export needs a token from the site. The page fills its table from a form post to the site's
 * filter-list endpoint ({@code /bin/ebrd_dxp/filterlistservlet}), which answers anyone with JSON,
 * twelve rows a page, and the total in {@code resultCount}. This provider posts the same public
 * form the page sends, page by page, until it has the total.
 *
 * <p>Each row has the name (a native-script name in {@code subtitle} for some), address,
 * nationality, firm or individual, the prohibited practices, the originating institution (the
 * EBRD's own debarment, a third-party finding, or the World Bank, ADB, AfDB or IDB debarment the
 * EBRD enforces), the ineligibility period and the date the notice took effect at the EBRD. The end
 * date may be {@code Indefinite} or {@code Ongoing (debarment with conditional release)}.
 *
 * <p>Rows whose end date has passed are left out, and a row repeated word for word is kept once.
 * Other names in brackets or after words such as {@code also known as} become aliases, and a
 * Brazilian CNPJ in brackets becomes an identifier. The rows have no ids, so ids are {@code ebrd-}
 * plus a hash of name, institution, practices and period.
 *
 * <p>The site refuses GitHub's cloud runners, so this list is fetched by the Blocked sources
 * workflow on the project's own runner.
 *
 * @see <a
 *     href="https://www.ebrd.com/home/who-we-are/strategies-governance-compliance/ebrd-sanctions-system/ineligible-entities.html">EBRD
 *     ineligible entities</a>
 */
public final class EbrdIneligibleProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.ebrd.com/bin/ebrd_dxp/filterlistservlet";
    private static final String PARENT_PATH =
            "/content/dam/ebrd_dxp/content-fragments/occo/ineligible-entities";
    private static final int MAX_PAGES = 500;

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd-MM-uuuu");
    private static final Pattern CNPJ =
            Pattern.compile("\\s*\\(\\s*CNPJ\\s*:?\\s*([0-9./-]+)\\s*\\)");
    private static final Pattern ADDRESS_LABEL =
            Pattern.compile("(?i)^\\s*Address\\s*\\d+\\s*:\\s*(?:Previously\\s*:?-?\\s*)?");

    private final Clock clock;
    private volatile List<byte[]> laterPages = List.of();

    /** Creates a provider that reads the EBRD's filter-list endpoint. */
    public EbrdIneligibleProvider() {
        super(ListSource.EBRD_INELIGIBLE, URI.create(DEFAULT_URL), "application/json");
        this.clock = Clock.systemUTC();
    }

    /**
     * Creates a provider with a custom URI, HTTP client and clock (for testing).
     *
     * @param uri the filter-list endpoint
     * @param httpClient the HTTP client to use for requests
     * @param clock the clock that decides which ineligibility periods have ended
     */
    public EbrdIneligibleProvider(URI uri, HttpClient httpClient, Clock clock) {
        super(
                ListSource.EBRD_INELIGIBLE,
                uri,
                "application/json",
                httpClient,
                Duration.ofSeconds(60));
        this.clock = clock;
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        List<byte[]> pages = new ArrayList<>();
        int seen = 0;
        int total = Integer.MAX_VALUE;
        for (int page = 1; page <= MAX_PAGES && seen < total; page++) {
            HttpResponse<byte[]> response =
                    client.send(post(sourceUri(), page), HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                throw new IOException(
                        "EBRD ineligible entities page "
                                + page
                                + " download failed [status="
                                + response.statusCode()
                                + "]");
            }
            JsonNode root = MAPPER.readTree(response.body());
            JsonNode rows = root.path("searchResult");
            if (!rows.isArray() || rows.isEmpty()) {
                break;
            }
            total = total(root);
            seen += rows.size();
            if (page > 1) {
                pages.add(response.body());
            }
        }
        laterPages = pages;
        return builder.header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form(1)))
                .build();
    }

    private static HttpRequest post(URI uri, int page) {
        return HttpRequest.newBuilder()
                .uri(uri)
                .timeout(Duration.ofSeconds(60))
                .header("Accept", "application/json")
                .header("User-Agent", "sieve-aml/1.0")
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form(page)))
                .build();
    }

    /**
     * Returns the form the ineligible-entities page posts for one page of its table, with no
     * filter, search or sort.
     *
     * @param page the page number, from 1
     * @return the URL-encoded form
     */
    static String form(int page) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("parentPath", PARENT_PATH);
        fields.put("secondParentPath", "");
        fields.put("cardType", "iecard");
        fields.put("filterwithtag", "");
        fields.put("searchKey", "");
        fields.put("currentPage", Integer.toString(page));
        fields.put("eventSort", "");
        fields.put("sortBy", "");
        fields.put("filters", "");
        fields.put("statusFilters", "");
        fields.put("noticeTypeFilters", "");
        fields.put("pageTypeFilters", "");
        fields.put("startDate", "");
        fields.put("endDate", "");
        fields.put("IsLoggedIn", "false");
        fields.put("isAlumni", "false");
        fields.put("isBeeps", "false");
        StringJoiner form = new StringJoiner("&");
        for (Map.Entry<String, String> field : fields.entrySet()) {
            form.add(
                    field.getKey()
                            + "="
                            + URLEncoder.encode(field.getValue(), StandardCharsets.UTF_8));
        }
        return form.toString();
    }

    private static int total(JsonNode root) {
        for (JsonNode count : root.path("resultCount")) {
            if ("iecard".equals(count.path("cardType").asText())) {
                return count.path("resultCount").asInt(Integer.MAX_VALUE);
            }
        }
        return Integer.MAX_VALUE;
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        List<byte[]> pages = new ArrayList<>();
        pages.add(responseBody);
        pages.addAll(laterPages);
        LocalDate today = LocalDate.now(clock);
        StableIds ids = new StableIds("ebrd-");
        Set<String> seenRows = new HashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (byte[] page : pages) {
            JsonNode rows;
            try {
                rows = MAPPER.readTree(page).get("searchResult");
            } catch (IOException e) {
                throw new ListIngestionException(
                        "Failed to parse EBRD ineligible entities JSON: " + e.getMessage(),
                        ListSource.EBRD_INELIGIBLE,
                        e);
            }
            if (rows == null || !rows.isArray()) {
                throw new ListIngestionException(
                        "EBRD answer has no searchResult array; the layout changed",
                        ListSource.EBRD_INELIGIBLE);
            }
            for (JsonNode row : rows) {
                if (!seenRows.add(row.toString())) {
                    continue;
                }
                SanctionedEntity entity = parseRow(row, today, ids);
                if (entity != null) {
                    entities.add(entity);
                }
            }
        }
        return entities;
    }

    private static SanctionedEntity parseRow(JsonNode row, LocalDate today, StableIds ids) {
        String rawName = text(row, "title");
        if (rawName == null) {
            return null;
        }
        String fromText = text(row, "ineligibleFromDate");
        String untilText = text(row, "ineligibleUntilDate");
        LocalDate from = date(fromText);
        LocalDate until = date(untilText);
        if (until != null && until.isBefore(today)) {
            return null;
        }
        boolean individual = "INDIVIDUAL".equalsIgnoreCase(text(row, "projectNoticeType"));
        String nationality = text(row, "nationality");
        String place = nationality == null ? "" : nationality.toLowerCase(Locale.ROOT);

        String name = rawName.replaceAll("\\s+", " ").strip();
        List<Identifier> identifiers = new ArrayList<>();
        Matcher cnpj = CNPJ.matcher(name);
        String bare = name;
        if (cnpj.find()) {
            identifiers.add(
                    new Identifier(
                            IdentifierType.REGISTRATION_NUMBER, cnpj.group(1), "Brazil", "CNPJ"));
            bare = cnpj.replaceAll("").strip();
        }
        DebarmentNames.Parsed names =
                DebarmentNames.parse(
                        bare,
                        individual,
                        n -> {
                            String note = n.toLowerCase(Locale.ROOT);
                            return note.equals(place) || note.equals("branch");
                        });
        String primaryText = names.primary() == null ? bare : names.primary();
        NameInfo primary =
                new NameInfo(
                        primaryText,
                        null,
                        null,
                        null,
                        names.title(),
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        DebarmentNames.script(primaryText));
        List<String> others = new ArrayList<>(names.others());
        String subtitle = text(row, "subtitle");
        if (subtitle != null) {
            String other = subtitle.replaceAll("\\s+", " ").strip();
            if (other.startsWith("(") && other.endsWith(")")) {
                other = other.substring(1, other.length() - 1).strip();
            }
            if (!other.isEmpty()) {
                others.add(other);
            }
        }
        List<NameInfo> aliases = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        seen.add(primaryText.toLowerCase(Locale.ROOT));
        for (String other : others) {
            if (seen.add(other.toLowerCase(Locale.ROOT))) {
                aliases.add(DebarmentNames.alias(other));
            }
        }
        for (Map.Entry<IdentifierType, String> number : names.numbers()) {
            identifiers.add(new Identifier(number.getKey(), number.getValue(), nationality, null));
        }

        String institution = text(row, "originatingInstitution");
        List<SanctionsProgram> programs =
                institution == null
                        ? List.of()
                        : List.of(
                                new SanctionsProgram(
                                        institution, institution, ListSource.EBRD_INELIGIBLE));
        String practiceText = text(row, "prohibitedPractice");
        List<String> reasons = new ArrayList<>();
        if (practiceText != null) {
            for (String practice : practiceText.split("\\s*,\\s*")) {
                if (!practice.isBlank()) {
                    reasons.add(practice.strip());
                }
            }
        }

        StringJoiner remarks = new StringJoiner("\n");
        if (from != null || untilText != null) {
            StringBuilder period = new StringBuilder("Ineligible");
            if (from != null) {
                period.append(" from ").append(from);
            }
            if (until != null) {
                period.append(" to ").append(until);
            } else if (untilText != null) {
                period.append(from == null ? ": " : ", ").append(untilText);
            }
            remarks.add(period.toString());
        }
        LocalDate effective = date(text(row, "dateNoticeEffectiveAtEBRD"));
        if (effective != null) {
            remarks.add("Notice effective at the EBRD: " + effective);
        }
        if (practiceText != null) {
            remarks.add("Prohibited practice: " + practiceText);
        }
        String jurisdiction = text(row, "jurisdictionOfJudgement");
        if (jurisdiction != null) {
            remarks.add("Jurisdiction of judgement: " + jurisdiction);
        }
        if (!individual && nationality != null) {
            remarks.add("Nationality: " + nationality);
        }
        if (!name.equals(primaryText)) {
            remarks.add("Name as published: " + name);
        }

        LocalDate listed = from != null ? from : effective;
        return new SanctionedEntity(
                        ids.next(rawName, institution, practiceText, fromText, untilText),
                        individual ? EntityType.INDIVIDUAL : EntityType.ENTITY,
                        ListSource.EBRD_INELIGIBLE,
                        primary,
                        aliases,
                        addresses(text(row, "address"), nationality),
                        identifiers,
                        individual && nationality != null ? List.of(nationality) : List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        remarks.length() == 0 ? null : remarks.toString(),
                        programs,
                        listed == null ? null : listed.atStartOfDay(ZoneOffset.UTC).toInstant(),
                        Instant.now(),
                        Set.of(RiskTopic.DEBARMENT),
                        List.of())
                .withListingReasons(reasons);
    }

    /**
     * Splits the address text into addresses. Some rows hold several, written {@code Address 1: ...
     * $ Address 2: ...}; an address given as {@code Currently Unknown} is left out.
     */
    static List<Address> addresses(String text, String nationality) {
        List<Address> addresses = new ArrayList<>();
        if (text != null) {
            for (String part : text.split("\\$")) {
                String full =
                        ADDRESS_LABEL
                                .matcher(part)
                                .replaceFirst("")
                                .replaceAll("\\s+", " ")
                                .replaceAll("\\s+,", ",")
                                .strip();
                if (full.isEmpty()
                        || full.toLowerCase(Locale.ROOT).startsWith("currently unknown")) {
                    continue;
                }
                addresses.add(new Address(null, null, null, null, nationality, full));
            }
        }
        if (addresses.isEmpty() && nationality != null) {
            addresses.add(new Address(null, null, null, null, nationality, nationality));
        }
        return addresses;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || value.isContainerNode()) {
            return null;
        }
        String s = value.asText().strip();
        return s.isEmpty() ? null : s;
    }

    private static LocalDate date(String value) {
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(value, DATE);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
