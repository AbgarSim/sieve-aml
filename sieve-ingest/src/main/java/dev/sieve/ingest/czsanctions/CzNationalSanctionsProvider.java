package dev.sieve.ingest.czsanctions;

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
import dev.sieve.core.model.ScriptType;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.CsvRows;
import dev.sieve.ingest.StableIds;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the Czech national sanctions list (vnitrostátní sankční seznam), which the Ministry of
 * Foreign Affairs keeps under Act No. 1/2023 Coll. on restrictive measures against certain serious
 * conduct in international relations.
 *
 * <p>The ministry publishes the list as open data: a CSV file attached to its open-data page, whose
 * file name carries the date of the last update, so the provider reads the page first and follows
 * the CSV link. Each row is one version of an entry, with its status: {@code platný} (in force),
 * {@code změněn} (amended, superseded by a later row) or {@code zrušen} (revoked). Only rows in
 * force are kept.
 *
 * <p>Surnames and given names come in several spellings and scripts separated by {@code /}: the
 * first of each (the Czech spelling) forms the primary name, and each other surname is combined
 * with the given names written in the same script as aliases. An entry with no given name is a
 * company or organisation, and its {@code /}-separated names are its primary name and aliases. The
 * description of the conduct, the government resolution that made the entry, the EU provision it
 * applies and the measures imposed go into the remarks, in Czech. Ids are {@code cz-nss-} plus a
 * hash of the primary name and date of birth. Records are tagged {@link RiskTopic#SANCTION}.
 *
 * @see <a href="https://mzv.gov.cz/jnp/cz/o_ministerstvu/otevrena_data/index_5.html">MZV:
 *     Vnitrostátní sankční seznam (otevřená data)</a>
 */
public final class CzNationalSanctionsProvider extends AbstractListProvider {

    private static final String DEFAULT_PAGE =
            "https://mzv.gov.cz/jnp/cz/o_ministerstvu/otevrena_data/index_5.html";

    private static final SanctionsProgram PROGRAM =
            new SanctionsProgram(
                    "CZ-1/2023",
                    "Czech national sanctions list (Act No. 1/2023 Coll.)",
                    ListSource.CZ_NATIONAL_SANCTIONS);

    private static final Pattern CSV_LINK = Pattern.compile("(?i)href=\"([^\"]+\\.csv)\"");
    private static final DateTimeFormatter DMY = DateTimeFormatter.ofPattern("d.M.yyyy");

    private static final String SURNAME = "příjmení";
    private static final String GIVEN = "jméno";
    private static final String STATUS = "stav zápisu";
    private static final String BORN = "datum narození";
    private static final String COUNTRY = "státní příslušnost";
    private static final String DATE = "datum zápisu";
    private static final String ACT = "právní předpis";
    private static final String PROVISION = "ustanovení předpisu";
    private static final String CONDUCT = "popis";
    private static final String MEASURES = "uplatňovaná omezující opatření";

    private final URI pageUri;

    /** Creates a provider that reads the ministry's open-data page. */
    public CzNationalSanctionsProvider() {
        super(ListSource.CZ_NATIONAL_SANCTIONS, URI.create(DEFAULT_PAGE), "*/*");
        this.pageUri = URI.create(DEFAULT_PAGE);
    }

    /**
     * Creates a provider with a custom page URI and HTTP client (for testing).
     *
     * @param pageUri the page that links the CSV file
     * @param httpClient the HTTP client to use
     */
    public CzNationalSanctionsProvider(URI pageUri, HttpClient httpClient) {
        super(ListSource.CZ_NATIONAL_SANCTIONS, pageUri, "*/*", httpClient, Duration.ofSeconds(60));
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
                                .header("User-Agent", "sieve-aml/1.0")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (page.statusCode() != 200) {
            throw new IOException(
                    "Czech national sanctions list page failed [status=" + page.statusCode() + "]");
        }
        String link = csvLink(new String(page.body(), StandardCharsets.UTF_8));
        if (link == null) {
            throw new IOException("Czech national sanctions list page no longer links a CSV file");
        }
        URI file = pageUri.resolve(link.replace(" ", "%20"));
        log.info("Czech national sanctions list file [uri={}]", file);
        return HttpRequest.newBuilder(file)
                .timeout(Duration.ofSeconds(60))
                .header("User-Agent", "sieve-aml/1.0")
                .header("Accept", "text/csv, */*")
                .GET()
                .build();
    }

    /** The first link to a CSV file on the open-data page, or {@code null}. */
    static String csvLink(String html) {
        Matcher m = CSV_LINK.matcher(html);
        return m.find() ? m.group(1) : null;
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        List<List<String>> rows = CsvRows.parse(new String(responseBody, StandardCharsets.UTF_8));
        Map<String, Integer> columns = rows.isEmpty() ? Map.of() : header(rows.get(0));
        if (!columns.containsKey(SURNAME) || !columns.containsKey(STATUS)) {
            throw new ListIngestionException(
                    "Czech national sanctions CSV has no surname / status header; the layout"
                            + " changed",
                    ListSource.CZ_NATIONAL_SANCTIONS);
        }
        StableIds ids = new StableIds("cz-nss-");
        Instant now = Instant.now();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (List<String> row : rows.subList(1, rows.size())) {
            String status = cell(row, columns, STATUS);
            if (status == null || !status.toLowerCase(Locale.ROOT).startsWith("platn")) {
                continue;
            }
            SanctionedEntity entity = toEntity(row, columns, ids, now);
            if (entity != null) {
                entities.add(entity);
            }
        }
        return entities;
    }

    private static SanctionedEntity toEntity(
            List<String> row, Map<String, Integer> columns, StableIds ids, Instant now) {
        List<String> surnames = variants(cell(row, columns, SURNAME));
        List<String> givens = variants(cell(row, columns, GIVEN));
        if (surnames.isEmpty()) {
            return null;
        }
        LocalDate born = date(cell(row, columns, BORN));
        boolean person = !givens.isEmpty() || born != null;
        String country = cell(row, columns, COUNTRY);

        NameInfo primary;
        Set<String> seen = new LinkedHashSet<>();
        List<NameInfo> aliases = new ArrayList<>();
        if (person && !givens.isEmpty()) {
            String given = givens.get(0);
            String family = surnames.get(0);
            String full = given + " " + family;
            seen.add(full.toLowerCase(Locale.ROOT));
            primary =
                    new NameInfo(
                            full,
                            given,
                            family,
                            null,
                            null,
                            NameType.PRIMARY,
                            NameStrength.STRONG,
                            script(full));
            for (String surname : surnames) {
                for (String g : givens) {
                    if (script(surname) != script(g)) {
                        continue;
                    }
                    String alias = g + " " + surname;
                    if (seen.add(alias.toLowerCase(Locale.ROOT))) {
                        aliases.add(
                                new NameInfo(
                                        alias,
                                        g,
                                        surname,
                                        null,
                                        null,
                                        NameType.AKA,
                                        NameStrength.STRONG,
                                        script(alias)));
                    }
                }
            }
        } else {
            String name = surnames.get(0);
            seen.add(name.toLowerCase(Locale.ROOT));
            primary =
                    new NameInfo(
                            name,
                            null,
                            null,
                            null,
                            null,
                            NameType.PRIMARY,
                            NameStrength.STRONG,
                            script(name));
            for (String other : surnames.subList(1, surnames.size())) {
                if (seen.add(other.toLowerCase(Locale.ROOT))) {
                    aliases.add(
                            new NameInfo(
                                    other,
                                    null,
                                    null,
                                    null,
                                    null,
                                    NameType.AKA,
                                    other.contains(" ") ? NameStrength.STRONG : NameStrength.WEAK,
                                    script(other)));
                }
            }
        }

        StringJoiner remarks = new StringJoiner("\n");
        add(remarks, "", cell(row, columns, CONDUCT));
        add(remarks, "Listing act: ", cell(row, columns, ACT));
        add(remarks, "EU provision: ", cell(row, columns, PROVISION));
        add(remarks, "Measures: ", cell(row, columns, MEASURES));

        LocalDate listed = date(cell(row, columns, DATE));
        return new SanctionedEntity(
                ids.next(primary.fullName(), born == null ? null : born.toString()),
                person ? EntityType.INDIVIDUAL : EntityType.ENTITY,
                ListSource.CZ_NATIONAL_SANCTIONS,
                primary,
                aliases,
                person || country == null
                        ? List.of()
                        : List.of(new Address(null, null, null, null, country, country)),
                List.of(),
                person && country != null ? List.of(country) : List.of(),
                List.of(),
                born == null ? List.of() : List.of(born),
                List.of(),
                remarks.length() == 0 ? null : remarks.toString(),
                List.of(PROGRAM),
                listed == null ? null : listed.atStartOfDay(ZoneOffset.UTC).toInstant(),
                now,
                Set.of(RiskTopic.SANCTION),
                List.of());
    }

    private static void add(StringJoiner joiner, String label, String value) {
        if (value != null) {
            joiner.add(label + value.replaceAll("\\s+", " "));
        }
    }

    /** Splits a cell of {@code /}-separated spellings into its distinct non-blank parts. */
    static List<String> variants(String cell) {
        List<String> parts = new ArrayList<>();
        if (cell == null) {
            return parts;
        }
        for (String part : cell.split("/")) {
            String value = part.replaceAll("\\s+", " ").strip();
            if (!value.isEmpty() && !parts.contains(value)) {
                parts.add(value);
            }
        }
        return parts;
    }

    /** The script of the first letter: Latin, Cyrillic, Arabic, or other (such as Georgian). */
    static ScriptType script(String text) {
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (!Character.isLetter(cp)) {
                continue;
            }
            Character.UnicodeScript script = Character.UnicodeScript.of(cp);
            return switch (script) {
                case LATIN -> ScriptType.LATIN;
                case CYRILLIC -> ScriptType.CYRILLIC;
                case ARABIC -> ScriptType.ARABIC;
                default -> ScriptType.OTHER;
            };
        }
        return ScriptType.OTHER;
    }

    private static Map<String, Integer> header(List<String> row) {
        Map<String, Integer> columns = new LinkedHashMap<>();
        String[] keys = {
            SURNAME, GIVEN, STATUS, BORN, COUNTRY, DATE, ACT, PROVISION, CONDUCT, MEASURES
        };
        for (int i = 0; i < row.size(); i++) {
            String name = row.get(i).replaceAll("\\s+", " ").strip().toLowerCase(Locale.ROOT);
            for (String key : keys) {
                if (name.startsWith(key) && !columns.containsKey(key)) {
                    columns.put(key, i);
                    break;
                }
            }
        }
        return columns;
    }

    private static String cell(List<String> row, Map<String, Integer> columns, String key) {
        Integer index = columns.get(key);
        return index == null ? null : CsvRows.field(row, index);
    }

    private static LocalDate date(String value) {
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(value.replace(" ", ""), DMY);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
