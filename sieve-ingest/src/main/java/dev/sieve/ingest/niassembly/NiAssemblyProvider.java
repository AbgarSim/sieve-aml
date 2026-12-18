package dev.sieve.ingest.niassembly;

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
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Fetches the members of the Northern Ireland Assembly (MLAs) from the Assembly's open data
 * service, as politically exposed persons.
 *
 * <p>The service ({@code members.asmx/GetAllCurrentMembers_JSON}) lists the sitting members with
 * name, title, party and constituency. It carries no date of birth. Photo links are not read. Ids
 * are {@code ni-mla-} plus the Assembly's person id. Tagged {@link RiskTopic#PEP}, so the public
 * site does not publish these records.
 *
 * @see <a href="https://data.niassembly.gov.uk/">Northern Ireland Assembly open data</a>
 */
public final class NiAssemblyProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://data.niassembly.gov.uk/members.asmx/GetAllCurrentMembers_JSON";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Creates a provider that reads the Assembly open data service. */
    public NiAssemblyProvider() {
        super(ListSource.NI_ASSEMBLY, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the current members URL
     * @param httpClient the HTTP client to use
     */
    public NiAssemblyProvider(URI uri, HttpClient httpClient) {
        super(ListSource.NI_ASSEMBLY, uri, "application/json", httpClient, Duration.ofSeconds(90));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        try {
            return parse(MAPPER.readTree(body));
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Northern Ireland Assembly JSON: " + e.getMessage(),
                    ListSource.NI_ASSEMBLY,
                    e);
        }
    }

    /**
     * Builds the entities from the current members answer.
     *
     * @param root the answer, with the members under {@code AllMembersList.Member}
     * @return one entity per member
     */
    static List<SanctionedEntity> parse(JsonNode root) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode m : root.path("AllMembersList").path("Member")) {
            String id = text(m, "PersonId");
            String first = text(m, "MemberFirstName");
            String last = text(m, "MemberLastName");
            if (id == null || first == null || last == null || !seen.add(id)) {
                continue;
            }
            StringBuilder role = new StringBuilder("Member of the Legislative Assembly");
            String constituency = text(m, "ConstituencyName");
            if (constituency != null) {
                role.append(" for ").append(constituency);
            }
            role.append(" (Northern Ireland)");
            String party = text(m, "PartyName");
            if (party != null) {
                role.append("; party: ").append(party);
            }
            entities.add(
                    new SanctionedEntity(
                            "ni-mla-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.NI_ASSEMBLY,
                            new NameInfo(
                                    first + " " + last,
                                    first,
                                    last,
                                    null,
                                    text(m, "MemberPrefix"),
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of("GB"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "NI-ASSEMBLY",
                                            "Member of the Northern Ireland Assembly",
                                            ListSource.NI_ASSEMBLY)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Northern Ireland Assembly answered no members; the service changed",
                    ListSource.NI_ASSEMBLY);
        }
        return entities;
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
