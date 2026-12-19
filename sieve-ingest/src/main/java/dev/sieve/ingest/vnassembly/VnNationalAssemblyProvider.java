package dev.sieve.ingest.vnassembly;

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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the deputies of Vietnam's 15th National Assembly (2021-2026) from the National Assembly's
 * deputies site, as politically exposed persons.
 *
 * <p>The page {@code /XV/Daibieu.aspx} lists every deputy of the legislature in its side menu
 * ("Danh sách đại biểu"), each linking to {@code /daibieu/<n>/<id>/1/<slug>.aspx}. The same
 * deputies appear again under the full-time deputies ("Đại biểu chuyên trách", links ending {@code
 * /2/}) and the members of the Standing Committee ("Ủy viên UBTVQH", links ending {@code /3/});
 * those links add the role to the deputy's remarks. The page writes the given name after a
 * non-breaking space, so the name is split there, the family name being the first word. Ids are
 * {@code vn-na-} plus the deputy's id in the link. Tagged {@link RiskTopic#PEP}, so the public site
 * does not publish these records. The legislature is part of the URL and changes when the site
 * lists the next one.
 *
 * @see <a href="https://dbqh.quochoi.vn/XV/Daibieu.aspx">Vietnam National Assembly deputies</a>
 */
public final class VnNationalAssemblyProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://dbqh.quochoi.vn/XV/Daibieu.aspx";
    private static final Pattern LINK =
            Pattern.compile(
                    "<a href=\"https://dbqh\\.quochoi\\.vn/daibieu/\\d+/(\\d+)/([123])/[^\"]*\">"
                            + "(.*?)</a>",
                    Pattern.DOTALL);

    /** Creates a provider that reads the 15th legislature's deputies page. */
    public VnNationalAssemblyProvider() {
        super(ListSource.VN_NATIONAL_ASSEMBLY, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the deputies page
     * @param httpClient the HTTP client to use
     */
    public VnNationalAssemblyProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.VN_NATIONAL_ASSEMBLY,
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
     * Builds the entities from the deputies page.
     *
     * @param html the page
     * @return one entity per deputy
     */
    static List<SanctionedEntity> parse(String html) {
        Map<String, String> deputies = new LinkedHashMap<>();
        Set<String> fullTime = new HashSet<>();
        Set<String> standing = new HashSet<>();
        Matcher link = LINK.matcher(html);
        while (link.find()) {
            String id = link.group(1);
            switch (link.group(2)) {
                case "1" -> deputies.putIfAbsent(id, link.group(3));
                case "2" -> fullTime.add(id);
                default -> standing.add(id);
            }
        }
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Map.Entry<String, String> d : deputies.entrySet()) {
            String raw = d.getValue().replaceAll("<[^>]+>", " ");
            String full = clean(raw);
            if (full.isEmpty()) {
                continue;
            }
            String given = null;
            String family = null;
            int nbsp = raw.lastIndexOf("&nbsp;");
            if (nbsp > 0) {
                given = clean(raw.substring(nbsp + "&nbsp;".length()));
                String before = clean(raw.substring(0, nbsp));
                family = before.isEmpty() ? null : before.split(" ")[0];
                given = given.isEmpty() ? null : given;
            }
            StringBuilder role =
                    new StringBuilder(
                            "Deputy of the 15th National Assembly of Vietnam (2021-2026)");
            if (standing.contains(d.getKey())) {
                role.append("; member of the Standing Committee of the National Assembly");
            }
            if (fullTime.contains(d.getKey())) {
                role.append("; full-time deputy");
            }
            entities.add(
                    new SanctionedEntity(
                            "vn-na-" + d.getKey(),
                            EntityType.INDIVIDUAL,
                            ListSource.VN_NATIONAL_ASSEMBLY,
                            new NameInfo(
                                    full,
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
                            List.of("VN"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "VN-NATIONAL-ASSEMBLY",
                                            "Deputy of the National Assembly of Vietnam",
                                            ListSource.VN_NATIONAL_ASSEMBLY)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Vietnam National Assembly page had no deputies; the page changed",
                    ListSource.VN_NATIONAL_ASSEMBLY);
        }
        return entities;
    }

    private static String clean(String s) {
        return s.replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace('\u00a0', ' ')
                .replaceAll("\\s+", " ")
                .strip();
    }
}
