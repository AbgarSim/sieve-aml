package dev.sieve.ingest.uscbp;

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
import dev.sieve.core.model.VesselDetails;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.CsvRows;
import dev.sieve.ingest.DebarmentNames;
import dev.sieve.ingest.HttpClientFactory;
import dev.sieve.ingest.StableIds;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the Withhold Release Orders (WROs) and Findings of U.S. Customs and Border Protection
 * (CBP): producers, factories, prisons and fishing vessels whose goods CBP detains or seizes at the
 * border because it suspects or has found that they were made with forced labor (19 U.S.C. 1307).
 *
 * <p>CBP publishes the orders as a CSV dataset on its public data portal, under a file name that
 * carries the date of each update, so this provider reads the dataset page first and follows its
 * CSV link. Each row is one order: effective date, country, merchandise, WRO or Finding, industry,
 * status, a press release or Federal Register link, the entity and remarks.
 *
 * <p>The entity field can hold several parties separated by {@code ;}, other names after {@code
 * a/k/a}, and words such as {@code and its subsidiaries}, which are kept in the remarks. A field
 * such as {@code Fishing Vessel: Da Wang} is a vessel; {@code Fishing Vessels owned by X} is the
 * owner. Rows that describe goods rather than name a party (such as all cotton produced in a
 * country) are left out, and so are orders CBP marks inactive. Each party is one record, with every
 * order naming it; ids are {@code us-cbp-wro-} plus a hash of the party's name. The file is mostly
 * UTF-8 but has had stray Windows-1252 bytes, so it is read as Windows-1252 when it is not valid
 * UTF-8. Records are tagged {@link RiskTopic#EXPORT_CONTROL}.
 *
 * <p>The site refuses GitHub's cloud runners, so this list is fetched by the Blocked sources
 * workflow on the project's own runner.
 *
 * @see <a href="https://www.cbp.gov/document/stats/withhold-release-orders-findings">CBP: Withhold
 *     Release Orders &amp; Findings dataset</a>
 */
public final class UsCbpWroProvider extends AbstractListProvider {

    private static final String DEFAULT_PAGE =
            "https://www.cbp.gov/document/stats/withhold-release-orders-findings";

    private static final Pattern CSV_LINK =
            Pattern.compile(
                    "href=\"([^\"]*withhold-release-orders[^\"]*\\.csv)\"",
                    Pattern.CASE_INSENSITIVE);
    private static final Pattern VESSEL = Pattern.compile("(?i)^Fishing Vessel\\s*:\\s*(.+)$");
    private static final Pattern OWNED_BY =
            Pattern.compile("(?i)^Fishing Vessels owned by\\s+(.+)$");
    private static final Pattern GROUP =
            Pattern.compile(
                    "(?i)\\s+and\\s+(?:(?:its|their)\\s+(?:\\w+\\s+)?(?:subsidiar|subordinate)"
                            + "|subsidiar).*$");
    private static final Pattern DESCRIPTION = Pattern.compile("(?i)\\bproduced\\b");
    private static final Pattern PLACE =
            Pattern.compile("\\s*(?:\\(of ([^)]+)\\)|\\bin ([A-Z][^()]*))$");
    private static final Pattern PAIR =
            Pattern.compile(
                    "^((?:(?! and (?:its|their) ).)+?(?:Ltd\\.?|Limited|Inc\\.|S\\.A\\. de C\\.V\\.|L\\.L\\.C\\.))\\s+and\\s+(?!(?:its|their)\\b)(.+)$");
    private static final Pattern LEGAL_FORM =
            Pattern.compile("(?i)^(?:Ltd|Limited|Inc|Co|LLC|S\\.?A|Pvt)\\.?$");

    private final URI pageUri;

    /** Creates a provider that reads CBP's dataset page and its CSV file. */
    public UsCbpWroProvider() {
        this(URI.create(DEFAULT_PAGE), null);
    }

    /**
     * Creates a provider with a custom dataset page and HTTP client (for testing).
     *
     * @param pageUri the dataset page that links the CSV file
     * @param httpClient the HTTP client to use, or {@code null} for the default
     */
    public UsCbpWroProvider(URI pageUri, HttpClient httpClient) {
        super(
                ListSource.US_CBP_WRO,
                pageUri,
                "text/csv",
                httpClient == null
                        ? HttpClientFactory.createTrustAllClient(Duration.ofSeconds(30))
                        : httpClient,
                Duration.ofSeconds(60));
        this.pageUri = pageUri;
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        HttpResponse<byte[]> page =
                client.send(
                        HttpRequest.newBuilder(pageUri)
                                .timeout(Duration.ofSeconds(60))
                                .header("Accept", "text/html")
                                .header("User-Agent", "sieve-aml/1.0")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (page.statusCode() != 200) {
            throw new IOException("CBP WRO dataset page failed [status=" + page.statusCode() + "]");
        }
        String link = csvLink(new String(page.body(), StandardCharsets.UTF_8));
        if (link == null) {
            throw new IOException("CBP WRO dataset page no longer links a CSV file");
        }
        URI file = pageUri.resolve(link);
        log.info("CBP WRO dataset file [uri={}]", file);
        return builder.uri(file).GET().build();
    }

    /**
     * Returns the first link to the WRO CSV file on the dataset page.
     *
     * @param html the dataset page
     * @return the link as written, or {@code null}
     */
    static String csvLink(String html) {
        Matcher m = CSV_LINK.matcher(html);
        return m.find() ? m.group(1).replace("&amp;", "&") : null;
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<List<String>> rows = CsvRows.parse(decode(body));
        if (rows.isEmpty()) {
            throw new ListIngestionException("CBP WRO file is empty", ListSource.US_CBP_WRO);
        }
        Map<String, Integer> col = new HashMap<>();
        List<String> header = rows.get(0);
        for (int i = 0; i < header.size(); i++) {
            col.put(header.get(i).strip().toLowerCase(Locale.ROOT), i);
        }
        for (String needed : List.of("effective date", "entity", "wro/finding", "status")) {
            if (!col.containsKey(needed)) {
                throw new ListIngestionException(
                        "CBP WRO file has no '" + needed + "' column; the layout changed",
                        ListSource.US_CBP_WRO);
            }
        }
        Map<String, Party> parties = new LinkedHashMap<>();
        for (List<String> row : rows.subList(1, rows.size())) {
            String entity = get(row, col, "entity");
            String status = get(row, col, "status");
            if (entity == null
                    || DESCRIPTION.matcher(entity).find()
                    || (status != null && status.toLowerCase(Locale.ROOT).startsWith("inactive"))) {
                continue;
            }
            Order order =
                    new Order(
                            date(get(row, col, "effective date")),
                            get(row, col, "wro/finding"),
                            get(row, col, "merchandise"),
                            status,
                            get(row, col, "press release"),
                            get(row, col, "remarks"));
            String country = get(row, col, "country");
            String countryCode = get(row, col, "country code");
            boolean vesselRow = "FV".equalsIgnoreCase(countryCode);
            for (String text : parts(entity)) {
                List<String> notes = new ArrayList<>();
                EntityType type = EntityType.ENTITY;
                Matcher vessel = VESSEL.matcher(text);
                Matcher owner = OWNED_BY.matcher(text);
                if (vessel.matches()) {
                    type = EntityType.VESSEL;
                    text = vessel.group(1).strip();
                } else if (owner.matches()) {
                    notes.add("Owner of the fishing vessels named in the order");
                    text = owner.group(1).strip();
                }
                Matcher group = GROUP.matcher(text);
                if (group.find()) {
                    notes.add("Order also covers: " + group.group().strip());
                    text = text.substring(0, group.start()).strip();
                }
                Matcher place = PLACE.matcher(text);
                if (place.find()) {
                    notes.add(
                            "Location given in the order: "
                                    + (place.group(1) != null ? place.group(1) : place.group(2))
                                            .strip());
                    text = text.substring(0, place.start()).strip();
                }
                text = text.replaceAll("\\.{2,}$", ".");
                DebarmentNames.Parsed names = DebarmentNames.parse(text, false, n -> false);
                String primary = names.primary() == null ? text : names.primary();
                String key = type + "|" + primary.toLowerCase(Locale.ROOT);
                Party party =
                        parties.computeIfAbsent(
                                key,
                                k ->
                                        new Party(
                                                primary,
                                                vesselRow ? null : country,
                                                new ArrayList<>(),
                                                new ArrayList<>(),
                                                new ArrayList<>()));
                party.type = type;
                for (String other : names.others()) {
                    if (!party.aliases.contains(other)) {
                        party.aliases.add(other);
                    }
                }
                for (String note : notes) {
                    if (!party.notes.contains(note)) {
                        party.notes.add(note);
                    }
                }
                party.orders.add(order);
            }
        }
        StableIds ids = new StableIds("us-cbp-wro-");
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Party party : parties.values()) {
            entities.add(party.toEntity(ids));
        }
        return entities;
    }

    /**
     * Splits an entity field into the parties it names: on {@code ;}, on {@code and} between two
     * company names that end in a legal form, and on commas when the field is a list of names
     * ending in {@code , and}, keeping legal forms such as {@code Ltd.} with their name. A lone
     * place written after the parties, such as {@code ; Kathmandu.}, is dropped.
     *
     * @param entity the entity field
     * @return the parties' names, without spare spaces
     */
    static List<String> parts(String entity) {
        List<String> parts = new ArrayList<>();
        for (String part : entity.replace('\u00a0', ' ').split("\\s*;\\s*")) {
            String text = part.replaceAll("\\s+", " ").strip();
            if (text.isEmpty() || !text.contains(" ") && text.endsWith(".")) {
                continue;
            }
            Matcher pair = PAIR.matcher(text);
            if (pair.matches()) {
                parts.add(pair.group(1).strip());
                parts.add(pair.group(2).strip());
                continue;
            }
            if (!text.contains(", and ")) {
                parts.add(text);
                continue;
            }
            List<String> list = new ArrayList<>();
            for (String item : text.split("\\s*,\\s*")) {
                String name = item.replaceFirst("^and\\s+", "").strip();
                if (LEGAL_FORM.matcher(name).matches() && !list.isEmpty()) {
                    list.set(list.size() - 1, list.get(list.size() - 1) + ", " + name);
                } else if (!name.isEmpty()) {
                    list.add(name);
                }
            }
            // A one-word item means the commas are inside one name ("Agriculture, Industry, and
            // Trade Co., Ltd."), not between parties.
            if (list.stream().anyMatch(n -> !n.contains(" "))) {
                parts.add(text);
            } else {
                parts.addAll(list);
            }
        }
        return parts;
    }

    /** One WRO or Finding row. */
    record Order(
            LocalDate date,
            String kind,
            String merchandise,
            String status,
            String link,
            String remarks) {

        String line() {
            StringBuilder s = new StringBuilder(kind == null ? "Order" : kind);
            if (date != null) {
                s.append(' ').append(date);
            }
            if (merchandise != null) {
                s.append(": ").append(merchandise);
            }
            if (status != null) {
                s.append(" (").append(status).append(')');
            }
            return s.toString();
        }
    }

    /** A party with every order naming it. */
    static final class Party {
        private final String name;
        private final String country;
        private final List<String> aliases;
        private final List<String> notes;
        private final List<Order> orders;
        private EntityType type = EntityType.ENTITY;

        Party(
                String name,
                String country,
                List<String> aliases,
                List<String> notes,
                List<Order> orders) {
            this.name = name;
            this.country = country;
            this.aliases = aliases;
            this.notes = notes;
            this.orders = orders;
        }

        SanctionedEntity toEntity(StableIds ids) {
            List<String> reasons = new ArrayList<>();
            List<String> remarks = new ArrayList<>(notes);
            if (country != null) {
                remarks.add(0, "Country of the order: " + country);
            }
            List<EntityLink> links = new ArrayList<>();
            List<SanctionsProgram> programs = new ArrayList<>();
            LocalDate first = null;
            for (Order order : orders) {
                reasons.add(order.line());
                if (order.remarks() != null) {
                    remarks.add(
                            order.line()
                                    + " remarks: "
                                    + order.remarks().replaceAll("\\s*\\n\\s*", " ").strip());
                }
                if (order.link() != null
                        && order.link().startsWith("http")
                        && links.stream().noneMatch(l -> l.url().equals(order.link()))) {
                    links.add(
                            new EntityLink(
                                    order.link(),
                                    order.line(),
                                    order.link().contains("federalregister.gov")
                                            ? LinkKind.LEGAL_ACT
                                            : LinkKind.SOURCE_PAGE,
                                    order.date()));
                }
                boolean finding = "finding".equalsIgnoreCase(order.kind());
                SanctionsProgram program =
                        finding
                                ? new SanctionsProgram(
                                        "US-CBP-FINDING",
                                        "CBP Finding of forced labor (19 U.S.C. 1307)",
                                        ListSource.US_CBP_WRO)
                                : new SanctionsProgram(
                                        "US-CBP-WRO",
                                        "CBP Withhold Release Order (19 U.S.C. 1307)",
                                        ListSource.US_CBP_WRO);
                if (!programs.contains(program)) {
                    programs.add(program);
                }
                if (order.date() != null && (first == null || order.date().isBefore(first))) {
                    first = order.date();
                }
            }
            List<NameInfo> aliasNames = new ArrayList<>();
            for (String alias : aliases) {
                aliasNames.add(DebarmentNames.alias(alias));
            }
            SanctionedEntity entity =
                    new SanctionedEntity(
                                    ids.next(type.name(), name),
                                    type,
                                    ListSource.US_CBP_WRO,
                                    new NameInfo(
                                            name,
                                            null,
                                            null,
                                            null,
                                            null,
                                            NameType.PRIMARY,
                                            NameStrength.STRONG,
                                            DebarmentNames.script(name)),
                                    aliasNames,
                                    List.of(),
                                    List.of(),
                                    List.of(),
                                    List.of(),
                                    List.of(),
                                    List.of(),
                                    String.join("\n", remarks),
                                    programs,
                                    first == null
                                            ? null
                                            : first.atStartOfDay(ZoneOffset.UTC).toInstant(),
                                    Instant.now(),
                                    Set.of(RiskTopic.EXPORT_CONTROL),
                                    List.of())
                            .withListingReasons(reasons)
                            .withLinks(links);
            return type == EntityType.VESSEL
                    ? entity.withVessel(new VesselDetails(null, "Fishing vessel", null, null, null))
                    : entity;
        }
    }

    /** Reads the file as UTF-8, or as Windows-1252 when it is not valid UTF-8. */
    static String decode(byte[] body) {
        try {
            return StandardCharsets.UTF_8
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(body))
                    .toString();
        } catch (CharacterCodingException e) {
            return new String(body, Charset.forName("windows-1252"));
        }
    }

    private static String get(List<String> row, Map<String, Integer> col, String name) {
        Integer i = col.get(name);
        String value = i == null ? null : CsvRows.field(row, i);
        return value == null ? null : value.replace('\u00a0', ' ').strip();
    }

    private static LocalDate date(String value) {
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(value.strip());
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
