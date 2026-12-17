package dev.sieve.ingest.nz;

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
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the terrorist entities New Zealand designates under the Terrorism Suppression Act 2002 to
 * implement UN Security Council resolution 1373, from the New Zealand Police page.
 *
 * <p>The page has three tables: current designations, revoked ones and expired ones. Only the first
 * is read; the header row and rows without a designation date are skipped. Its first column holds
 * the name in bold, then "Also known as ..." aliases or, for a person, a date of birth; the second
 * column starts with the date of designation. A name written "Family, Given" with a date of birth
 * is a person, everything else an organisation. Ids are {@code nz-tsa-} followed by a hash of the
 * name.
 *
 * @see <a
 *     href="https://www.police.govt.nz/advice/personal-community/counterterrorism/designated-entities">Designated
 *     terrorist entities</a>
 */
public final class NzDesignatedTerroristsProvider extends AbstractListProvider {

    /** The New Zealand Police page of UNSCR 1373 designations. */
    public static final String DEFAULT_URL =
            "https://www.police.govt.nz/advice/personal-community/counterterrorism/"
                    + "designated-entities/lists-associated-with-resolution-1373";

    private static final Pattern BOLD =
            Pattern.compile(
                    "<strong[^>]*>(.*?)</strong>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern DATE = Pattern.compile("(\\d{1,2} [A-Z][a-z]+ \\d{4})");
    private static final Pattern DOB = Pattern.compile("(?i)^DOB\\s+(\\d{1,2} [A-Za-z]+ \\d{4})");
    private static final Pattern ACRONYM = Pattern.compile("\\(([^()]+)\\)\\s*$");
    private static final DateTimeFormatter FORMAT =
            DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.ENGLISH);

    /** Creates a provider that reads the New Zealand Police page. */
    public NzDesignatedTerroristsProvider() {
        super(ListSource.NZ_DESIGNATED_TERRORISTS, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom source URI and HTTP client (for testing).
     *
     * @param sourceUri the URI to fetch the page from
     * @param httpClient the HTTP client to use for requests
     */
    public NzDesignatedTerroristsProvider(URI sourceUri, HttpClient httpClient) {
        super(
                ListSource.NZ_DESIGNATED_TERRORISTS,
                sourceUri,
                "text/html",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        List<List<List<String>>> tables =
                HtmlTables.tables(new String(responseBody, StandardCharsets.UTF_8));
        if (tables.isEmpty()) {
            throw new ListIngestionException(
                    "The NZ designations page has no table", ListSource.NZ_DESIGNATED_TERRORISTS);
        }
        List<SanctionedEntity> entities = new ArrayList<>();
        StableIds ids = new StableIds("nz-tsa-");
        Instant now = Instant.now();
        for (List<String> row : tables.get(0)) {
            if (row.size() < 2) {
                continue;
            }
            SanctionedEntity entity = toEntity(row, ids, now);
            if (entity != null) {
                entities.add(entity);
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "The NZ designations table is empty", ListSource.NZ_DESIGNATED_TERRORISTS);
        }
        return entities;
    }

    private static SanctionedEntity toEntity(List<String> row, StableIds ids, Instant now) {
        Matcher designated = DATE.matcher(HtmlTables.text(row.get(1)));
        LocalDate listed = designated.find() ? date(designated.group(1)) : null;
        Matcher bold = BOLD.matcher(row.get(0));
        if (listed == null || !bold.find()) {
            return null;
        }
        String name = HtmlTables.text(bold.group(1)).replaceAll("[.\\s]+$", "");
        if (name.isEmpty()) {
            return null;
        }
        List<String> lines = HtmlTables.lines(row.get(0).substring(bold.end()));
        LocalDate dob = null;
        Set<String> aliasNames = new LinkedHashSet<>();
        StringJoiner remarks = new StringJoiner("\n");
        for (String line : lines) {
            Matcher d = DOB.matcher(line);
            if (d.find()) {
                dob = date(d.group(1));
            } else {
                aliasNames.addAll(aliases(line, remarks));
            }
        }
        String primary = name;
        Matcher acronym = ACRONYM.matcher(name);
        if (acronym.find()) {
            primary = name.substring(0, acronym.start()).strip();
            aliasNames.add(acronym.group(1).strip());
        }
        aliasNames.remove(primary);

        boolean person = dob != null && primary.contains(",");
        String given = null;
        String family = null;
        if (person) {
            family = primary.substring(0, primary.indexOf(',')).strip();
            given = primary.substring(primary.indexOf(',') + 1).strip();
        }
        List<NameInfo> aliases = new ArrayList<>();
        for (String alias : aliasNames) {
            aliases.add(new NameInfo(alias, null, null, null, null, NameType.AKA, null, null));
        }
        return new SanctionedEntity(
                ids.next(primary),
                person ? EntityType.INDIVIDUAL : EntityType.ORGANIZATION,
                ListSource.NZ_DESIGNATED_TERRORISTS,
                new NameInfo(
                        primary,
                        given,
                        family,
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
                dob == null ? List.of() : List.of(dob),
                List.of(),
                remarks.length() == 0 ? null : remarks.toString(),
                List.of(
                        new SanctionsProgram(
                                "NZ TSA 2002",
                                "Designated terrorist entity under the Terrorism Suppression Act 2002"
                                        + " (UNSCR 1373)",
                                ListSource.NZ_DESIGNATED_TERRORISTS)),
                listed.atStartOfDay(ZoneOffset.UTC).toInstant(),
                now,
                Set.of(RiskTopic.SANCTION),
                List.of());
    }

    /**
     * Reads the aliases from a line such as "Also known as A, B or C." or "A; B; and, C". Text
     * before "also known as" that names a former designation is kept as a remark.
     *
     * @param line the line
     * @param remarks where to add text that is not an alias
     * @return the aliases in order
     */
    static List<String> aliases(String line, StringJoiner remarks) {
        String l = line.strip().replaceAll("\\.$", "");
        int aka = l.toLowerCase(Locale.ROOT).indexOf("also known as");
        if (aka < 0) {
            return List.of();
        }
        String before = l.substring(0, aka).replaceAll("[;,\\s]+$", "").strip();
        if (!before.isEmpty()) {
            remarks.add(before);
        }
        String list = l.substring(aka + "also known as".length()).strip();
        String[] parts;
        if (list.contains(";")) {
            parts = list.split(";");
        } else {
            parts = list.split(",\\s+|\\s+or\\s+(?=[^,]*$)|,?\\s+and\\s+(?=[^,]*$)");
        }
        List<String> out = new ArrayList<>();
        for (String part : parts) {
            String p = part.strip().replaceFirst("(?i)^(and,?|or)\\s+", "").strip();
            if (!p.isEmpty()) {
                out.add(p);
            }
        }
        return out;
    }

    static LocalDate date(String text) {
        try {
            return LocalDate.parse(text.strip(), FORMAT);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
