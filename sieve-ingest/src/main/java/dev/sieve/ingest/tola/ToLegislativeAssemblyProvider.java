package dev.sieve.ingest.tola;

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
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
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
 * Fetches the members of the Legislative Assembly of Tonga from the Assembly's lists of people's
 * representatives, nobles' representatives and cabinet ministers, as politically exposed persons.
 *
 * <p>Each list links every member to a page whose slug is the same in every list, so a minister who
 * is also an elected representative is one record with both roles. The style "Hon." and a following
 * "Dr" go to the title; noble and royal styles (Lord, Prince) stay in the name, as that is how
 * these members are known. Curly apostrophes in names are written as straight ones, as most of the
 * lists write them. The lists give names only. Ids are {@code to-la-} plus the slug. Tagged {@link
 * RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://parliament.gov.to/en/members/peoples-representatives-1">Legislative
 *     Assembly of Tonga, members</a>
 */
public final class ToLegislativeAssemblyProvider extends AbstractListProvider {

    private static final String BASE = "https://parliament.gov.to/en/members/";
    private static final Pattern LINK =
            Pattern.compile(
                    "<a href=\"[^\"]*/members/([a-z-]+-\\d+)/([a-z0-9-]+)\"[^>]*>(.*?)</a>",
                    Pattern.DOTALL);
    private static final Pattern STYLE =
            Pattern.compile("^((?:(?:Hon\\.?|HSH|HRH|Dr\\.?)\\s+)+)(.+)$");

    private final URI noblesUri;
    private final URI cabinetUri;
    private volatile byte[] nobles = new byte[0];
    private volatile byte[] cabinet = new byte[0];

    /** Creates a provider that reads the three lists of members. */
    public ToLegislativeAssemblyProvider() {
        super(
                ListSource.TO_LEGISLATIVE_ASSEMBLY,
                URI.create(BASE + "peoples-representatives-1?limit=0"),
                "text/html");
        this.noblesUri = URI.create(BASE + "nobles-representatives-1?limit=0");
        this.cabinetUri = URI.create(BASE + "cabinet-ministers-1?limit=0");
    }

    /**
     * Creates a provider with custom URIs and HTTP client (for testing).
     *
     * @param peoplesUri the list of people's representatives
     * @param noblesUri the list of nobles' representatives
     * @param cabinetUri the list of cabinet ministers
     * @param httpClient the HTTP client to use
     */
    public ToLegislativeAssemblyProvider(
            URI peoplesUri, URI noblesUri, URI cabinetUri, HttpClient httpClient) {
        super(
                ListSource.TO_LEGISLATIVE_ASSEMBLY,
                peoplesUri,
                "text/html",
                httpClient,
                Duration.ofSeconds(60));
        this.noblesUri = noblesUri;
        this.cabinetUri = cabinetUri;
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        nobles = get(client, noblesUri);
        cabinet = get(client, cabinetUri);
        return builder.GET().build();
    }

    private static byte[] get(HttpClient client, URI uri) throws IOException, InterruptedException {
        HttpResponse<byte[]> response =
                client.send(
                        HttpRequest.newBuilder()
                                .uri(uri)
                                .timeout(Duration.ofSeconds(60))
                                .header("Accept", "text/html")
                                .header("User-Agent", "sieve-aml/1.0")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) {
            throw new IOException(
                    "Tonga Legislative Assembly list download failed [uri="
                            + uri
                            + ", status="
                            + response.statusCode()
                            + "]");
        }
        return response.body();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(
                new String(body, StandardCharsets.UTF_8),
                new String(nobles, StandardCharsets.UTF_8),
                new String(cabinet, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the three lists.
     *
     * @param peoples the list of people's representatives
     * @param nobles the list of nobles' representatives
     * @param cabinet the list of cabinet ministers
     * @return one entity per member
     * @throws ListIngestionException if the representatives' lists name no member
     */
    static List<SanctionedEntity> parse(String peoples, String nobles, String cabinet)
            throws ListIngestionException {
        Map<String, String[]> members = new LinkedHashMap<>();
        int elected =
                read(
                                peoples,
                                "People's Representative in the Legislative Assembly of Tonga",
                                members)
                        + read(
                                nobles,
                                "Nobles' Representative in the Legislative Assembly of Tonga",
                                members);
        if (elected == 0) {
            throw new ListIngestionException(
                    "Tonga Legislative Assembly lists had no representatives; the pages changed",
                    ListSource.TO_LEGISLATIVE_ASSEMBLY);
        }
        read(cabinet, "Cabinet Minister of Tonga", members);
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Map.Entry<String, String[]> m : members.entrySet()) {
            String[] v = m.getValue();
            entities.add(
                    new SanctionedEntity(
                            "to-la-" + m.getKey(),
                            EntityType.INDIVIDUAL,
                            ListSource.TO_LEGISLATIVE_ASSEMBLY,
                            new NameInfo(
                                    v[0],
                                    null,
                                    null,
                                    null,
                                    v[1],
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of("TO"),
                            List.of(),
                            List.of(),
                            List.of(),
                            v[2],
                            List.of(
                                    new SanctionsProgram(
                                            "TO-LA",
                                            "Member of the Legislative Assembly of Tonga",
                                            ListSource.TO_LEGISLATIVE_ASSEMBLY)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        return entities;
    }

    private static int read(String html, String role, Map<String, String[]> members) {
        int found = 0;
        Matcher link = LINK.matcher(html);
        while (link.find()) {
            String name = HtmlTables.text(link.group(3)).replace('‘', '\'').replace('’', '\'');
            String title = null;
            Matcher s = STYLE.matcher(name);
            if (s.matches()) {
                title = s.group(1).strip();
                name = s.group(2).strip();
            }
            if (name.isEmpty()) {
                continue;
            }
            String[] known = members.get(link.group(2));
            if (known == null) {
                members.put(link.group(2), new String[] {name, title, role});
                found++;
            } else if (!known[2].contains(role)) {
                known[2] = known[2] + "; " + role;
            }
        }
        return found;
    }
}
