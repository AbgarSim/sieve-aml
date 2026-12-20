package dev.sieve.ingest.caresearch;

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
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches Canada's list of Named Research Organizations from Science.gc.ca.
 *
 * <p>Under the Policy on Sensitive Technology Research and Affiliations of Concern, federal
 * research grants that advance a sensitive technology research area are not funded when a
 * researcher is affiliated with, or receives funding or in-kind support from, one of the
 * universities, research institutes or laboratories on this list, which Innovation, Science and
 * Economic Development Canada describes as connected to military, national defence or state
 * security entities.
 *
 * <p>The page lists the organisations alphabetically, one {@code <li>} each: the name in {@code
 * <strong>}, the country in brackets after it and, when there are any, the aliases after "Known
 * alias(es):", separated by semicolons. Each item becomes one organisation with id {@code ca-nro-}
 * plus a hash of the name, tagged {@link RiskTopic#EXPORT_CONTROL}. The page's "Date modified" is
 * kept as the last update of every record.
 *
 * @see <a
 *     href="https://science.gc.ca/site/science/en/safeguarding-your-research/guidelines-and-tools-implement-research-security/named-research-organizations">Named
 *     Research Organizations</a>
 */
public final class CaNamedResearchOrgsProvider extends AbstractListProvider {

    /** The Named Research Organizations page, in English. */
    public static final String DEFAULT_URL =
            "https://science.gc.ca/site/science/en/safeguarding-your-research/"
                    + "guidelines-and-tools-implement-research-security/named-research-organizations";

    private static final SanctionsProgram PROGRAM =
            new SanctionsProgram(
                    "CA STRAC NRO",
                    "Policy on Sensitive Technology Research and Affiliations of Concern: Named"
                            + " Research Organizations",
                    ListSource.CA_NAMED_RESEARCH_ORGS);

    private static final Pattern ITEM =
            Pattern.compile(
                    "<li>\\s*<strong>(.*?)</strong>(.*?)</li>",
                    Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern COUNTRY = Pattern.compile("^\\(([^)]+)\\)\\s*(.*)$");
    private static final Pattern ALIASES =
            Pattern.compile("(?i)^Known alias\\(es\\)\\s*:\\s*(.*)$");
    private static final Pattern MODIFIED =
            Pattern.compile("property=\"dateModified\"[^>]*>\\s*(\\d{4}-\\d{2}-\\d{2})");

    /** Creates a provider that reads the list from Science.gc.ca. */
    public CaNamedResearchOrgsProvider() {
        super(ListSource.CA_NAMED_RESEARCH_ORGS, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom source URI and HTTP client (for testing).
     *
     * @param sourceUri the URI to fetch the page from
     * @param httpClient the HTTP client to use for requests
     */
    public CaNamedResearchOrgsProvider(URI sourceUri, HttpClient httpClient) {
        super(
                ListSource.CA_NAMED_RESEARCH_ORGS,
                sourceUri,
                "text/html",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        String html = new String(responseBody, StandardCharsets.UTF_8);
        Instant modified = modified(html);
        StableIds ids = new StableIds("ca-nro-");
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher m = ITEM.matcher(html);
        while (m.find()) {
            String name = clean(HtmlTables.text(m.group(1)));
            if (name.isEmpty()) {
                continue;
            }
            String country = null;
            Set<String> aliases = new LinkedHashSet<>();
            List<String> lines = HtmlTables.lines(m.group(2));
            for (String line : lines) {
                Matcher c = COUNTRY.matcher(line);
                if (country == null && c.matches()) {
                    country = clean(c.group(1));
                    line = c.group(2);
                }
                Matcher a = ALIASES.matcher(line);
                if (a.matches()) {
                    for (String alias : a.group(1).split(";")) {
                        String al = clean(alias);
                        if (!al.isEmpty() && !al.equalsIgnoreCase(name)) {
                            aliases.add(al);
                        }
                    }
                }
            }
            entities.add(toEntity(ids.next(name), name, country, aliases, modified));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "The Named Research Organizations page lists no organisations",
                    ListSource.CA_NAMED_RESEARCH_ORGS);
        }
        log.info(
                "Parsed Named Research Organizations [source={}, count={}]",
                ListSource.CA_NAMED_RESEARCH_ORGS,
                entities.size());
        return entities;
    }

    private static SanctionedEntity toEntity(
            String id, String name, String country, Set<String> aliases, Instant modified) {
        List<NameInfo> akas = new ArrayList<>();
        for (String alias : aliases) {
            akas.add(new NameInfo(alias, null, null, null, null, NameType.AKA, null, null));
        }
        return new SanctionedEntity(
                id,
                EntityType.ORGANIZATION,
                ListSource.CA_NAMED_RESEARCH_ORGS,
                new NameInfo(
                        name, null, null, null, null, NameType.PRIMARY, NameStrength.STRONG, null),
                akas,
                country == null
                        ? List.of()
                        : List.of(new Address(null, null, null, null, country, country)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                null,
                List.of(PROGRAM),
                null,
                modified,
                Set.of(RiskTopic.EXPORT_CONTROL),
                List.of());
    }

    private static Instant modified(String html) {
        Matcher m = MODIFIED.matcher(html);
        return m.find()
                ? LocalDate.parse(m.group(1)).atStartOfDay(ZoneOffset.UTC).toInstant()
                : null;
    }

    private static String clean(String s) {
        return s.replace('\u00a0', ' ').replaceAll("\\s+", " ").strip();
    }
}
