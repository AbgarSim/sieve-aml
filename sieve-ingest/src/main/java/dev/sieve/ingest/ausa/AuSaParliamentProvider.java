package dev.sieve.ingest.ausa;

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
import dev.sieve.ingest.HttpClientFactory;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Fetches the members of both houses of the Parliament of South Australia from the service behind
 * the Parliament's lists of members' contact details, as politically exposed persons.
 *
 * <p>The service ({@code contact-details-api.parliament.sa.gov.au/api/}) answers {@code
 * HAMembersDetails} for the House of Assembly and {@code LCMembersDetails} for the Legislative
 * Council, each with title, first, other, last and preferred names, qualifications, positions
 * (ministries, Speaker, whips), district (House of Assembly only) and party. Addresses, e-mail
 * addresses and telephone numbers are not read. Ids are {@code au-sa-mp-} plus the Parliament's
 * member id. Tagged {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://www.parliament.sa.gov.au/en/Members/Member-Details">Parliament of South
 *     Australia, members</a>
 */
public final class AuSaParliamentProvider extends AbstractListProvider {

    private static final String API = "https://contact-details-api.parliament.sa.gov.au/api/";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final URI councilUri;
    private volatile byte[] council = new byte[0];

    /** Creates a provider that reads both houses' member lists. */
    public AuSaParliamentProvider() {
        this(URI.create(API + "HAMembersDetails"), URI.create(API + "LCMembersDetails"), null);
    }

    /**
     * Creates a provider with custom URIs and HTTP client (for testing).
     *
     * @param assemblyUri the House of Assembly list
     * @param councilUri the Legislative Council list
     * @param httpClient the HTTP client to use, or {@code null} for the default
     */
    public AuSaParliamentProvider(URI assemblyUri, URI councilUri, HttpClient httpClient) {
        super(
                ListSource.AU_SA_PARLIAMENT,
                assemblyUri,
                "application/json",
                httpClient == null
                        ? HttpClientFactory.createTrustAllClient(Duration.ofSeconds(30))
                        : httpClient,
                Duration.ofSeconds(60));
        this.councilUri = councilUri;
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        HttpResponse<byte[]> response =
                client.send(
                        HttpRequest.newBuilder()
                                .uri(councilUri)
                                .timeout(Duration.ofSeconds(60))
                                .header("Accept", "application/json")
                                .header("User-Agent", "sieve-aml/1.0")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) {
            throw new IOException(
                    "South Australian Legislative Council list download failed [uri="
                            + councilUri
                            + ", status="
                            + response.statusCode()
                            + "]");
        }
        council = response.body();
        return builder.GET().build();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        try {
            return parse(MAPPER.readTree(body), MAPPER.readTree(council));
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse South Australian Parliament member JSON: " + e.getMessage(),
                    ListSource.AU_SA_PARLIAMENT,
                    e);
        }
    }

    /**
     * Builds the entities from both houses' lists.
     *
     * @param assembly the House of Assembly answer
     * @param council the Legislative Council answer
     * @return one entity per member
     * @throws ListIngestionException if either house's list is empty
     */
    static List<SanctionedEntity> parse(JsonNode assembly, JsonNode council)
            throws ListIngestionException {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        int before = entities.size();
        read(assembly, false, seen, entities);
        if (entities.size() == before) {
            throw new ListIngestionException(
                    "South Australian House of Assembly list had no members; the service changed",
                    ListSource.AU_SA_PARLIAMENT);
        }
        before = entities.size();
        read(council, true, seen, entities);
        if (entities.size() == before) {
            throw new ListIngestionException(
                    "South Australian Legislative Council list had no members; the service changed",
                    ListSource.AU_SA_PARLIAMENT);
        }
        return entities;
    }

    private static void read(
            JsonNode root, boolean council, Set<String> seen, List<SanctionedEntity> out) {
        String house =
                council
                        ? "Member of the South Australian Legislative Council"
                        : "Member of the South Australian House of Assembly";
        for (JsonNode m : root.path("memberContacts")) {
            String id = text(m, "pmId");
            String first = text(m, "firstName");
            String last = text(m, "lastName");
            if (id == null || last == null || !seen.add(id)) {
                continue;
            }
            String other = text(m, "otherName");
            StringBuilder full = new StringBuilder();
            for (String part : new String[] {first, other, last}) {
                if (part != null) {
                    full.append(full.isEmpty() ? "" : " ").append(part);
                }
            }
            List<NameInfo> aliases = new ArrayList<>();
            String preferred = text(m, "preferredName");
            if (preferred != null && !preferred.equals(first)) {
                aliases.add(
                        new NameInfo(
                                preferred + " " + last,
                                preferred,
                                last,
                                null,
                                null,
                                NameType.AKA,
                                NameStrength.STRONG,
                                ScriptType.LATIN));
            }
            StringBuilder role = new StringBuilder(house);
            String district = text(m, "electorateName");
            if (district != null && !council) {
                role.append(" for ").append(district);
            }
            String party = text(m, "politicalPartyName");
            if (party != null) {
                role.append("; party: ").append(party);
            }
            for (JsonNode p : m.path("positions")) {
                String position = p.asText("").strip();
                if (!position.isEmpty()) {
                    role.append("; ").append(position);
                }
            }
            out.add(
                    new SanctionedEntity(
                            "au-sa-mp-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.AU_SA_PARLIAMENT,
                            new NameInfo(
                                    full.toString(),
                                    first,
                                    last,
                                    other,
                                    text(m, "title"),
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN),
                            aliases,
                            List.of(),
                            List.of(),
                            List.of("AU"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            council ? "AU-SA-LC" : "AU-SA-HA",
                                            house,
                                            ListSource.AU_SA_PARLIAMENT)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull()) {
            return null;
        }
        String s = v.asText().strip();
        return s.isEmpty() ? null : s;
    }
}
