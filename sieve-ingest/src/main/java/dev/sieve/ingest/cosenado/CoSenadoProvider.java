package dev.sieve.ingest.cosenado;

import dev.sieve.core.ListIngestionException;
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
import dev.sieve.ingest.StableIds;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the members of Colombia's Senate from the Senate's senator directory page, as politically
 * exposed persons.
 *
 * <p>The page is a Joomla A-Z directory that lists every sitting senator with a party line, an
 * office and contact details; the default page shows the senators of letter A and then all of them,
 * so repeats are dropped. Only the name and party are read. Names are written family names first
 * (two surnames, then given names); the first two surnames, with any leading particles such as
 * {@code De La}, become the family name. The page publishes no member key, so ids are {@code
 * co-sen-} plus a hash of the name as written. Tagged {@link RiskTopic#PEP}, so the public site
 * does not publish these records.
 *
 * @see <a href="https://www.senado.gov.co/">Senado de la República de Colombia</a>
 */
public final class CoSenadoProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.senado.gov.co/index.php/el-senado/senadores";
    private static final Pattern RESULT =
            Pattern.compile("<div class=\"modazdirectory__result[ \"]");
    private static final Pattern NAME = Pattern.compile("<h3>(.*?)</h3>", Pattern.DOTALL);
    private static final Pattern TEXT_PARAGRAPH = Pattern.compile("<p>([^<]*)</p>");
    private static final Pattern OFFICE =
            Pattern.compile("(?i)edificio|capitolio|\\bpiso\\b|\\bof\\.|oficina|mezzanine|\\d");
    private static final Pattern NUMERIC_ENTITY = Pattern.compile("&#(x?)([0-9a-fA-F]+);");
    private static final Set<String> PARTICLES =
            Set.of("de", "del", "la", "las", "los", "y", "da", "das", "do", "dos", "san");

    /** Creates a provider that reads the Senate's senator directory page. */
    public CoSenadoProvider() {
        super(ListSource.CO_SENADO, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the senator directory page
     * @param httpClient the HTTP client to use
     */
    public CoSenadoProvider(URI uri, HttpClient httpClient) {
        super(ListSource.CO_SENADO, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the senator directory page.
     *
     * @param html the page, decoded as UTF-8
     * @return one entity per senator
     * @throws ListIngestionException if the page lists no senators
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        StableIds ids = new StableIds("co-sen-");
        Set<String> seen = new HashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher r = RESULT.matcher(html);
        List<Integer> starts = new ArrayList<>();
        while (r.find()) {
            starts.add(r.start());
        }
        for (int i = 0; i < starts.size(); i++) {
            int end = i + 1 < starts.size() ? starts.get(i + 1) : html.length();
            String block = html.substring(starts.get(i), end);
            Matcher n = NAME.matcher(block);
            if (!n.find()) {
                continue;
            }
            String listed = clean(n.group(1));
            if (listed.isEmpty() || !seen.add(listed.toLowerCase(Locale.ROOT))) {
                continue;
            }
            String party = party(block.substring(n.end()));
            String[] split = split(listed);
            String family = split[0];
            String given = split[1];
            String full = given == null ? listed : given + " " + family;
            String role =
                    "Member of the Senate of Colombia" + (party == null ? "" : "; party: " + party);
            entities.add(
                    new SanctionedEntity(
                            ids.next(listed),
                            EntityType.INDIVIDUAL,
                            ListSource.CO_SENADO,
                            new NameInfo(
                                    full,
                                    given,
                                    given == null ? null : family,
                                    null,
                                    null,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of("CO"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role,
                            List.of(
                                    new SanctionsProgram(
                                            "CO-SENADO",
                                            "Member of the Senate of Colombia",
                                            ListSource.CO_SENADO)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Senate directory page had no senators; the page changed",
                    ListSource.CO_SENADO);
        }
        return entities;
    }

    /** The first plain paragraph after the name, unless it reads as an office location. */
    private static String party(String rest) {
        Matcher p = TEXT_PARAGRAPH.matcher(rest);
        while (p.find()) {
            String text = clean(p.group(1));
            if (text.isEmpty()) {
                continue;
            }
            return OFFICE.matcher(text).find() ? null : text;
        }
        return null;
    }

    /**
     * Splits a family-first name into family and given names: the first two surnames, each with any
     * particles before it, then the rest.
     */
    private static String[] split(String listed) {
        String[] tokens = listed.split(" ");
        int i = 0;
        for (int surnames = 0; surnames < 2 && i < tokens.length - 1; surnames++) {
            while (i < tokens.length - 2
                    && PARTICLES.contains(tokens[i].toLowerCase(Locale.ROOT))) {
                i++;
            }
            i++;
        }
        if (i == 0 || i >= tokens.length) {
            return new String[] {listed, null};
        }
        return new String[] {
            String.join(" ", Arrays.copyOfRange(tokens, 0, i)),
            String.join(" ", Arrays.copyOfRange(tokens, i, tokens.length))
        };
    }

    private static String clean(String s) {
        Matcher m = NUMERIC_ENTITY.matcher(s);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            int cp = Integer.parseInt(m.group(2), m.group(1).isEmpty() ? 10 : 16);
            m.appendReplacement(out, Matcher.quoteReplacement(Character.toString(cp)));
        }
        m.appendTail(out);
        return out.toString()
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace('\u00a0', ' ')
                .replaceAll("\\s+", " ")
                .strip();
    }
}
