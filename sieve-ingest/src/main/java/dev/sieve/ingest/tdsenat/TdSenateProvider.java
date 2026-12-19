package dev.sieve.ingest.tdsenat;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Gender;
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
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the members of the Senate of Chad from the Senate's page of senators, as politically
 * exposed persons.
 *
 * <p>The page draws its map of senators from a block of comma-separated rows written into the page
 * itself ({@code const docx_senators_raw_data = `...`}): number, first name, name, sex, date of
 * birth ({@code dd/MM/yyyy}) and place of birth, then two telephone numbers. Only the first six
 * columns are read; the telephone numbers are not. A leading "Dr" is dropped from the name. The
 * rows carry only a running number, so ids are {@code td-sen-} plus a hash of the name and date of
 * birth. Tagged {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://senat.td/index.php/les-senateurs/">Sénat du Tchad, les sénateurs</a>
 */
public final class TdSenateProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://senat.td/index.php/les-senateurs/";
    private static final Pattern DATA =
            Pattern.compile("docx_senators_raw_data\\s*=\\s*`(.*?)`", Pattern.DOTALL);
    private static final Pattern TITLE =
            Pattern.compile("^(?:Dr\\.?\\s+)", Pattern.CASE_INSENSITIVE);
    private static final DateTimeFormatter DMY = DateTimeFormatter.ofPattern("dd/MM/uuuu");

    /** Creates a provider that reads the Senate's page of senators. */
    public TdSenateProvider() {
        super(ListSource.TD_SENATE, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the page of senators
     * @param httpClient the HTTP client to use
     */
    public TdSenateProvider(URI uri, HttpClient httpClient) {
        super(ListSource.TD_SENATE, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the senators' rows in the page.
     *
     * @param html the page
     * @return one entity per senator
     * @throws ListIngestionException if the page holds no senators' rows
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        Matcher data = DATA.matcher(html);
        if (!data.find()) {
            throw new ListIngestionException(
                    "Senate of Chad page has no senators' data; the page changed",
                    ListSource.TD_SENATE);
        }
        StableIds ids = new StableIds("td-sen-");
        List<SanctionedEntity> entities = new ArrayList<>();
        for (String line : data.group(1).split("\\R")) {
            String[] p = line.split(",", -1);
            if (p.length < 6) {
                continue;
            }
            String first = clean(TITLE.matcher(p[1].strip()).replaceAll(""));
            String last = clean(p[2]);
            if (first.isEmpty() && last.isEmpty()) {
                continue;
            }
            String full = (first + " " + last).strip();
            LocalDate born = date(p[4].strip());
            String place = clean(p[5]);
            SanctionedEntity entity =
                    new SanctionedEntity(
                            ids.next(full, born == null ? "" : born.toString()),
                            EntityType.INDIVIDUAL,
                            ListSource.TD_SENATE,
                            new NameInfo(
                                    full,
                                    first.isEmpty() ? null : first,
                                    last.isEmpty() ? null : last,
                                    null,
                                    null,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of("TD"),
                            List.of(),
                            born == null ? List.of() : List.of(born),
                            place.isEmpty() ? List.of() : List.of(place),
                            "Member of the Senate of Chad",
                            List.of(
                                    new SanctionsProgram(
                                            "TD-SENATE",
                                            "Member of the Senate of Chad",
                                            ListSource.TD_SENATE)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            String sex = p[3].strip();
            entities.add(
                    "M".equalsIgnoreCase(sex)
                            ? entity.withGender(Gender.MALE)
                            : "F".equalsIgnoreCase(sex)
                                    ? entity.withGender(Gender.FEMALE)
                                    : entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Senate of Chad page listed no senators; the page changed",
                    ListSource.TD_SENATE);
        }
        return entities;
    }

    private static LocalDate date(String s) {
        if (s.isEmpty()) {
            return null;
        }
        try {
            return LocalDate.parse(s, DMY);
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static String clean(String s) {
        return s.replaceAll("\\s+", " ").strip();
    }
}
