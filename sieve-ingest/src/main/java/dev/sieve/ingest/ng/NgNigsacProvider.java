package dev.sieve.ingest.ng;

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
import dev.sieve.ingest.HtmlTables;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the Nigeria Sanctions List, kept by the Nigeria Sanctions Committee (NSC) under section
 * 54 of the Terrorism (Prevention and Prohibition) Act, 2022.
 *
 * <p>The committee's site lists designated individuals and entities in two tables, each row linking
 * to a details page. There is no download, so the provider reads the list page and then every
 * details page (four at a time). Individuals carry names in parts, date and place of birth,
 * nationality, other names and address; entities carry the incorporation (RC) number and date. The
 * reason for designation goes into remarks. Each record becomes one entity tagged {@link
 * RiskTopic#SANCTION}, with id {@code ng-} plus the committee's reference (such as {@code
 * NLISWi.24}), or {@code ng-ind-}/{@code ng-ent-} plus the page id when the reference is missing or
 * already taken by another record.
 *
 * @see <a href="https://nigsac.gov.ng/IndSancList">Nigeria Sanctions Committee: sanctions list</a>
 */
public final class NgNigsacProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://nigsac.gov.ng/IndSancList";
    private static final String PROGRAM = "NG-NSC";
    private static final int PARALLEL = 4;
    private static final int MAX_DETAILS = 1000;

    private static final Pattern ROW = Pattern.compile("(?s)<tr[^>]*>(.*?)</tr>");
    private static final Pattern CELL = Pattern.compile("(?s)<td[^>]*>(.*?)</td>");
    private static final Pattern LINK =
            Pattern.compile("href=\"/?((Ind|Ent)SancDetails\\?id=(\\d+))\"");
    private static final Pattern TERM = Pattern.compile("(?s)<(dt|dd)[^>]*>(.*?)</\\1>");
    private static final Pattern DATE =
            Pattern.compile("(\\d{1,2})\\s*/\\s*(\\d{1,2})\\s*[A-Za-z]*\\s*/\\s*(\\d{4})");

    private volatile Map<String, String> details = Map.of();

    /** One row of the list page: the details link, its kind and what the row shows. */
    record ListRow(String path, boolean individual, String pageId, String name, String reference) {}

    /** Creates a provider that reads the committee's site. */
    public NgNigsacProvider() {
        super(ListSource.NG_NIGSAC, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom list URI and HTTP client (for testing).
     *
     * @param listUri the list page
     * @param httpClient the HTTP client to use
     */
    public NgNigsacProvider(URI listUri, HttpClient httpClient) {
        super(ListSource.NG_NIGSAC, listUri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    /** A failed details page starts the whole download again. */
    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        List<ListRow> rows = rows(get(client, sourceUri()));
        if (rows.size() > MAX_DETAILS) {
            throw new IOException("Nigeria sanctions list links too many pages: " + rows.size());
        }
        Map<String, Future<String>> pending = new LinkedHashMap<>();
        Semaphore permits = new Semaphore(PARALLEL);
        Map<String, String> fetched = new LinkedHashMap<>();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (ListRow row : rows) {
                URI uri = sourceUri().resolve("/" + row.path());
                pending.put(
                        row.path(),
                        pool.submit(
                                () -> {
                                    permits.acquire();
                                    try {
                                        return get(client, uri);
                                    } finally {
                                        permits.release();
                                    }
                                }));
            }
            for (Map.Entry<String, Future<String>> e : pending.entrySet()) {
                fetched.put(e.getKey(), e.getValue().get());
            }
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            throw cause instanceof IOException io ? io : new IOException(cause);
        }
        log.info("NG NIGSAC details pages fetched [pages={}]", fetched.size());
        details = fetched;
        return builder.GET().build();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        return parse(new String(responseBody, StandardCharsets.UTF_8), details);
    }

    /**
     * Builds the entities from the list page and the details pages fetched for it.
     *
     * @param listHtml the list page
     * @param detailPages details pages by their path, such as {@code IndSancDetails?id=11}
     * @return one entity per list row
     * @throws ListIngestionException if the page no longer holds the list
     */
    static List<SanctionedEntity> parse(String listHtml, Map<String, String> detailPages)
            throws ListIngestionException {
        List<ListRow> rows = rows(listHtml);
        if (rows.isEmpty()) {
            throw new ListIngestionException(
                    "Nigeria sanctions list page has no rows linking to details; the page changed",
                    ListSource.NG_NIGSAC);
        }
        List<SanctionedEntity> entities = new ArrayList<>();
        Set<String> ids = new LinkedHashSet<>();
        for (ListRow row : rows) {
            Map<String, List<String>> fields = fields(detailPages.getOrDefault(row.path(), ""));
            SanctionedEntity entity = entity(row, fields, false);
            if (!ids.add(entity.id())) {
                // The committee has reused a reference; the page id keeps both records.
                entity = entity(row, fields, true);
                if (!ids.add(entity.id())) {
                    continue;
                }
            }
            entities.add(entity);
        }
        return entities;
    }

    static List<ListRow> rows(String html) {
        List<ListRow> rows = new ArrayList<>();
        Matcher row = ROW.matcher(html);
        while (row.find()) {
            Matcher link = LINK.matcher(row.group(1));
            if (!link.find()) {
                continue;
            }
            List<String> cells = new ArrayList<>();
            Matcher cell = CELL.matcher(row.group(1));
            while (cell.find()) {
                cells.add(HtmlTables.text(cell.group(1)));
            }
            boolean individual = link.group(2).equals("Ind");
            String name = cells.size() > 1 ? blank(cells.get(1)) : null;
            String reference = individual && cells.size() > 2 ? blank(cells.get(2)) : null;
            rows.add(new ListRow(link.group(1), individual, link.group(3), name, reference));
        }
        return rows;
    }

    /** The label and values of a details page, values of one label in page order. */
    static Map<String, List<String>> fields(String html) {
        Map<String, List<String>> fields = new LinkedHashMap<>();
        String label = null;
        Matcher m = TERM.matcher(html);
        while (m.find()) {
            String text = HtmlTables.text(m.group(2)).replaceFirst("^-\\s*", "").strip();
            if (m.group(1).equals("dt")) {
                label = text.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
                fields.putIfAbsent(label, new ArrayList<>());
            } else if (label != null && !text.isEmpty() && !text.equals("-")) {
                fields.get(label).add(text);
            }
        }
        return fields;
    }

    private static SanctionedEntity entity(
            ListRow row, Map<String, List<String>> f, boolean byPageId) {
        EntityType type = row.individual() ? EntityType.INDIVIDUAL : EntityType.ENTITY;
        String reference = first(f, "referancenumber", "referencenumber");
        if (reference == null) {
            reference = row.reference();
        }
        String id =
                reference != null && !byPageId
                        ? "ng-" + reference.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9.]", "")
                        : "ng-" + (row.individual() ? "ind-" : "ent-") + row.pageId();

        NameInfo primary;
        if (row.individual()) {
            String given = first(f, "firstname");
            String middle = first(f, "middlename");
            String family = first(f, "surname");
            StringJoiner full = new StringJoiner(" ");
            for (String part : new String[] {given, middle, family}) {
                if (part != null) {
                    full.add(part);
                }
            }
            String name = full.length() > 0 ? full.toString() : row.name();
            primary =
                    new NameInfo(
                            collapse(name),
                            given,
                            family,
                            middle,
                            null,
                            NameType.PRIMARY,
                            NameStrength.STRONG,
                            null);
        } else {
            String name = first(f, "entityname");
            primary =
                    new NameInfo(
                            collapse(name != null ? name : row.name()),
                            null,
                            null,
                            null,
                            null,
                            NameType.PRIMARY,
                            NameStrength.STRONG,
                            null);
        }

        List<NameInfo> aliases = new ArrayList<>();
        for (String alias : f.getOrDefault("aliases", List.of())) {
            String a = collapse(alias);
            if (!a.equalsIgnoreCase(primary.fullName())) {
                aliases.add(
                        new NameInfo(
                                a,
                                null,
                                null,
                                null,
                                null,
                                NameType.AKA,
                                a.contains(" ") ? NameStrength.STRONG : NameStrength.WEAK,
                                null));
            }
        }

        List<Address> addresses = new ArrayList<>();
        for (String address : f.getOrDefault("address", List.of())) {
            addresses.add(new Address(null, null, null, null, null, collapse(address)));
        }
        List<Identifier> identifiers = new ArrayList<>();
        String rc = first(f, "incorporationnumber");
        if (rc != null) {
            identifiers.add(
                    new Identifier(
                            IdentifierType.REGISTRATION_NUMBER,
                            rc.replaceFirst("(?i)^RC\\s*:?\\s*", "RC "),
                            "NG",
                            "Corporate Affairs Commission registration"));
        }

        List<LocalDate> births = new ArrayList<>();
        LocalDate dob = date(first(f, "dateofbirth"));
        if (dob != null) {
            births.add(dob);
        }
        List<String> placesOfBirth = new ArrayList<>();
        String city = first(f, "birthcity");
        String country = first(f, "birthcountry");
        if (city != null || country != null) {
            placesOfBirth.add(
                    city != null && country != null
                            ? city + ", " + country
                            : city != null ? city : country);
        }

        StringJoiner remarks = new StringJoiner("\n");
        String reason = first(f, "reasonfordesignation");
        if (reason != null) {
            remarks.add("Reason for designation: " + collapse(reason));
        }
        String comments = first(f, "comments");
        if (comments != null) {
            remarks.add(collapse(comments));
        }
        LocalDate incorporated = date(first(f, "incorporationdate"));
        if (incorporated != null) {
            remarks.add("Incorporated: " + incorporated);
        }
        LocalDate sanctioned = date(first(f, "sanctiondate"));
        LocalDate recorded = date(first(f, "recorddate"));
        LocalDate listed = sanctioned != null ? sanctioned : recorded;

        return new SanctionedEntity(
                id,
                type,
                ListSource.NG_NIGSAC,
                primary,
                aliases,
                addresses,
                identifiers,
                f.getOrDefault("nationality", List.of()),
                List.of(),
                births,
                placesOfBirth,
                remarks.length() == 0 ? null : remarks.toString(),
                List.of(
                        new SanctionsProgram(
                                PROGRAM,
                                "Nigeria Sanctions List (Terrorism (Prevention and"
                                        + " Prohibition) Act 2022, s. 54)",
                                ListSource.NG_NIGSAC)),
                listed == null ? null : listed.atStartOfDay(ZoneOffset.UTC).toInstant(),
                Instant.now(),
                Set.of(RiskTopic.SANCTION),
                List.of());
    }

    private static String first(Map<String, List<String>> fields, String... labels) {
        for (String label : labels) {
            List<String> values = fields.get(label);
            if (values != null && !values.isEmpty()) {
                return values.get(0);
            }
        }
        return null;
    }

    private static String collapse(String s) {
        return s == null ? null : s.replaceAll("\\s+", " ").strip();
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    static LocalDate date(String value) {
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

    private static String get(HttpClient client, URI uri) throws IOException, InterruptedException {
        HttpResponse<byte[]> response =
                client.send(
                        HttpRequest.newBuilder(uri)
                                .timeout(Duration.ofSeconds(60))
                                .header("User-Agent", "sieve-aml/1.0")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) {
            throw new IOException(
                    "Nigeria sanctions page failed [uri="
                            + uri
                            + ", status="
                            + response.statusCode()
                            + "]");
        }
        return new String(response.body(), StandardCharsets.UTF_8);
    }
}
