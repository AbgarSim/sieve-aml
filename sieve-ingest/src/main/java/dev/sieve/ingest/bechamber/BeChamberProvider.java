package dev.sieve.ingest.bechamber;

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
 * Fetches the members of Belgium's Chamber of Representatives from the Chamber's member list page,
 * as politically exposed persons.
 *
 * <p>The page lists the 150 members of the current legislature (56, from 2024) with their
 * parliamentary group. Names are written family name first, as on the page. Ids are {@code be-mp-}
 * plus the Chamber's member key. Tagged {@link RiskTopic#PEP}, so the public site does not publish
 * these records. The legislature number is part of the URL and changes after the next federal
 * election.
 *
 * @see <a href="https://www.dekamer.be/">Belgian Chamber of Representatives</a>
 */
public final class BeChamberProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.dekamer.be/kvvcr/showpage.cfm?section=/depute&language=nl"
                    + "&cfm=cvlist54.cfm?legis=56";
    private static final Pattern ROW =
            Pattern.compile(
                    "cvview54\\.cfm\\?key=(\\w+)&lactivity=(\\d+)\">\\s*<b>([^<]+)</b>"
                            + "(?:(?!cvview54).)*?namegroup=[^>]*>\\s*([^<]*?)\\s*</A>",
                    Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    /** Creates a provider that reads the Chamber's member list page. */
    public BeChamberProvider() {
        super(ListSource.BE_CHAMBER, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the member list page
     * @param httpClient the HTTP client to use
     */
    public BeChamberProvider(URI uri, HttpClient httpClient) {
        super(ListSource.BE_CHAMBER, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.ISO_8859_1));
    }

    /**
     * Builds the entities from the member list page.
     *
     * @param html the page, decoded as ISO-8859-1
     * @return one entity per member
     */
    static List<SanctionedEntity> parse(String html) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher m = ROW.matcher(html);
        while (m.find()) {
            String key = m.group(1);
            String name = clean(m.group(3));
            if (name.isEmpty() || !seen.add(key)) {
                continue;
            }
            String group = clean(m.group(4));
            String role =
                    "Member of the Belgian Chamber of Representatives (legislature "
                            + m.group(2)
                            + ")"
                            + (group.isEmpty() ? "" : "; group: " + group);
            entities.add(
                    new SanctionedEntity(
                            "be-mp-" + key,
                            EntityType.INDIVIDUAL,
                            ListSource.BE_CHAMBER,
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
                            List.of("BE"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role,
                            List.of(
                                    new SanctionsProgram(
                                            "BE-CHAMBER",
                                            "Member of the Belgian Chamber of Representatives",
                                            ListSource.BE_CHAMBER)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Chamber member page had no members; the page changed", ListSource.BE_CHAMBER);
        }
        return entities;
    }

    private static String clean(String s) {
        return s.replace("&amp;", "&").replace("&nbsp;", " ").replaceAll("\\s+", " ").strip();
    }
}
