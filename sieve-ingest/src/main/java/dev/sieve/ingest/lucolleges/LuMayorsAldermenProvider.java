package dev.sieve.ingest.lucolleges;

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
import dev.sieve.ingest.CsvRows;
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
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoField;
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
 * Fetches the mayors (bourgmestres) and aldermen (échevins) of Luxembourg's communes since the 2023
 * communal elections, from the Ministry of Home Affairs' dataset on data.public.lu, as politically
 * exposed persons.
 *
 * <p>The dataset page links the CSV file under a path that carries its upload time, so the page is
 * read first and the first CSV link on it is downloaded. The file has one row per mandate: commune
 * code and name, mandate ("Bourgmestre" or "Échevin"), family name, given name, sex, and the start
 * and end dates of the mandate (such as {@code 04-Jul-23}); the end date is empty while the mandate
 * runs. The file is written in Windows-1252, read as UTF-8 when it is valid UTF-8. A person who
 * held several mandates in the same commune is one record, with every mandate in the remarks; ids
 * are {@code lu-col-} plus a hash of the commune code and the name. Tagged {@link RiskTopic#PEP},
 * so the public site does not publish these records.
 *
 * @see <a
 *     href="https://data.public.lu/en/datasets/college-des-bourgmestre-et-echevins-depuis-les-elections-communales-2023/">data.public.lu:
 *     Collège des bourgmestre et échevins depuis les élections communales 2023</a>
 */
public final class LuMayorsAldermenProvider extends AbstractListProvider {

    private static final String DEFAULT_PAGE =
            "https://data.public.lu/en/datasets/college-des-bourgmestre-et-echevins-depuis-les-elections-communales-2023/";
    private static final Pattern CSV_LINK =
            Pattern.compile(
                    "(https://download\\.data\\.public\\.lu/resources/"
                            + "college-des-bourgmestre-et-echevins[^\"'\\s<>]*\\.csv)",
                    Pattern.CASE_INSENSITIVE);
    private static final DateTimeFormatter DATE =
            new DateTimeFormatterBuilder()
                    .parseCaseInsensitive()
                    .appendPattern("dd-MMM-")
                    .appendValueReduced(ChronoField.YEAR, 2, 2, 2000)
                    .toFormatter(Locale.ENGLISH);

    private final URI pageUri;

    /** Creates a provider that reads the dataset page and the CSV file it links. */
    public LuMayorsAldermenProvider() {
        super(ListSource.LU_MAYORS_ALDERMEN, URI.create(DEFAULT_PAGE), "*/*");
        this.pageUri = URI.create(DEFAULT_PAGE);
    }

    /**
     * Creates a provider with a custom page URI and HTTP client (for testing).
     *
     * @param pageUri the dataset page that links the CSV file
     * @param httpClient the HTTP client to use
     */
    public LuMayorsAldermenProvider(URI pageUri, HttpClient httpClient) {
        super(ListSource.LU_MAYORS_ALDERMEN, pageUri, "*/*", httpClient, Duration.ofSeconds(60));
        this.pageUri = pageUri;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        HttpResponse<byte[]> page =
                client.send(
                        HttpRequest.newBuilder(pageUri)
                                .timeout(Duration.ofSeconds(60))
                                .header("User-Agent", "sieve-aml/1.0")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (page.statusCode() != 200) {
            throw new IOException(
                    "Luxembourg communal colleges dataset page failed [status="
                            + page.statusCode()
                            + "]");
        }
        String link = csvLink(new String(page.body(), StandardCharsets.UTF_8));
        if (link == null) {
            throw new IOException("Luxembourg communal colleges dataset page links no CSV file");
        }
        URI file = URI.create(link);
        log.info("Luxembourg communal colleges file [uri={}]", file);
        return HttpRequest.newBuilder(file)
                .timeout(Duration.ofSeconds(60))
                .header("User-Agent", "sieve-aml/1.0")
                .header("Accept", "*/*")
                .GET()
                .build();
    }

    /**
     * Returns the first CSV file link on the dataset page.
     *
     * @param html the dataset page
     * @return the link, or {@code null} when the page has none
     */
    static String csvLink(String html) {
        Matcher m = CSV_LINK.matcher(html);
        return m.find() ? m.group(1) : null;
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(decode(body));
    }

    /** Reads the bytes as UTF-8 when they are valid UTF-8, otherwise as Windows-1252. */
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

    /**
     * Builds the entities from the CSV text.
     *
     * @param text the file's text
     * @return one entity per person and commune
     * @throws ListIngestionException if the header is missing or the file has no rows
     */
    static List<SanctionedEntity> parse(String text) throws ListIngestionException {
        List<List<String>> rows = CsvRows.parse(text);
        if (rows.isEmpty()) {
            throw new ListIngestionException(
                    "Luxembourg communal colleges file is empty", ListSource.LU_MAYORS_ALDERMEN);
        }
        Map<String, Integer> col = new HashMap<>();
        List<String> header = rows.get(0);
        for (int i = 0; i < header.size(); i++) {
            col.put(header.get(i).strip().toUpperCase(Locale.ROOT), i);
        }
        for (String required :
                List.of("COM_CODE", "COM_LABEL", "MAN_LABEL", "ELU_LAST_NAME", "ELU_FIRST_NAME")) {
            if (!col.containsKey(required)) {
                throw new ListIngestionException(
                        "Luxembourg communal colleges file has no " + required + " column",
                        ListSource.LU_MAYORS_ALDERMEN);
            }
        }
        Map<String, Person> people = new LinkedHashMap<>();
        for (List<String> row : rows.subList(1, rows.size())) {
            String code = CsvRows.field(row, col.get("COM_CODE"));
            String family = CsvRows.field(row, col.get("ELU_LAST_NAME"));
            String given = CsvRows.field(row, col.get("ELU_FIRST_NAME"));
            if (code == null || family == null) {
                continue;
            }
            String key = code + "|" + family + "|" + (given == null ? "" : given);
            Person p =
                    people.computeIfAbsent(
                            key,
                            k ->
                                    new Person(
                                            code,
                                            CsvRows.field(row, col.get("COM_LABEL")),
                                            family,
                                            given,
                                            CsvRows.field(row, col.getOrDefault("ELU_SEX", -1)),
                                            new ArrayList<>()));
            p.mandates()
                    .add(
                            new Mandate(
                                    CsvRows.field(row, col.get("MAN_LABEL")),
                                    date(
                                            CsvRows.field(
                                                    row, col.getOrDefault("COAC_START_DATE", -1))),
                                    date(
                                            CsvRows.field(
                                                    row, col.getOrDefault("COAC_END_DATE", -1)))));
        }
        if (people.isEmpty()) {
            throw new ListIngestionException(
                    "Luxembourg communal colleges file has no mandates; the file changed",
                    ListSource.LU_MAYORS_ALDERMEN);
        }
        StableIds ids = new StableIds("lu-col-");
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Person p : people.values()) {
            entities.add(toEntity(p, ids));
        }
        return entities;
    }

    private record Mandate(String label, LocalDate start, LocalDate end) {}

    private record Person(
            String code,
            String commune,
            String family,
            String given,
            String sex,
            List<Mandate> mandates) {}

    private static SanctionedEntity toEntity(Person p, StableIds ids) {
        String place = p.commune() == null ? p.code() : p.commune();
        List<String> held = new ArrayList<>();
        for (Mandate m : p.mandates()) {
            StringBuilder s = new StringBuilder(office(m.label())).append(" of ").append(place);
            if (m.start() != null && m.end() == null) {
                s.append(" since ").append(m.start());
            } else if (m.start() != null) {
                s.append(" from ").append(m.start()).append(" to ").append(m.end());
            } else if (m.end() != null) {
                s.append(" until ").append(m.end());
            }
            held.add(s.toString());
        }
        String full = p.given() == null ? p.family() : p.given() + " " + p.family();
        SanctionedEntity entity =
                new SanctionedEntity(
                        ids.next(p.code(), p.family(), p.given()),
                        EntityType.INDIVIDUAL,
                        ListSource.LU_MAYORS_ALDERMEN,
                        new NameInfo(
                                full,
                                p.given(),
                                p.family(),
                                null,
                                null,
                                NameType.PRIMARY,
                                NameStrength.STRONG,
                                ScriptType.LATIN),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        "Member of the communal college of "
                                + place
                                + " (Luxembourg): "
                                + String.join("; ", held),
                        List.of(
                                new SanctionsProgram(
                                        "LU-COMMUNAL-COLLEGE",
                                        "Mayor or alderman of a Luxembourg commune",
                                        ListSource.LU_MAYORS_ALDERMEN)),
                        null,
                        Instant.now(),
                        Set.of(RiskTopic.PEP),
                        List.of());
        if ("F".equalsIgnoreCase(p.sex())) {
            entity = entity.withGender(Gender.FEMALE);
        } else if ("M".equalsIgnoreCase(p.sex())) {
            entity = entity.withGender(Gender.MALE);
        }
        return entity;
    }

    private static String office(String label) {
        if (label == null) {
            return "Member of the communal college";
        }
        String l = label.toLowerCase(Locale.ROOT);
        if (l.startsWith("bourgmestre")) {
            return "Mayor (bourgmestre)";
        }
        if (l.startsWith("échevin") || l.startsWith("echevin")) {
            return "Alderman (échevin)";
        }
        return label;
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
