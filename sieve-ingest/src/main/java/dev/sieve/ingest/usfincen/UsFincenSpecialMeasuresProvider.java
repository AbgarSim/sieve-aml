package dev.sieve.ingest.usfincen;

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
 * Fetches FinCEN's special measures: the jurisdictions, financial institutions, classes of
 * transactions and other targets that the U.S. Financial Crimes Enforcement Network has found to be
 * of primary money laundering concern, and against which it has proposed or imposed special
 * measures restricting U.S. financial institutions' dealings with them.
 *
 * <p>The page holds one HTML table in alphabetical order: the target, then the dates of (and links
 * to) the finding, the notice of proposed rulemaking, the final rule and the rescission, followed
 * by a footnote row. Rows with a rescission date are left out; a "---" in that column means none.
 * Footnote asterisks are dropped from names; "(Includes X)" and "renamed X" become aliases, and a
 * closing bracketed short name such as "(CIBanco)" a weak alias. The finding, proposed and final
 * rule documents are kept as legal-act links. Ids are {@code us-fincen-sm-} plus a hash of the name
 * as listed. Records are typed as entities and tagged {@link RiskTopic#SANCTION}.
 *
 * @see <a
 *     href="https://www.fincen.gov/resources/statutes-and-regulations/special-measures/">FinCEN:
 *     Special Measures</a>
 */
public final class UsFincenSpecialMeasuresProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.fincen.gov/resources/statutes-and-regulations/special-measures/";
    private static final String SITE = "https://www.fincen.gov";
    private static final String PROGRAM = "US-FINCEN-SPECIAL-MEASURES";
    private static final String PROGRAM_NAME =
            "FinCEN special measures against targets of primary money laundering concern";
    private static final String[] STAGES = {"Finding", "Proposed rule", "Final rule"};
    private static final Pattern HREF =
            Pattern.compile("href=[\"']?([^\"'\\s>]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern US_DATE = Pattern.compile("\\b(\\d{1,2}/\\d{1,2}/\\d{4})\\b");
    private static final Pattern INCLUDES =
            Pattern.compile("\\(\\s*Includes\\s+([^)]+)\\)", Pattern.CASE_INSENSITIVE);
    private static final Pattern RENAMED =
            Pattern.compile(";\\s*renamed\\s+(.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern SHORT_NAME = Pattern.compile("\\s*\\(([^()]+)\\)$");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M/d/yyyy", Locale.US);

    /** Creates a provider that reads the FinCEN page. */
    public UsFincenSpecialMeasuresProvider() {
        super(ListSource.US_FINCEN_SPECIAL_MEASURES, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the page URL
     * @param httpClient the HTTP client to use
     */
    public UsFincenSpecialMeasuresProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.US_FINCEN_SPECIAL_MEASURES,
                uri,
                "text/html",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        String html = new String(body, StandardCharsets.UTF_8);
        for (List<List<String>> table : HtmlTables.tables(html)) {
            if (table.isEmpty() || !isMeasuresHeader(table.get(0))) {
                continue;
            }
            StableIds ids = new StableIds("us-fincen-sm-");
            List<SanctionedEntity> entities = new ArrayList<>();
            for (List<String> row : table.subList(1, table.size())) {
                if (row.size() < 5) {
                    continue;
                }
                String listed = HtmlTables.text(row.get(0));
                if (listed.isEmpty() || US_DATE.matcher(HtmlTables.text(row.get(4))).find()) {
                    continue;
                }
                entities.add(toEntity(ids.next(listed), listed, row));
            }
            if (entities.isEmpty()) {
                break;
            }
            return entities;
        }
        throw new ListIngestionException(
                "FinCEN special measures page has no measures table; the page changed",
                ListSource.US_FINCEN_SPECIAL_MEASURES);
    }

    private static boolean isMeasuresHeader(List<String> header) {
        if (header.size() < 5) {
            return false;
        }
        return HtmlTables.text(header.get(1)).startsWith("Finding")
                && HtmlTables.text(header.get(4)).startsWith("Rescinded");
    }

    private static SanctionedEntity toEntity(String id, String listed, List<String> row) {
        String name = listed.replace("*", "").strip();
        List<NameInfo> aliases = new ArrayList<>();
        Matcher renamed = RENAMED.matcher(name);
        if (renamed.find()) {
            aliases.add(alias(renamed.group(1).strip(), NameStrength.STRONG));
            name = name.substring(0, renamed.start()).strip();
        }
        Matcher includes = INCLUDES.matcher(name);
        if (includes.find()) {
            aliases.add(alias(includes.group(1).strip(), NameStrength.STRONG));
            name = (name.substring(0, includes.start()) + name.substring(includes.end())).strip();
        }
        Matcher shortName = SHORT_NAME.matcher(name);
        if (shortName.find()) {
            aliases.add(alias(shortName.group(1).strip(), NameStrength.WEAK));
            name = name.substring(0, shortName.start()).strip();
        }

        List<String> remarks = new ArrayList<>();
        List<EntityLink> links = new ArrayList<>();
        LocalDate earliest = null;
        for (int i = 0; i < STAGES.length; i++) {
            String cell = row.get(i + 1);
            String text = HtmlTables.text(cell).replace("*", "").strip();
            Matcher date = US_DATE.matcher(text);
            if (!date.find()) {
                continue;
            }
            remarks.add(STAGES[i] + ": " + text);
            LocalDate first = date(date.group(1));
            if (first != null && (earliest == null || first.isBefore(earliest))) {
                earliest = first;
            }
            Matcher href = HREF.matcher(cell);
            while (href.find()) {
                links.add(
                        new EntityLink(
                                absolute(href.group(1)), STAGES[i], LinkKind.LEGAL_ACT, first));
            }
        }
        return new SanctionedEntity(
                        id,
                        EntityType.ENTITY,
                        ListSource.US_FINCEN_SPECIAL_MEASURES,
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
                        remarks.isEmpty()
                                ? "FinCEN special measure"
                                : "FinCEN special measure; " + String.join("; ", remarks),
                        List.of(
                                new SanctionsProgram(
                                        PROGRAM,
                                        PROGRAM_NAME,
                                        ListSource.US_FINCEN_SPECIAL_MEASURES)),
                        earliest == null ? null : earliest.atStartOfDay(ZoneOffset.UTC).toInstant(),
                        Instant.now(),
                        Set.of(RiskTopic.SANCTION),
                        List.of())
                .withLinks(links);
    }

    private static NameInfo alias(String name, NameStrength strength) {
        return new NameInfo(name, null, null, null, null, NameType.AKA, strength, ScriptType.LATIN);
    }

    private static String absolute(String href) {
        if (href.startsWith("http://") || href.startsWith("https://")) {
            return href;
        }
        return SITE + (href.startsWith("/") ? href : "/" + href);
    }

    private static LocalDate date(String value) {
        try {
            return LocalDate.parse(value, DAY);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
