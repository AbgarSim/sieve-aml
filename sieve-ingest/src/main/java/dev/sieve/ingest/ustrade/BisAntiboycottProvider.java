package dev.sieve.ingest.ustrade;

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
import dev.sieve.core.model.ScriptType;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.HtmlTables;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoField;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the U.S. Bureau of Industry and Security's list of alleged antiboycott violations: the
 * companies against which BIS's Office of Antiboycott Compliance (OAC) issued an order in an
 * antiboycott case under the Export Administration Regulations.
 *
 * <p>The page holds one HTML table with the case id (linked to the order as a PDF), the case name
 * and the order date ("MM/dd/yy"). A name written "X (aka Y)" gets Y as an alias; other bracketed
 * parts, usually the office or country concerned, stay in the name. Ids are {@code us-bis-ab-} plus
 * the case id, which BIS assigns. Records are typed as entities and tagged {@link
 * RiskTopic#REGULATORY}, as enforcement orders are.
 *
 * @see <a
 *     href="https://www.bis.gov/about-bis/bis-leadership-and-offices/OAC/alleged-antiboycott-violations">BIS:
 *     Alleged Antiboycott Violations</a>
 */
public final class BisAntiboycottProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.bis.gov/about-bis/bis-leadership-and-offices/OAC/"
                    + "alleged-antiboycott-violations";
    private static final String SITE = "https://www.bis.gov";
    private static final String PROGRAM = "US-BIS-ANTIBOYCOTT";
    private static final String PROGRAM_NAME =
            "BIS Office of Antiboycott Compliance: alleged antiboycott violations";
    private static final Pattern CASE_ID = Pattern.compile("[A-Z]\\d+");
    private static final Pattern HREF =
            Pattern.compile("href=\"([^\"]+)\"", Pattern.CASE_INSENSITIVE);
    private static final Pattern AKA =
            Pattern.compile(
                    "^(.*?)\\s*\\(\\s*(?:aka|a\\.k\\.a\\.)\\s+(.+?)\\s*\\)\\s*$",
                    Pattern.CASE_INSENSITIVE);
    private static final DateTimeFormatter ORDER_DATE =
            new DateTimeFormatterBuilder()
                    .appendPattern("MM/dd/")
                    .appendValueReduced(ChronoField.YEAR, 2, 2, 1970)
                    .toFormatter(Locale.US);

    /** Creates a provider that reads the BIS page. */
    public BisAntiboycottProvider() {
        super(ListSource.US_BIS_ANTIBOYCOTT, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the page URL
     * @param httpClient the HTTP client to use
     */
    public BisAntiboycottProvider(URI uri, HttpClient httpClient) {
        super(ListSource.US_BIS_ANTIBOYCOTT, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        String html = new String(body, StandardCharsets.UTF_8);
        for (List<List<String>> table : HtmlTables.tables(html)) {
            if (table.isEmpty()
                    || table.get(0).isEmpty()
                    || !HtmlTables.text(table.get(0).get(0)).equalsIgnoreCase("Case ID")) {
                continue;
            }
            List<SanctionedEntity> entities = new ArrayList<>();
            for (List<String> row : table.subList(1, table.size())) {
                if (row.size() < 3) {
                    continue;
                }
                String caseId = HtmlTables.text(row.get(0));
                String name = HtmlTables.text(row.get(1));
                if (!CASE_ID.matcher(caseId).matches() || name.isEmpty()) {
                    continue;
                }
                Matcher href = HREF.matcher(row.get(0));
                String order = href.find() ? absolute(href.group(1)) : null;
                entities.add(toEntity(caseId, name, date(HtmlTables.text(row.get(2))), order));
            }
            if (entities.isEmpty()) {
                break;
            }
            return entities;
        }
        throw new ListIngestionException(
                "BIS antiboycott page has no case table; the page changed",
                ListSource.US_BIS_ANTIBOYCOTT);
    }

    private static SanctionedEntity toEntity(
            String caseId, String listed, LocalDate orderDate, String order) {
        String primary = listed;
        List<NameInfo> aliases = new ArrayList<>();
        Matcher aka = AKA.matcher(listed);
        if (aka.matches()) {
            primary = aka.group(1);
            aliases.add(
                    new NameInfo(
                            aka.group(2),
                            null,
                            null,
                            null,
                            null,
                            NameType.AKA,
                            NameStrength.STRONG,
                            ScriptType.LATIN));
        }
        StringBuilder remarks = new StringBuilder("Order in BIS antiboycott case ").append(caseId);
        if (orderDate != null) {
            remarks.append(" dated ").append(orderDate);
        }
        SanctionedEntity entity =
                new SanctionedEntity(
                        "us-bis-ab-" + caseId.toLowerCase(Locale.ROOT),
                        EntityType.ENTITY,
                        ListSource.US_BIS_ANTIBOYCOTT,
                        new NameInfo(
                                primary,
                                null,
                                null,
                                null,
                                null,
                                NameType.PRIMARY,
                                NameStrength.STRONG,
                                ScriptType.LATIN),
                        aliases,
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        remarks.toString(),
                        List.of(
                                new SanctionsProgram(
                                        PROGRAM, PROGRAM_NAME, ListSource.US_BIS_ANTIBOYCOTT)),
                        orderDate == null
                                ? null
                                : orderDate.atStartOfDay(ZoneOffset.UTC).toInstant(),
                        Instant.now(),
                        Set.of(RiskTopic.REGULATORY),
                        List.of());
        if (order == null) {
            return entity;
        }
        return entity.withLinks(
                List.of(
                        new EntityLink(
                                order,
                                "BIS order, case " + caseId,
                                LinkKind.SOURCE_PAGE,
                                orderDate)));
    }

    private static String absolute(String href) {
        if (href.startsWith("http://") || href.startsWith("https://")) {
            return href;
        }
        return SITE + (href.startsWith("/") ? href : "/" + href);
    }

    static LocalDate date(String value) {
        try {
            return LocalDate.parse(value.strip(), ORDER_DATE);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
