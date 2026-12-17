package dev.sieve.ingest.ukdq;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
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
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the UK register of disqualified company directors from Companies House.
 *
 * <p>A court or the Insolvency Service can disqualify a person from being a director of, or taking
 * part in running, a UK company for up to 15 years under the Company Directors Disqualification Act
 * 1986. Companies House shows every disqualification in force on its public register,
 * alphabetically, 50 names a page, with the date of birth and post town. The provider reads every
 * page for every letter (about 250 pages, one at a time) and needs no API key.
 *
 * <p>Each row becomes one entity with id {@code uk-dq-} followed by the Companies House officer id
 * from the row's link. Natural persons are individuals, corporate officers are companies. Every
 * entry is tagged {@link RiskTopic#DEBARMENT}.
 *
 * @see <a
 *     href="https://find-and-update.company-information.service.gov.uk/register-of-disqualifications/A">Register
 *     of disqualifications</a>
 */
public final class UkDisqualifiedDirectorsProvider extends AbstractListProvider {

    /** The register; a letter is appended. */
    public static final String DEFAULT_URL =
            "https://find-and-update.company-information.service.gov.uk/register-of-disqualifications/";

    private static final SanctionsProgram PROGRAM =
            new SanctionsProgram(
                    "UK CDDA 1986",
                    "Disqualified from acting as a company director under the Company Directors"
                            + " Disqualification Act 1986",
                    ListSource.UK_DISQUALIFIED_DIRECTORS);

    private static final Pattern PAGE_COUNT =
            Pattern.compile("page\\s+\\d+\\s+of\\s+(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern ROW = Pattern.compile("(?is)<tr\\b[^>]*>(.*?)</tr>");
    private static final Pattern LINK =
            Pattern.compile(
                    "(?is)<a[^>]*href=\"/disqualified-officers/(natural|corporate)/([^\"/?#]+)\"[^>]*>(.*?)</a>");
    private static final Pattern CELL = Pattern.compile("(?is)<td\\b[^>]*>(.*?)</td>");
    private static final DateTimeFormatter DOB =
            DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.UK);
    private static final int MAX_PAGES_PER_LETTER = 200;

    private final Duration pause;
    private volatile List<String> laterPages = List.of();

    /** Creates a provider that reads the Companies House register. */
    public UkDisqualifiedDirectorsProvider() {
        super(ListSource.UK_DISQUALIFIED_DIRECTORS, URI.create(DEFAULT_URL), "text/html");
        this.pause = Duration.ofMillis(150);
    }

    /**
     * Creates a provider with a custom register URI and HTTP client (for testing).
     *
     * @param registerUri the register path, to which a letter is appended
     * @param httpClient the HTTP client to use for requests
     */
    public UkDisqualifiedDirectorsProvider(URI registerUri, HttpClient httpClient) {
        super(
                ListSource.UK_DISQUALIFIED_DIRECTORS,
                registerUri,
                "text/html",
                httpClient,
                Duration.ofSeconds(60));
        this.pause = Duration.ZERO;
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        List<String> pages = new ArrayList<>();
        for (char letter = 'A'; letter <= 'Z'; letter++) {
            int count = 1;
            for (int page = 1; page <= count; page++) {
                if (letter == 'A' && page == 1) {
                    // The provider's own request reads this page; only its page count is needed.
                    count = pageCount(get(client, pageUri('A', 1)));
                    continue;
                }
                String html = get(client, pageUri(letter, page));
                if (page == 1) {
                    count = pageCount(html);
                }
                pages.add(html);
            }
        }
        laterPages = pages;
        return builder.uri(pageUri('A', 1)).GET().build();
    }

    private URI pageUri(char letter, int page) {
        return URI.create(sourceUri() + String.valueOf(letter) + "?page=" + page);
    }

    private String get(HttpClient client, URI uri) throws IOException, InterruptedException {
        IOException last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            if (!pause.isZero()) {
                Thread.sleep(pause.toMillis() * (attempt * 10L + 1));
            }
            HttpResponse<byte[]> response =
                    client.send(
                            HttpRequest.newBuilder(uri)
                                    .timeout(Duration.ofSeconds(60))
                                    .header("Accept", "text/html")
                                    .header("User-Agent", "sieve-aml/1.0")
                                    .GET()
                                    .build(),
                            HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() == 200) {
                return new String(response.body(), StandardCharsets.UTF_8);
            }
            last = new IOException("Register page " + uri + " answered " + response.statusCode());
            if (response.statusCode() != 429 && response.statusCode() < 500) {
                break;
            }
        }
        throw last;
    }

    /**
     * Reads how many pages a letter has.
     *
     * @param html a register page
     * @return the page count, at least 1
     */
    static int pageCount(String html) {
        Matcher m = PAGE_COUNT.matcher(html);
        if (!m.find()) {
            return 1;
        }
        return Math.max(1, Math.min(MAX_PAGES_PER_LETTER, Integer.parseInt(m.group(1))));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        List<String> pages = new ArrayList<>();
        pages.add(new String(responseBody, StandardCharsets.UTF_8));
        pages.addAll(laterPages);
        List<SanctionedEntity> entities = parse(pages);
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "No disqualified directors found on the register pages",
                    ListSource.UK_DISQUALIFIED_DIRECTORS);
        }
        return entities;
    }

    /**
     * Reads register pages.
     *
     * @param pages the HTML pages
     * @return one entity per disqualified officer, each once
     */
    static List<SanctionedEntity> parse(List<String> pages) {
        Instant now = Instant.now();
        Set<String> seen = new HashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (String html : pages) {
            Matcher row = ROW.matcher(html);
            while (row.find()) {
                Matcher link = LINK.matcher(row.group(1));
                if (!link.find() || !seen.add(link.group(2))) {
                    continue;
                }
                List<String> cells = new ArrayList<>();
                Matcher cell = CELL.matcher(row.group(1));
                while (cell.find()) {
                    cells.add(HtmlTables.text(cell.group(1)).strip());
                }
                String name = HtmlTables.text(link.group(3)).strip();
                if (name.isEmpty()) {
                    continue;
                }
                boolean person = link.group(1).equalsIgnoreCase("natural");
                LocalDate dob = cells.size() > 1 ? date(cells.get(1)) : null;
                String town = cells.size() > 2 ? cells.get(2) : "";
                entities.add(entity(link.group(2), name, person, dob, town, now));
            }
        }
        return entities;
    }

    private static SanctionedEntity entity(
            String officerId,
            String name,
            boolean person,
            LocalDate dob,
            String town,
            Instant now) {
        NameInfo primary;
        if (person) {
            // Names are written "Given Names SURNAME": the trailing all-capitals words are the
            // surname.
            String[] words = name.split("\\s+");
            int split = words.length;
            while (split > 1 && isUpper(words[split - 1])) {
                split--;
            }
            String given = split == 0 ? null : String.join(" ", List.of(words).subList(0, split));
            String family = String.join(" ", List.of(words).subList(split, words.length));
            primary =
                    new NameInfo(
                            name,
                            given == null || given.isEmpty() ? null : given,
                            family.isEmpty() ? null : family,
                            null,
                            null,
                            NameType.PRIMARY,
                            NameStrength.STRONG,
                            null);
        } else {
            primary =
                    new NameInfo(
                            name,
                            null,
                            null,
                            null,
                            null,
                            NameType.PRIMARY,
                            NameStrength.STRONG,
                            null);
        }
        List<Address> addresses =
                town.isBlank() || town.equalsIgnoreCase("Not Available")
                        ? List.of()
                        : List.of(new Address(null, town, null, null, null, town));
        return new SanctionedEntity(
                "uk-dq-" + officerId,
                person ? EntityType.INDIVIDUAL : EntityType.COMPANY,
                ListSource.UK_DISQUALIFIED_DIRECTORS,
                primary,
                List.of(),
                addresses,
                List.of(),
                List.of(),
                List.of(),
                dob == null ? List.of() : List.of(dob),
                List.of(),
                "Disqualified from acting as a director of a UK company (Companies House register"
                        + " of disqualifications)",
                List.of(PROGRAM),
                null,
                now,
                Set.of(RiskTopic.DEBARMENT),
                List.of());
    }

    private static boolean isUpper(String word) {
        boolean letter = false;
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            if (Character.isLetter(c)) {
                letter = true;
                if (Character.isLowerCase(c)) {
                    return false;
                }
            }
        }
        return letter;
    }

    static LocalDate date(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(text.strip(), DOB);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
