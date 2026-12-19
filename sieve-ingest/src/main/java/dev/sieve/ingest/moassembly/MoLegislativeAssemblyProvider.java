package dev.sieve.ingest.moassembly;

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
 * Fetches the members of the Legislative Assembly of the Macao Special Administrative Region from
 * the Assembly's Portuguese page of deputies, as politically exposed persons.
 *
 * <p>The page ("Deputados da 8.ª Assembleia Legislativa") groups the deputies by how they took
 * their seat: elected by direct suffrage, elected by indirect suffrage, or appointed by the Chief
 * Executive. Each deputy has a link to a detail page ({@code
 * /pt/members_details/article/<code>.html}), a photo whose alt text is the name in Chinese, and the
 * name in Latin script. The Chinese name is kept as an alias. Ids are {@code mo-al-} plus the code
 * of the deputy's detail page. Tagged {@link RiskTopic#PEP}, so the public site does not publish
 * these records.
 *
 * @see <a href="https://www.al.gov.mo/pt/members.html">Assembleia Legislativa de Macau,
 *     deputados</a>
 */
public final class MoLegislativeAssemblyProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.al.gov.mo/pt/members.html";
    private static final Pattern COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
    private static final Pattern GROUP =
            Pattern.compile("<div class=\"members-group-title\">(.*?)</div>", Pattern.DOTALL);
    private static final Pattern ITEM =
            Pattern.compile(
                    "<div class=\"members-item\">\\s*<a href=\"[^\"]*/members_details/article/"
                            + "([A-Za-z0-9]+)\\.html\">(.*?)</a>",
                    Pattern.DOTALL);
    private static final Pattern ALT = Pattern.compile("<img\\b[^>]*\\balt=\"([^\"]*)\"");
    private static final Pattern NAME =
            Pattern.compile("<div class=\"members-name-(?:zh|pt)\">(.*?)</div>", Pattern.DOTALL);

    /** Creates a provider that reads the Assembly's page of deputies. */
    public MoLegislativeAssemblyProvider() {
        super(ListSource.MO_LEGISLATIVE_ASSEMBLY, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the page of deputies
     * @param httpClient the HTTP client to use
     */
    public MoLegislativeAssemblyProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.MO_LEGISLATIVE_ASSEMBLY,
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
     * Builds the entities from the deputies on the page.
     *
     * @param page the page
     * @return one entity per deputy, each once
     * @throws ListIngestionException if the page lists no deputies
     */
    static List<SanctionedEntity> parse(String page) throws ListIngestionException {
        String html = COMMENT.matcher(page).replaceAll("");
        List<Integer> groupStarts = new ArrayList<>();
        List<String> groups = new ArrayList<>();
        Matcher g = GROUP.matcher(html);
        while (g.find()) {
            groupStarts.add(g.end());
            groups.add(HtmlTables.text(g.group(1)));
        }
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher item = ITEM.matcher(html);
        while (item.find()) {
            String code = item.group(1);
            Matcher n = NAME.matcher(item.group(2));
            String name = n.find() ? HtmlTables.text(n.group(1)) : "";
            if (name.isEmpty() || !seen.add(code)) {
                continue;
            }
            String group = "";
            for (int i = 0; i < groupStarts.size() && groupStarts.get(i) < item.start(); i++) {
                group = groups.get(i);
            }
            Matcher alt = ALT.matcher(item.group(2));
            String chinese = alt.find() ? HtmlTables.text(alt.group(1)) : "";
            List<NameInfo> aliases =
                    chinese.isEmpty() || chinese.equals(name)
                            ? List.of()
                            : List.of(
                                    new NameInfo(
                                            chinese,
                                            null,
                                            null,
                                            null,
                                            null,
                                            NameType.AKA,
                                            NameStrength.STRONG,
                                            ScriptType.CJK));
            entities.add(
                    new SanctionedEntity(
                            "mo-al-" + code,
                            EntityType.INDIVIDUAL,
                            ListSource.MO_LEGISLATIVE_ASSEMBLY,
                            new NameInfo(
                                    name,
                                    null,
                                    null,
                                    null,
                                    null,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN),
                            aliases,
                            List.of(),
                            List.of(),
                            List.of("MO"),
                            List.of(),
                            List.of(),
                            List.of(),
                            group.isEmpty()
                                    ? "Member of the Legislative Assembly of Macao"
                                    : "Member of the Legislative Assembly of Macao (" + group + ")",
                            List.of(
                                    new SanctionsProgram(
                                            "MO-LEGISLATIVE-ASSEMBLY",
                                            "Member of the Legislative Assembly of Macao",
                                            ListSource.MO_LEGISLATIVE_ASSEMBLY)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Macao Legislative Assembly page listed no deputies; the page changed",
                    ListSource.MO_LEGISLATIVE_ASSEMBLY);
        }
        return entities;
    }
}
