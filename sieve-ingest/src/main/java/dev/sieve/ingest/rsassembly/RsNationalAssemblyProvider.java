package dev.sieve.ingest.rsassembly;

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
import java.net.URLDecoder;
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
 * Fetches the members of the National Assembly of the Republic of Serbia from the Assembly's
 * current legislature page, as politically exposed persons.
 *
 * <p>The page's table lists each deputy with the party that proposed them, hometown and year of
 * birth. Names are written family name first, as on the page; the given name is taken from the
 * deputy's page link, which writes it first. The page gives only the year of birth, so it goes in
 * the remarks and no date of birth is set. Ids are {@code rs-mp-} plus the Assembly's deputy
 * number. Tagged {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="http://www.parlament.gov.rs/">National Assembly of the Republic of Serbia</a>
 */
public final class RsNationalAssemblyProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "http://www.parlament.gov.rs/national-assembly/composition/members-of-parliament/"
                    + "current-legislature.487.html";
    private static final Pattern ROW =
            Pattern.compile(
                    "<a href=\"/([^\"/.]+)\\.(\\d+)\\.488\\.html\">([^<]+)</a>\\s*</strong>\\s*"
                            + "</td>\\s*<td[^>]*>([^<]*)</td>\\s*<td[^>]*>([^<]*)</td>\\s*"
                            + "<td[^>]*>([^<]*)</td>");

    /** Creates a provider that reads the Assembly's current legislature page. */
    public RsNationalAssemblyProvider() {
        super(ListSource.RS_NATIONAL_ASSEMBLY, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the current legislature page
     * @param httpClient the HTTP client to use
     */
    public RsNationalAssemblyProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.RS_NATIONAL_ASSEMBLY,
                uri,
                "text/html",
                httpClient,
                Duration.ofSeconds(90));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the current legislature page.
     *
     * @param html the page, decoded as UTF-8
     * @return one entity per deputy
     */
    static List<SanctionedEntity> parse(String html) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher m = ROW.matcher(html);
        while (m.find()) {
            String number = m.group(2);
            String name = clean(m.group(3));
            if (name.isEmpty() || !seen.add(number)) {
                continue;
            }
            String slug = URLDecoder.decode(m.group(1), StandardCharsets.UTF_8);
            int cut = slug.indexOf('_');
            String given = cut > 0 ? slug.substring(0, cut) : null;
            String family = cut > 0 ? slug.substring(cut + 1) : null;
            StringBuilder role = new StringBuilder("Member of the National Assembly of Serbia");
            String party = clean(m.group(4));
            if (!party.isEmpty() && !party.equals("-")) {
                role.append("; party: ").append(party);
            }
            String town = clean(m.group(5));
            if (!town.isEmpty()) {
                role.append("; hometown: ").append(town);
            }
            String year = clean(m.group(6)).replace(".", "");
            if (year.matches("\\d{4}")) {
                role.append("; born ").append(year);
            }
            entities.add(
                    new SanctionedEntity(
                            "rs-mp-" + number,
                            EntityType.INDIVIDUAL,
                            ListSource.RS_NATIONAL_ASSEMBLY,
                            new NameInfo(
                                    name,
                                    given,
                                    family,
                                    null,
                                    null,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of("RS"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "RS-NATIONAL-ASSEMBLY",
                                            "Member of the National Assembly of Serbia",
                                            ListSource.RS_NATIONAL_ASSEMBLY)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "National Assembly page had no deputies; the page changed",
                    ListSource.RS_NATIONAL_ASSEMBLY);
        }
        return entities;
    }

    private static String clean(String s) {
        return s.replace("&amp;", "&").replace("&nbsp;", " ").replaceAll("\\s+", " ").strip();
    }
}
