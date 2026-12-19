package dev.sieve.ingest.tmmejlis;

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
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the deputies of Turkmenistan's parliament, the Mejlis, from the Mejlis's list of the
 * current convocation, as politically exposed persons.
 *
 * <p>The list ({@code /convocation}) is one server-rendered page grouping the deputies by region
 * (welaýat or city), each with a link to the deputy's page, the name and the electoral district
 * (saýlaw okrugy). The page writes some names family name first and others given name first, so the
 * name is kept as written and not split. Gender comes from a patronymic ending in "-wiç" or "-wna"
 * ("ogly" or "gyzy" as a separate word) and is left unset when there is none. Ids are {@code
 * tm-mejlis-} plus the deputy's page id. Tagged {@link RiskTopic#PEP}, so the public site does not
 * publish these records.
 *
 * @see <a href="https://mejlis.gov.tm/convocation">Mejlis of Turkmenistan deputies</a>
 */
public final class TmMejlisProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://mejlis.gov.tm/convocation";
    private static final Pattern REGION =
            Pattern.compile(
                    "<div class=\"region_wrapper\"[^>]*>\\s*<h3 class=\"region_name\">(.*?)</h3>");
    private static final Pattern DEPUTY =
            Pattern.compile(
                    "<a href=\"[^\"]*/single-deputy/(\\d+)[^\"]*\" class=\"deputy_wrapper\">"
                            + "\\s*<h4 class=\"name\">(.*?)</h4>"
                            + "(?:\\s*<p class=\"district\">(.*?)</p>)?",
                    Pattern.DOTALL);

    /** Creates a provider that reads the Mejlis list of deputies. */
    public TmMejlisProvider() {
        super(ListSource.TM_MEJLIS, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the list of deputies
     * @param httpClient the HTTP client to use
     */
    public TmMejlisProvider(URI uri, HttpClient httpClient) {
        super(ListSource.TM_MEJLIS, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the list page.
     *
     * @param html the page
     * @return one entity per deputy
     */
    static List<SanctionedEntity> parse(String html) {
        List<Integer> regionStarts = new ArrayList<>();
        List<String> regionNames = new ArrayList<>();
        Matcher r = REGION.matcher(html);
        while (r.find()) {
            regionStarts.add(r.start());
            regionNames.add(HtmlTables.text(r.group(1)));
        }
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher d = DEPUTY.matcher(html);
        while (d.find()) {
            String id = d.group(1);
            String name = HtmlTables.text(d.group(2));
            if (name.isEmpty() || !seen.add(id)) {
                continue;
            }
            String region = null;
            for (int i = 0; i < regionStarts.size(); i++) {
                if (regionStarts.get(i) < d.start()) {
                    region = regionNames.get(i);
                }
            }
            String district = d.group(3) == null ? "" : HtmlTables.text(d.group(3));
            StringBuilder role = new StringBuilder("Deputy of the Mejlis of Turkmenistan");
            if (region != null && !region.isEmpty()) {
                role.append("; region: ").append(region);
            }
            if (!district.isEmpty()) {
                role.append("; district: ").append(district);
            }
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "tm-mejlis-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.TM_MEJLIS,
                            new NameInfo(
                                    name,
                                    null,
                                    null,
                                    null,
                                    null,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of("TM"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "TM-MEJLIS",
                                            "Deputy of the Mejlis of Turkmenistan",
                                            ListSource.TM_MEJLIS)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            Gender gender = gender(name);
            entities.add(gender == null ? entity : entity.withGender(gender));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Mejlis list had no deputies; the page changed", ListSource.TM_MEJLIS);
        }
        return entities;
    }

    /**
     * Reads gender from the patronymic in a name.
     *
     * @param name the name as listed
     * @return the gender, or {@code null} when the name has no patronymic
     */
    static Gender gender(String name) {
        for (String word : name.split(" ")) {
            if (word.endsWith("wiç") || word.equals("ogly")) {
                return Gender.MALE;
            }
            if (word.endsWith("wna") || word.equals("gyzy")) {
                return Gender.FEMALE;
            }
        }
        return null;
    }
}
