package dev.sieve.ingest.srdna;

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
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the members of Suriname's National Assembly (De Nationale Assemblée) for the 2025-2030
 * term from the Assembly's members page, as politically exposed persons.
 *
 * <p>The page ({@code /politiek-college/leden-2025-2030/}) carries a card and a detail panel for
 * every member; the detail panel gives the name with academic titles, the member's function
 * (Voorzitter, Vicevoorzitter, Fractieleider, Lid), faction, party and photo. Titles before the
 * name (such as {@code dr.}, {@code drs.}, {@code mr.}) and degrees after it (such as {@code MBA},
 * {@code LLB}) are moved to the name's title. Phone numbers and email addresses are not read. Ids
 * are {@code sr-dna-} plus the page's id for the member's panel. Tagged {@link RiskTopic#PEP}, so
 * the public site does not publish these records.
 *
 * @see <a href="https://www.dna.sr/politiek-college/leden-2025-2030/">De Nationale Assemblée, leden
 *     2025-2030</a>
 */
public final class SrNationalAssemblyProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.dna.sr/politiek-college/leden-2025-2030/";
    private static final URI BASE = URI.create(DEFAULT_URL);
    private static final Pattern PANEL =
            Pattern.compile("<div class=\"modal fade ledenModal\" id=\"modalLid-(\\d+)\"[^>]*>");
    private static final Pattern TITLE = Pattern.compile("data-title=\"([^\"]*)\"");
    private static final Pattern FUNCTION =
            Pattern.compile("<span class=\"accentColor h5\">(.*?)</span>", Pattern.DOTALL);
    private static final Pattern FIELD =
            Pattern.compile(
                    "<th scope=\"row\" class=\"accentColor\">([^<]+)</th>\\s*<td>(.*?)</td>",
                    Pattern.DOTALL);
    private static final Pattern IMAGE = Pattern.compile("<img src=\"([^\"?]+)");
    private static final Set<String> PREFIXES =
            Set.of("dr.", "drs.", "mr.", "ir.", "ing.", "prof.", "h.", "c.");
    private static final Set<String> DEGREES =
            Set.of(
                    "ba", "bba", "bsc", "llb", "llm", "ma", "mba", "med", "mpa", "mph", "ms", "msc",
                    "phd", "pt", "rn");

    /** Creates a provider that reads the Assembly's members page. */
    public SrNationalAssemblyProvider() {
        super(ListSource.SR_NATIONAL_ASSEMBLY, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the members page
     * @param httpClient the HTTP client to use
     */
    public SrNationalAssemblyProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.SR_NATIONAL_ASSEMBLY,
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
     * Builds the entities from the members page.
     *
     * @param html the page, decoded as UTF-8
     * @return one entity per member
     * @throws ListIngestionException if the page has no member panels
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        List<int[]> starts = new ArrayList<>();
        List<String> panelIds = new ArrayList<>();
        Matcher p = PANEL.matcher(html);
        while (p.find()) {
            starts.add(new int[] {p.start(), p.end()});
            panelIds.add(p.group(1));
        }
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (int i = 0; i < starts.size(); i++) {
            String tag = html.substring(starts.get(i)[0], starts.get(i)[1]);
            int end = i + 1 < starts.size() ? starts.get(i + 1)[0] : html.length();
            String panel = html.substring(starts.get(i)[1], end);
            Matcher t = TITLE.matcher(tag);
            String shown = t.find() ? HtmlTables.text(t.group(1)) : "";
            if (shown.isEmpty() || !seen.add(panelIds.get(i))) {
                continue;
            }
            entities.add(entity(panelIds.get(i), shown, panel));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "National Assembly members page had no member panels; the page changed",
                    ListSource.SR_NATIONAL_ASSEMBLY);
        }
        return entities;
    }

    private static SanctionedEntity entity(String id, String shown, String panel) {
        List<String> tokens = new ArrayList<>(Arrays.asList(shown.split(" ")));
        List<String> titles = new ArrayList<>();
        while (tokens.size() > 2 && PREFIXES.contains(tokens.get(0).toLowerCase(Locale.ROOT))) {
            titles.add(tokens.remove(0));
        }
        for (int k = 2; k < tokens.size(); k++) {
            if (DEGREES.contains(tokens.get(k).toLowerCase(Locale.ROOT))) {
                titles.addAll(tokens.subList(k, tokens.size()));
                tokens = new ArrayList<>(tokens.subList(0, k));
                break;
            }
        }
        String name = String.join(" ", tokens);
        StringBuilder role = new StringBuilder("Member of the National Assembly of Suriname");
        Matcher f = FUNCTION.matcher(panel);
        String function = f.find() ? HtmlTables.text(f.group(1)) : "";
        if (!function.isEmpty()) {
            role.append("; function: ").append(function);
        }
        Matcher fields = FIELD.matcher(panel);
        while (fields.find()) {
            String label = HtmlTables.text(fields.group(1));
            String value = HtmlTables.text(fields.group(2));
            if (value.isEmpty()) {
                continue;
            }
            if (label.equals("Fractie")) {
                role.append("; faction: ").append(value);
            } else if (label.equals("Partij")) {
                role.append("; party: ").append(value);
            }
        }
        SanctionedEntity entity =
                new SanctionedEntity(
                        "sr-dna-" + id,
                        EntityType.INDIVIDUAL,
                        ListSource.SR_NATIONAL_ASSEMBLY,
                        new NameInfo(
                                name,
                                null,
                                null,
                                null,
                                titles.isEmpty() ? null : String.join(" ", titles),
                                NameType.PRIMARY,
                                NameStrength.STRONG,
                                ScriptType.LATIN),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of("SR"),
                        List.of(),
                        List.of(),
                        List.of(),
                        role.toString(),
                        List.of(
                                new SanctionsProgram(
                                        "SR-NATIONAL-ASSEMBLY",
                                        "Member of the National Assembly of Suriname",
                                        ListSource.SR_NATIONAL_ASSEMBLY)),
                        null,
                        Instant.now(),
                        Set.of(RiskTopic.PEP),
                        List.of());
        Matcher img = IMAGE.matcher(panel);
        String url = img.find() ? resolve(img.group(1).strip()) : "";
        if (url.startsWith("https://")) {
            entity =
                    entity.withImages(
                            List.of(
                                    new EntityImage(
                                            url,
                                            null,
                                            DEFAULT_URL,
                                            "De Nationale Assemblée",
                                            null)));
        }
        return entity;
    }

    private static String resolve(String path) {
        try {
            return BASE.resolve(path).toString();
        } catch (IllegalArgumentException e) {
            return "";
        }
    }
}
