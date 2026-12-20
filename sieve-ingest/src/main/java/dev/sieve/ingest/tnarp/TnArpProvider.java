package dev.sieve.ingest.tnarp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the sitting members of Tunisia's Assembly of the Representatives of the People (ARP) as
 * politically exposed persons, from the hemicycle the Assembly's website draws.
 *
 * <p>The website fills its seating plan from a JSON-RPC route ({@code /hemicycle/json}) that
 * answers a POST of an empty JSON-RPC call with an HTML fragment: one block per seated deputy,
 * holding the Assembly's deputy number and the deputy's name in Arabic. The fragment carries no
 * constituency, bloc or date of birth, and the deputy's photo is left out. Ids are {@code tn-arp-}
 * plus the deputy number. Tagged {@link RiskTopic#PEP}, so the public site does not publish these
 * records.
 *
 * @see <a href="https://www.arp.tn/">مجلس نواب الشعب</a>
 */
public final class TnArpProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.arp.tn/hemicycle/json";
    private static final String CALL = "{\"jsonrpc\":\"2.0\",\"params\":{}}";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern DEPUTY =
            Pattern.compile(
                    "<div class=\"hemicycle-deputy\"[^>]*id=\"deputyid(\\d+)\"[^>]*>.*?<span>(.*?)</span>",
                    Pattern.DOTALL);
    private static final String ROLE =
            "Member of the Assembly of the Representatives of the People of Tunisia";

    /** Creates a provider that reads the Assembly's hemicycle. */
    public TnArpProvider() {
        super(ListSource.TN_ARP, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the hemicycle route
     * @param httpClient the HTTP client to use
     */
    public TnArpProvider(URI uri, HttpClient httpClient) {
        super(ListSource.TN_ARP, uri, "application/json", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder) {
        return builder.header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(CALL))
                .build();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        JsonNode root;
        try {
            root = MAPPER.readTree(body);
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse ARP hemicycle JSON: " + e.getMessage(), ListSource.TN_ARP, e);
        }
        return parse(root.path("result").asText(""));
    }

    /**
     * Builds the entities from the hemicycle fragment.
     *
     * @param html the HTML fragment the JSON-RPC call returns
     * @return one entity per seated deputy
     * @throws ListIngestionException if the fragment holds no deputy
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Instant now = Instant.now();
        Matcher m = DEPUTY.matcher(html);
        while (m.find()) {
            String id = m.group(1);
            String name = m.group(2).replaceAll("\\s+", " ").strip();
            if (name.isEmpty() || !seen.add(id)) {
                continue;
            }
            entities.add(
                    new SanctionedEntity(
                            "tn-arp-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.TN_ARP,
                            new NameInfo(
                                    name,
                                    null,
                                    null,
                                    null,
                                    null,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.ARABIC),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of("TN"),
                            List.of(),
                            List.of(),
                            List.of(),
                            ROLE,
                            List.of(new SanctionsProgram("TN-ARP", ROLE, ListSource.TN_ARP)),
                            null,
                            now,
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "ARP hemicycle had no deputies; the route changed", ListSource.TN_ARP);
        }
        return entities;
    }
}
