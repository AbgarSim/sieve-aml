package dev.sieve.ingest.cocamara;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityLink;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.LinkKind;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.DebarmentNames;
import dev.sieve.ingest.HttpClientFactory;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the members of Colombia's Chamber of Representatives (Cámara de Representantes) from the
 * Chamber's representatives page, as politically exposed persons.
 *
 * <p>The page carries, for its map of representatives, a JavaScript object {@code
 * departamentosInfo} that lists the representatives of the current legislature by constituency
 * (each department, Bogotá, and the special seats such as Indígenas, Negritudes, Colombians abroad,
 * the transitional peace seats and the opposition), each with name, party, profile page and
 * committees. Only those fields are read; telephone numbers and e-mail addresses are not. Ids are
 * {@code co-rep-} plus the slug of the profile page. Tagged {@link RiskTopic#PEP}, so the public
 * site does not publish these records.
 *
 * <p>The site refuses GitHub's cloud runners, so this list is fetched by the Blocked sources
 * workflow on the project's own runner.
 *
 * @see <a href="https://www.camara.gov.co/representantes/">Cámara de Representantes:
 *     Representantes</a>
 */
public final class CoCamaraProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.camara.gov.co/representantes/";
    private static final String MARKER = "departamentosInfo";
    private static final Pattern SLUG = Pattern.compile("/representantes/([^/?#]+)/?$");
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final SanctionsProgram PROGRAM =
            new SanctionsProgram(
                    "CO-CAMARA",
                    "Member of the Chamber of Representatives of Colombia",
                    ListSource.CO_CAMARA);

    /** Creates a provider that reads the Chamber's representatives page. */
    public CoCamaraProvider() {
        this(URI.create(DEFAULT_URL), null);
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the representatives page
     * @param httpClient the HTTP client to use, or {@code null} for the default
     */
    public CoCamaraProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.CO_CAMARA,
                uri,
                "text/html",
                httpClient == null
                        ? HttpClientFactory.createTrustAllClient(Duration.ofSeconds(30))
                        : httpClient,
                Duration.ofSeconds(90));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        JsonNode constituencies = constituencies(new String(body, StandardCharsets.UTF_8));
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Map.Entry<String, JsonNode> constituency : constituencies.properties()) {
            for (JsonNode member : constituency.getValue()) {
                String name = text(member, "Nombre");
                String profile = text(member, "Perfil");
                Matcher slug = SLUG.matcher(profile == null ? "" : profile);
                if (name == null || !slug.find() || !seen.add(slug.group(1))) {
                    continue;
                }
                entities.add(entity(slug.group(1), name, profile, constituency.getKey(), member));
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Cámara page lists no representatives; the page changed", ListSource.CO_CAMARA);
        }
        return entities;
    }

    /**
     * Reads the {@code departamentosInfo} object of the page.
     *
     * @param html the representatives page
     * @return the object: constituency name to its representatives
     * @throws ListIngestionException when the page has no such object
     */
    static JsonNode constituencies(String html) throws ListIngestionException {
        int at = html.indexOf(MARKER);
        int start = at < 0 ? -1 : html.indexOf('{', at);
        if (start < 0) {
            throw new ListIngestionException(
                    "Cámara page has no departamentosInfo object; the page changed",
                    ListSource.CO_CAMARA);
        }
        try (JsonParser parser = MAPPER.createParser(html.substring(start))) {
            JsonNode node = parser.readValueAsTree();
            if (node == null || !node.isObject()) {
                throw new ListIngestionException(
                        "Cámara departamentosInfo is not an object", ListSource.CO_CAMARA);
            }
            return node;
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Cámara departamentosInfo: " + e.getMessage(),
                    ListSource.CO_CAMARA,
                    e);
        }
    }

    private static SanctionedEntity entity(
            String slug, String name, String profile, String constituency, JsonNode member) {
        StringBuilder role =
                new StringBuilder("Member of the Chamber of Representatives (Colombia)");
        String party = text(member, "Partido");
        if (party != null) {
            role.append("; party: ").append(party);
        }
        role.append("; constituency: ").append(constituency);
        String committees = text(member, "Comisiones");
        if (committees != null) {
            role.append("; committees: ").append(committees.replace(" | ", ", "));
        }
        return new SanctionedEntity(
                        "co-rep-" + slug,
                        EntityType.INDIVIDUAL,
                        ListSource.CO_CAMARA,
                        new NameInfo(
                                name,
                                null,
                                null,
                                null,
                                null,
                                NameType.PRIMARY,
                                NameStrength.STRONG,
                                DebarmentNames.script(name)),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of("CO"),
                        List.of(),
                        List.of(),
                        List.of(),
                        role.toString(),
                        List.of(PROGRAM),
                        null,
                        Instant.now(),
                        Set.of(RiskTopic.PEP),
                        List.of())
                .withLinks(List.of(new EntityLink(profile, name, LinkKind.SOURCE_PAGE, null)));
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull() || v.isContainerNode()) {
            return null;
        }
        String s = v.asText().strip();
        return s.isEmpty() ? null : s;
    }
}
