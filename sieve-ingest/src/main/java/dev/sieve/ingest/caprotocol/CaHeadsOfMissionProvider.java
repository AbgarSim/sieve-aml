package dev.sieve.ingest.caprotocol;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.geo.CountryNormalizer;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.Relation;
import dev.sieve.core.model.RelationType;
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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the heads of the foreign diplomatic missions accredited to Canada, and their spouses,
 * from the Office of Protocol of Canada's page "Foreign Representatives in Canada: Heads of
 * mission" (Global Affairs Canada), as politically exposed persons and their relatives.
 *
 * <p>The page has one block per sending country or organisation with the country, the head of
 * mission's name as styled ("His Excellency Plamen Georgiev GEORGIEV", "Ms. Feda Musa Zaid
 * ABDELHADY"), the title ("Ambassador", "High Commissioner", "Chargé d'affaires, a.i."), the
 * mission and the city it sits in, and the spouse's name when there is one. Blocks with no head of
 * mission named are skipped. The salutation is kept as the name's title and gives the gender; the
 * family name is the part the page writes in capitals, and a name in brackets is kept as an alias.
 * The sending country becomes the nationality when it is a country. Spouses are separate records
 * tagged {@link RiskTopic#RCA} with a family {@link Relation} to the head of mission. The mission's
 * street address, telephone and e-mail are not read. The page has no record ids, so ids are {@code
 * ca-hom-} plus a hash of the country and the name. Tagged {@link RiskTopic#PEP}, so the public
 * site does not publish these records.
 *
 * @see <a href="https://w05.international.gc.ca/protocol-protocole/Heads-Chefs.aspx">Foreign
 *     Representatives in Canada: Heads of mission</a>
 */
public final class CaHeadsOfMissionProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://w05.international.gc.ca/protocol-protocole/Heads-Chefs.aspx";
    private static final CountryNormalizer COUNTRIES = CountryNormalizer.standard();
    private static final Pattern FIELD =
            Pattern.compile(
                    "<span id=\"ctl00_MainContent_ctl00_SearchResultItems_ctl(\\d+)_lbl(\\w+)\">"
                            + "(.*?)</span>",
                    Pattern.DOTALL);
    private static final Pattern SALUTATION =
            Pattern.compile(
                    "^(?:(His|Her)\\s+Excellency(?:\\s+The\\s+Most\\s+Reverend|\\s+Sir)?"
                            + "|(Mr|Mrs|Ms)\\.)\\s+");
    private static final Pattern BRACKETS = Pattern.compile("\\s*\\(([^)]+)\\)\\s*");
    private static final Pattern FAMILY = Pattern.compile("^[\\p{Lu}][\\p{Lu}'’.-]+$");

    /** Creates a provider that reads the Office of Protocol's page of heads of mission. */
    public CaHeadsOfMissionProvider() {
        super(ListSource.CA_FOREIGN_HEADS_OF_MISSION, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the page of heads of mission
     * @param httpClient the HTTP client to use
     */
    public CaHeadsOfMissionProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.CA_FOREIGN_HEADS_OF_MISSION,
                uri,
                "text/html",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the page of heads of mission.
     *
     * @param html the page
     * @return one entity per named head of mission, followed by the spouse when one is named
     * @throws ListIngestionException if the page names no heads of mission
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        Map<String, Map<String, String>> blocks = new LinkedHashMap<>();
        Matcher f = FIELD.matcher(html);
        while (f.find()) {
            blocks.computeIfAbsent(f.group(1), k -> new LinkedHashMap<>())
                    .put(f.group(2), HtmlTables.text(f.group(3)).strip());
        }
        StableIds ids = new StableIds("ca-hom-");
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Map<String, String> b : blocks.values()) {
            String listed = b.getOrDefault("Name", "");
            if (listed.isEmpty()) {
                continue;
            }
            String country = b.getOrDefault("CountryName", "");
            String title = b.getOrDefault("Title", "");
            String mission = b.getOrDefault("MissionTitle", "");
            String city = b.getOrDefault("City", "");
            int comma = city.indexOf(',');
            if (comma >= 0) {
                city = city.substring(0, comma).strip();
            }
            List<String> nationality = COUNTRIES.toIso2(country).map(List::of).orElse(List.of());
            StringBuilder role = new StringBuilder("Head of mission accredited to Canada");
            if (!country.isEmpty()) {
                role.append(" for ").append(country);
            }
            if (!title.isEmpty()) {
                role.append("; ").append(title);
            }
            if (!mission.isEmpty()) {
                role.append("; ").append(mission);
            }
            if (!city.isEmpty()) {
                role.append(" (").append(city).append(')');
            }
            role.append("; styled ").append(listed);
            String headId = ids.next(country, bare(listed));
            entities.add(
                    person(
                            headId,
                            listed,
                            nationality,
                            role.toString(),
                            new SanctionsProgram(
                                    "CA-HEADS-OF-MISSION",
                                    "Head of a foreign mission accredited to Canada",
                                    ListSource.CA_FOREIGN_HEADS_OF_MISSION),
                            RiskTopic.PEP));
            String spouse = b.getOrDefault("Spouse", "");
            if (!spouse.isEmpty()) {
                SanctionedEntity s =
                        person(
                                ids.next("spouse", country, bare(spouse)),
                                spouse,
                                List.of(),
                                "Spouse of "
                                        + listed
                                        + ", head of mission accredited to Canada"
                                        + (country.isEmpty() ? "" : " for " + country)
                                        + "; listed as "
                                        + spouse,
                                new SanctionsProgram(
                                        "CA-HEADS-OF-MISSION-SPOUSE",
                                        "Spouse of a head of a foreign mission accredited to"
                                                + " Canada",
                                        ListSource.CA_FOREIGN_HEADS_OF_MISSION),
                                RiskTopic.RCA);
                entities.add(
                        s.withRelations(
                                List.of(
                                        new Relation(
                                                RelationType.FAMILY,
                                                headId,
                                                "spouse",
                                                null,
                                                null,
                                                null))));
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Canada heads of mission page named no one; the page changed",
                    ListSource.CA_FOREIGN_HEADS_OF_MISSION);
        }
        return entities;
    }

    private static SanctionedEntity person(
            String id,
            String listed,
            List<String> nationality,
            String remarks,
            SanctionsProgram program,
            RiskTopic topic) {
        String rest = listed.replace("*", "").strip();
        String salutation = null;
        Gender gender = null;
        Matcher m = SALUTATION.matcher(rest);
        if (m.find()) {
            salutation = rest.substring(0, m.end()).strip();
            String g = m.group(1) != null ? m.group(1) : m.group(2);
            gender = g.equals("His") || g.equals("Mr") ? Gender.MALE : Gender.FEMALE;
            rest = rest.substring(m.end()).strip();
        }
        List<NameInfo> aliases = new ArrayList<>();
        Matcher bracket = BRACKETS.matcher(rest);
        if (bracket.find()) {
            aliases.add(name(bracket.group(1).strip(), null, null, null, NameType.AKA));
            rest = bracket.replaceAll(" ").strip();
        }
        String[] tokens = rest.split("\\s+");
        int family = -1;
        for (int i = 0; i < tokens.length; i++) {
            if (FAMILY.matcher(tokens[i]).matches()
                    && tokens[i].chars().filter(Character::isLetter).count() > 1) {
                family = i;
                break;
            }
        }
        String given = null;
        String surname = null;
        if (family > 0) {
            given = String.join(" ", List.of(tokens).subList(0, family));
            surname = String.join(" ", List.of(tokens).subList(family, tokens.length));
        }
        SanctionedEntity entity =
                new SanctionedEntity(
                        id,
                        EntityType.INDIVIDUAL,
                        ListSource.CA_FOREIGN_HEADS_OF_MISSION,
                        name(rest, given, surname, salutation, NameType.PRIMARY),
                        aliases,
                        List.of(),
                        List.of(),
                        nationality,
                        List.of(),
                        List.of(),
                        List.of(),
                        remarks,
                        List.of(program),
                        null,
                        Instant.now(),
                        Set.of(topic),
                        List.of());
        return gender == null ? entity : entity.withGender(gender);
    }

    private static String bare(String listed) {
        return SALUTATION.matcher(listed.replace("*", "").strip()).replaceFirst("");
    }

    private static NameInfo name(
            String full, String given, String family, String title, NameType type) {
        return new NameInfo(
                full, given, family, null, title, type, NameStrength.STRONG, ScriptType.LATIN);
    }
}
