package dev.sieve.ingest.imdq;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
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
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the Isle of Man Financial Services Authority's list of disqualified directors and company
 * officers.
 *
 * <p>The Authority lists each person disqualified by order of the High Court or by an undertaking
 * under the Company Officers (Disqualification) Act 2009 (and unexpired disqualifications under the
 * earlier Companies Acts) as one expandable section of its enforcement page: name, date of birth,
 * means of disqualification, period, dates and the statutory provision. Each section becomes one
 * individual tagged {@link RiskTopic#DEBARMENT}, as for the UK register, with the date of birth
 * parsed, the start of the disqualification as the listing date and the terms in the remarks. The
 * address the page gives is not read. Ids are {@code im-dq-} plus a hash of the name and the date
 * of birth as written.
 *
 * @see <a href="https://www.iomfsa.im/enforcement/disqualified-directors/">Disqualified
 *     Directors</a>
 */
public final class ImDisqualifiedDirectorsProvider extends AbstractListProvider {

    /** The Authority's enforcement page. */
    public static final String DEFAULT_URL =
            "https://www.iomfsa.im/enforcement/disqualified-directors/";

    private static final SanctionsProgram PROGRAM =
            new SanctionsProgram(
                    "IM CODA 2009",
                    "Disqualified from acting as a company officer in the Isle of Man under the"
                            + " Company Officers (Disqualification) Act 2009",
                    ListSource.IM_DISQUALIFIED_DIRECTORS);

    private static final Pattern SECTION =
            Pattern.compile(
                    "(?is)<section class=\"accordion-item\" aria-label=\"([^\"]*)\">(.*?)</section>");
    private static final Pattern FIELD = Pattern.compile("^([A-Z][^:]{1,80}):\\s*(.*)$");
    private static final Pattern WORD_DATE =
            Pattern.compile("(\\d{1,2})\\s+([A-Za-z]{3,})\\.?\\s+(\\d{4})");
    private static final Pattern NUMERIC_DATE =
            Pattern.compile("(\\d{1,2})[/.](\\d{1,2})[/.](\\d{4})");
    private static final List<String> MONTHS =
            List.of(
                    "jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov",
                    "dec");

    /** Creates a provider that reads the Authority's page. */
    public ImDisqualifiedDirectorsProvider() {
        super(ListSource.IM_DISQUALIFIED_DIRECTORS, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom page URI and HTTP client (for testing).
     *
     * @param pageUri the enforcement page
     * @param httpClient the HTTP client to use for requests
     */
    public ImDisqualifiedDirectorsProvider(URI pageUri, HttpClient httpClient) {
        super(
                ListSource.IM_DISQUALIFIED_DIRECTORS,
                pageUri,
                "text/html",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        String html = new String(responseBody, StandardCharsets.UTF_8);
        Instant now = Instant.now();
        StableIds ids = new StableIds("im-dq-");
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher section = SECTION.matcher(html);
        while (section.find()) {
            SanctionedEntity entity =
                    entity(HtmlTables.text(section.group(1)), section.group(2), ids, now);
            if (entity != null) {
                entities.add(entity);
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "No disqualified directors found on the Isle of Man FSA page; the page layout"
                            + " may have changed",
                    ListSource.IM_DISQUALIFIED_DIRECTORS);
        }
        return entities;
    }

    private static SanctionedEntity entity(String label, String body, StableIds ids, Instant now) {
        Map<String, String> fields = new LinkedHashMap<>();
        for (String line : HtmlTables.lines(body)) {
            Matcher field = FIELD.matcher(line);
            if (field.matches()) {
                String key = field.group(1).strip().toLowerCase(Locale.ROOT);
                fields.putIfAbsent(key, field.group(2).strip());
            }
        }
        String name = fields.getOrDefault("name", "");
        if (name.isEmpty()) {
            name = label;
        }
        if (name.isEmpty()) {
            return null;
        }
        String birth = fields.getOrDefault("date of birth", "");
        LocalDate dob = date(birth);
        String dates = fields.getOrDefault("dates of disqualification", "");
        LocalDate since = date(dates);

        StringJoiner remarks = new StringJoiner("; ");
        add(remarks, "Means", fields.get("means of disqualification"));
        add(remarks, "Period", fields.get("period of disqualification"));
        add(remarks, "Dates", dates);
        add(
                remarks,
                "Particulars",
                fields.get("particulars of disqualification order or undertaking"));
        String notes = fields.get("notes");
        add(remarks, "Notes", notes != null ? notes : fields.get("notes (if any)"));

        return new SanctionedEntity(
                ids.next(name, birth),
                EntityType.INDIVIDUAL,
                ListSource.IM_DISQUALIFIED_DIRECTORS,
                new NameInfo(
                        name, null, null, null, null, NameType.PRIMARY, NameStrength.STRONG, null),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                dob == null ? List.of() : List.of(dob),
                List.of(),
                remarks.length() == 0 ? null : remarks.toString(),
                List.of(PROGRAM),
                since == null ? null : since.atStartOfDay(ZoneOffset.UTC).toInstant(),
                now,
                Set.of(RiskTopic.DEBARMENT),
                List.of());
    }

    private static void add(StringJoiner remarks, String label, String value) {
        if (value != null && !value.isBlank()) {
            remarks.add(label + ": " + value.strip());
        }
    }

    /**
     * Reads the first date in a text, written "11 August 1966", "13 Sep 1951" or "11/01/1961".
     *
     * @param text the text
     * @return the date, or {@code null} if there is none
     */
    static LocalDate date(String text) {
        if (text == null) {
            return null;
        }
        Matcher word = WORD_DATE.matcher(text);
        Matcher numeric = NUMERIC_DATE.matcher(text);
        boolean hasWord = word.find();
        boolean hasNumeric = numeric.find();
        try {
            if (hasWord && (!hasNumeric || word.start() < numeric.start())) {
                int month =
                        MONTHS.indexOf(word.group(2).substring(0, 3).toLowerCase(Locale.ROOT)) + 1;
                if (month > 0) {
                    return LocalDate.of(
                            Integer.parseInt(word.group(3)),
                            month,
                            Integer.parseInt(word.group(1)));
                }
            }
            if (hasNumeric) {
                return LocalDate.of(
                        Integer.parseInt(numeric.group(3)),
                        Integer.parseInt(numeric.group(2)),
                        Integer.parseInt(numeric.group(1)));
            }
        } catch (DateTimeException e) {
            return null;
        }
        return null;
    }
}
