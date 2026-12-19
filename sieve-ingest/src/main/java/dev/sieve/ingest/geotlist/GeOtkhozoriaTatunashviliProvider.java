package dev.sieve.ingest.geotlist;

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
import dev.sieve.ingest.HtmlTables;
import dev.sieve.ingest.StableIds;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the Otkhozoria-Tatunashvili list: the people the Government of Georgia lists as accused
 * or convicted of murder, abduction, torture, inhuman treatment and grave bodily harm of Georgian
 * citizens in the occupied territories of Abkhazia and the Tskhinvali region, or of covering up
 * these crimes.
 *
 * <p>The list is the annex to Government Resolution No. 339 of 26 June 2018, published on the
 * Legislative Herald of Georgia (matsne.gov.ge). The resolution asks international organisations
 * and partner countries to impose visa, property and financial restrictions on the people listed.
 * The annex is one table, a row per person: number, name, demographic data, status, state of the
 * case, place of the crime, summary and note. Only the number, name, date of birth and status are
 * read; places, case summaries (which name the victims) and residences are not. Names stay in
 * Georgian script as published. "იგივე" ("also") introduces another name and a name in parentheses
 * is another given name; both become aliases. A patronymic with "ძე" (son of) or "ასული" (daughter
 * of) gives the gender. A full date of birth goes into the dates of birth; a year alone goes into
 * the remarks. Ids are {@code ge-otl-} plus a hash of the name. Records are tagged {@link
 * RiskTopic#CRIME}, and also {@link RiskTopic#WANTED} when the status says the person is wanted
 * ("ძებნილი").
 *
 * @see <a href="https://matsne.gov.ge/ka/document/view/4234552?publication=0">Government of Georgia
 *     Resolution No. 339 of 26 June 2018</a>
 */
public final class GeOtkhozoriaTatunashviliProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://matsne.gov.ge/ka/document/view/4234552?publication=0";
    private static final String PROGRAM = "GE-OTKHOZORIA-TATUNASHVILI";
    private static final Pattern ROW = Pattern.compile("<tr\\b[^>]*>(.*?)</tr>", Pattern.DOTALL);
    private static final Pattern CELL = Pattern.compile("<td\\b[^>]*>(.*?)</td>", Pattern.DOTALL);
    private static final Pattern NUMBER = Pattern.compile("^\\d{1,3}$");
    private static final Pattern FULL_DATE = Pattern.compile("^(\\d{2})\\.(\\d{2})\\.(\\d{4})");
    private static final Pattern YEAR = Pattern.compile("^(\\d{4})\\s*წ");
    private static final Pattern PAREN = Pattern.compile("\\s*\\(([^()]+)\\)\\s*");

    /** Creates a provider that reads the resolution on the Legislative Herald of Georgia. */
    public GeOtkhozoriaTatunashviliProvider() {
        super(ListSource.GE_OTKHOZORIA_TATUNASHVILI, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the resolution page
     * @param httpClient the HTTP client to use
     */
    public GeOtkhozoriaTatunashviliProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.GE_OTKHOZORIA_TATUNASHVILI,
                uri,
                "text/html",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        String html = new String(body, StandardCharsets.UTF_8);
        StableIds ids = new StableIds("ge-otl-");
        Instant now = Instant.now();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher row = ROW.matcher(html);
        while (row.find()) {
            List<String> cells = new ArrayList<>();
            Matcher cell = CELL.matcher(row.group(1));
            while (cell.find()) {
                cells.add(HtmlTables.text(cell.group(1)));
            }
            if (cells.size() < 4 || !NUMBER.matcher(cells.get(0)).matches()) {
                continue;
            }
            SanctionedEntity entity = toEntity(cells, ids, now);
            if (entity != null) {
                entities.add(entity);
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Otkhozoria-Tatunashvili list page holds no persons; the page changed",
                    ListSource.GE_OTKHOZORIA_TATUNASHVILI);
        }
        return entities;
    }

    private static SanctionedEntity toEntity(List<String> cells, StableIds ids, Instant now) {
        List<String> names = names(cells.get(1));
        if (names.isEmpty()) {
            return null;
        }
        String primary = names.get(0);
        List<NameInfo> aliases = new ArrayList<>();
        for (String alias : names.subList(1, names.size())) {
            aliases.add(name(alias, NameType.AKA));
        }
        String demographic = cells.get(2);
        List<LocalDate> dob = new ArrayList<>();
        List<String> remarks = new ArrayList<>();
        Matcher full = FULL_DATE.matcher(demographic);
        Matcher year = YEAR.matcher(demographic);
        if (full.find()) {
            LocalDate d = date(full.group(3), full.group(2), full.group(1));
            if (d != null) {
                dob.add(d);
            }
        } else if (year.find()) {
            remarks.add("Year of birth: " + year.group(1));
        }
        String status = cells.get(3).replace("-", "");
        if (!status.isBlank()) {
            remarks.add("Status: " + status);
        }
        remarks.add("Otkhozoria-Tatunashvili list, no. " + cells.get(0));
        Set<RiskTopic> topics = EnumSet.of(RiskTopic.CRIME);
        if (status.contains("ძებნილი")) {
            topics.add(RiskTopic.WANTED);
        }
        SanctionedEntity entity =
                new SanctionedEntity(
                        ids.next(primary),
                        EntityType.INDIVIDUAL,
                        ListSource.GE_OTKHOZORIA_TATUNASHVILI,
                        name(primary, NameType.PRIMARY),
                        aliases,
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        dob,
                        List.of(),
                        String.join("; ", remarks),
                        List.of(
                                new SanctionsProgram(
                                        PROGRAM,
                                        "Otkhozoria-Tatunashvili list (Government of Georgia"
                                                + " Resolution No. 339 of 26 June 2018)",
                                        ListSource.GE_OTKHOZORIA_TATUNASHVILI)),
                        null,
                        now,
                        Set.copyOf(topics),
                        List.of());
        if (primary.contains(" ასული ")) {
            return entity.withGender(Gender.FEMALE);
        }
        if (primary.contains(" ძე ")) {
            return entity.withGender(Gender.MALE);
        }
        return entity;
    }

    /**
     * Reads a person's name and other names from the name cell.
     *
     * @param cell the cell's text
     * @return the primary name first, then the aliases; empty when the cell holds no name
     */
    static List<String> names(String cell) {
        String s = cell.replaceAll("\\s+", " ").strip();
        List<String> out = new ArrayList<>();
        for (String part : s.split(" იგივე ")) {
            Matcher paren = PAREN.matcher(part);
            String plain = PAREN.matcher(part).replaceAll(" ").replaceAll("\\s+", " ").strip();
            if (plain.isEmpty()) {
                continue;
            }
            add(out, plain);
            while (paren.find()) {
                String[] tokens = plain.split(" ");
                String other = paren.group(1).strip();
                add(out, tokens.length > 1 ? other + " " + tokens[tokens.length - 1] : other);
            }
        }
        return out;
    }

    private static void add(List<String> names, String name) {
        if (!names.contains(name)) {
            names.add(name);
        }
    }

    private static NameInfo name(String full, NameType type) {
        String[] tokens = full.split(" ");
        String given = tokens.length > 1 ? tokens[0] : null;
        String family = tokens.length > 1 ? tokens[tokens.length - 1] : null;
        return new NameInfo(
                full, given, family, null, null, type, NameStrength.STRONG, ScriptType.OTHER);
    }

    private static LocalDate date(String year, String month, String day) {
        try {
            return LocalDate.of(
                    Integer.parseInt(year), Integer.parseInt(month), Integer.parseInt(day));
        } catch (DateTimeException e) {
            return null;
        }
    }
}
