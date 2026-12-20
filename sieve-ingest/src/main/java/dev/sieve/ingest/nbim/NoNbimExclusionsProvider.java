package dev.sieve.ingest.nbim;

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
import dev.sieve.ingest.HtmlTables;
import dev.sieve.ingest.StableIds;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the companies that Norges Bank has excluded from, or placed under observation in, the
 * Government Pension Fund Global, as published by Norges Bank Investment Management (NBIM).
 *
 * <p>The page holds one HTML table: company name (often linked to the announcement of the
 * decision), a note column ("Former X" for an earlier name, or the subsidiaries a decision covers),
 * category (product- or conduct-based), criterion, decision ("Exclusion" or "Observation") and
 * publishing date ("dd.MM.yyyy"). A "Former" name becomes a former-name alias and other notes go to
 * the remarks. Ids are {@code no-nbim-} plus a hash of the company name. Records are typed as
 * entities and tagged {@link RiskTopic#DEBARMENT}: the fund may not invest in an excluded company.
 *
 * @see <a href="https://www.nbim.no/en/responsible-investment/exclusion-of-companies/">NBIM:
 *     Observation and exclusion of companies</a>
 */
public final class NoNbimExclusionsProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.nbim.no/en/responsible-investment/exclusion-of-companies/";
    private static final String SITE = "https://www.nbim.no";
    private static final String PROGRAM = "NO-NBIM-EXCLUSION";
    private static final String PROGRAM_NAME =
            "Norges Bank: exclusion and observation of companies (Government Pension Fund Global)";
    private static final Pattern FORMER =
            Pattern.compile("^Former\\s+(.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern HREF =
            Pattern.compile("href=\"([^\"]+)\"", Pattern.CASE_INSENSITIVE);
    private static final DateTimeFormatter DAY =
            DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.ROOT);

    /** Creates a provider that reads the NBIM page. */
    public NoNbimExclusionsProvider() {
        super(ListSource.NO_NBIM_EXCLUSIONS, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the page URL
     * @param httpClient the HTTP client to use
     */
    public NoNbimExclusionsProvider(URI uri, HttpClient httpClient) {
        super(ListSource.NO_NBIM_EXCLUSIONS, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        String html = new String(body, StandardCharsets.UTF_8);
        for (List<List<String>> table : HtmlTables.tables(html)) {
            if (table.isEmpty()
                    || table.get(0).size() < 6
                    || !HtmlTables.text(table.get(0).get(0)).equalsIgnoreCase("Company")) {
                continue;
            }
            StableIds ids = new StableIds("no-nbim-");
            List<SanctionedEntity> entities = new ArrayList<>();
            for (List<String> row : table.subList(1, table.size())) {
                if (row.size() < 6) {
                    continue;
                }
                String name = HtmlTables.text(row.get(0));
                if (name.isEmpty()) {
                    continue;
                }
                Matcher href = HREF.matcher(row.get(0));
                entities.add(
                        toEntity(
                                ids.next(name),
                                name,
                                HtmlTables.text(row.get(1)),
                                HtmlTables.text(row.get(2)),
                                HtmlTables.text(row.get(3)),
                                HtmlTables.text(row.get(4)),
                                date(HtmlTables.text(row.get(5))),
                                href.find() ? absolute(href.group(1)) : null));
            }
            if (entities.isEmpty()) {
                break;
            }
            return entities;
        }
        throw new ListIngestionException(
                "NBIM exclusion page has no company table; the page changed",
                ListSource.NO_NBIM_EXCLUSIONS);
    }

    private static SanctionedEntity toEntity(
            String id,
            String name,
            String note,
            String category,
            String criterion,
            String decision,
            LocalDate published,
            String announcement) {
        List<NameInfo> aliases = new ArrayList<>();
        List<String> remarks = new ArrayList<>();
        StringBuilder line =
                new StringBuilder(
                        decision.equalsIgnoreCase("Observation")
                                ? "Placed under observation by Norges Bank"
                                : "Excluded by Norges Bank");
        if (!criterion.isEmpty()) {
            line.append("; criterion: ").append(criterion);
        }
        if (!category.isEmpty()) {
            line.append(" (").append(category).append(')');
        }
        if (published != null) {
            line.append("; published ").append(published);
        }
        remarks.add(line.toString());
        if (!note.isEmpty()) {
            Matcher former = FORMER.matcher(note);
            if (former.matches()) {
                aliases.add(
                        new NameInfo(
                                former.group(1).strip(),
                                null,
                                null,
                                null,
                                null,
                                NameType.FKA,
                                NameStrength.STRONG,
                                null));
            } else {
                remarks.add(note);
            }
        }
        SanctionedEntity entity =
                new SanctionedEntity(
                        id,
                        EntityType.ENTITY,
                        ListSource.NO_NBIM_EXCLUSIONS,
                        new NameInfo(
                                name,
                                null,
                                null,
                                null,
                                null,
                                NameType.PRIMARY,
                                NameStrength.STRONG,
                                null),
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
                                        PROGRAM, PROGRAM_NAME, ListSource.NO_NBIM_EXCLUSIONS)),
                        published == null
                                ? null
                                : published.atStartOfDay(ZoneOffset.UTC).toInstant(),
                        Instant.now(),
                        Set.of(RiskTopic.DEBARMENT),
                        List.of());
        if (announcement == null) {
            return entity;
        }
        return entity.withLinks(
                List.of(
                        new EntityLink(
                                announcement,
                                "Announcement of the decision",
                                LinkKind.LEGAL_ACT,
                                published)));
    }

    private static String absolute(String href) {
        if (href.startsWith("http://") || href.startsWith("https://")) {
            return href;
        }
        return SITE + (href.startsWith("/") ? href : "/" + href);
    }

    private static LocalDate date(String value) {
        try {
            return LocalDate.parse(value.strip(), DAY);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
