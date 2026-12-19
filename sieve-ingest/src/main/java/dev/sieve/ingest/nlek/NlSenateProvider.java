package dev.sieve.ingest.nlek;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityImage;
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
import dev.sieve.ingest.HtmlTables;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the members of the Dutch Senate (Eerste Kamer der Staten-Generaal) from the Senate's page
 * of all members, as politically exposed persons.
 *
 * <p>The page lists the 75 senators with photo, name (initials, family name and academic titles),
 * parliamentary group and date of birth. The provider drops the titles from the name and does not
 * keep the place of residence the page also shows. Ids are {@code nl-ek-} plus the key of the
 * senator's page on the Senate's site. Tagged {@link RiskTopic#PEP}, so the public site does not
 * publish these records.
 *
 * @see <a href="https://www.eerstekamer.nl/alle_leden">Eerste Kamer der Staten-Generaal</a>
 */
public final class NlSenateProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.eerstekamer.nl/alle_leden";
    private static final String SITE = "https://www.eerstekamer.nl";
    private static final DateTimeFormatter DMY = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private static final Pattern CARD =
            Pattern.compile(
                    "<li class=\"persoon[^\"]*\">\\s*<a href=\"/persoon/([a-z0-9_]+)\">(.*?)</li>",
                    Pattern.DOTALL);
    private static final Pattern NAME = Pattern.compile("<div class=\"naam\">([^<]*)</div>");
    private static final Pattern GROUP =
            Pattern.compile("<div class=\"naam\">[^<]*</div></div><div>([^<]*)</div>");
    private static final Pattern BORN = Pattern.compile("Geboortedatum:\\s*([0-9-]+)");
    private static final Pattern PHOTO =
            Pattern.compile("<img src=\"(/[^\"]+)\"[^>]*class=\"pasfoto\"");
    private static final Pattern INITIALS = Pattern.compile("(?:[A-Z][a-z]?\\.)+");
    private static final Set<String> TITLES = Set.of("ir.", "dr.", "mr.", "ds.", "em.");
    private static final Set<String> DEGREES =
            Set.of("MA", "MSc", "MBA", "LLM", "LL.M.", "MMC", "MDR", "BSc", "BA", "PhD");

    /** Creates a provider that reads the Senate's page of all members. */
    public NlSenateProvider() {
        super(ListSource.NL_SENATE, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the page of all members
     * @param httpClient the HTTP client to use
     */
    public NlSenateProvider(URI uri, HttpClient httpClient) {
        super(ListSource.NL_SENATE, uri, "text/html", httpClient, Duration.ofSeconds(90));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the page of all members.
     *
     * @param html the page
     * @return one entity per senator
     */
    static List<SanctionedEntity> parse(String html) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher card = CARD.matcher(html);
        while (card.find()) {
            String key = card.group(1);
            String block = card.group(2);
            Matcher name = NAME.matcher(block);
            if (!name.find() || !seen.add(key)) {
                continue;
            }
            NameInfo info = name(HtmlTables.text(name.group(1)));
            if (info == null) {
                continue;
            }
            StringBuilder role = new StringBuilder("Member of the Senate of the Netherlands");
            Matcher group = GROUP.matcher(block);
            if (group.find() && !HtmlTables.text(group.group(1)).isEmpty()) {
                role.append("; group: ").append(HtmlTables.text(group.group(1)));
            }
            Matcher born = BORN.matcher(block);
            LocalDate dob = born.find() ? date(born.group(1)) : null;
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "nl-ek-" + key,
                            EntityType.INDIVIDUAL,
                            ListSource.NL_SENATE,
                            info,
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of("NL"),
                            List.of(),
                            dob == null ? List.of() : List.of(dob),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "NL-SENATE",
                                            "Member of the Senate of the Netherlands",
                                            ListSource.NL_SENATE)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            Matcher photo = PHOTO.matcher(block);
            if (photo.find()) {
                entity =
                        entity.withImages(
                                List.of(
                                        new EntityImage(
                                                SITE + photo.group(1).replace("&#38;", "&"),
                                                null,
                                                SITE + "/persoon/" + key,
                                                "Eerste Kamer der Staten-Generaal",
                                                null)));
            }
            entities.add(entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Senate members page had no members; the page changed", ListSource.NL_SENATE);
        }
        return entities;
    }

    /**
     * "prof. dr. E.B. van Apeldoorn" or "R. van Aelst-den Uijl MA": titles before the initials and
     * degrees after the family name are dropped.
     *
     * @param shown the name as the page shows it
     * @return the name, or {@code null} when it is blank
     */
    static NameInfo name(String shown) {
        List<String> words = new ArrayList<>(Arrays.asList(shown.split(" ")));
        int start = 0;
        while (start < words.size() && !initials(words.get(start))) {
            start++;
        }
        if (start == words.size()) {
            start = 0;
        }
        int end = words.size();
        while (end > start + 1 && DEGREES.contains(words.get(end - 1))) {
            end--;
        }
        List<String> core = words.subList(start, end);
        if (core.isEmpty()) {
            return null;
        }
        boolean initials = initials(core.get(0)) && core.size() > 1;
        String family = initials ? String.join(" ", core.subList(1, core.size())) : null;
        return new NameInfo(
                String.join(" ", core),
                initials ? core.get(0) : null,
                family,
                null,
                null,
                NameType.PRIMARY,
                NameStrength.STRONG,
                ScriptType.LATIN);
    }

    private static boolean initials(String word) {
        return INITIALS.matcher(word).matches() && !TITLES.contains(word.toLowerCase(Locale.ROOT));
    }

    private static LocalDate date(String s) {
        try {
            return LocalDate.parse(s.strip(), DMY);
        } catch (DateTimeException e) {
            return null;
        }
    }
}
