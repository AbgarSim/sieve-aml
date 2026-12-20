package dev.sieve.ingest.aunsw;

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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the members of both houses of the Parliament of New South Wales from the search service
 * behind the Parliament's list of current members, as politically exposed persons.
 *
 * <p>The search ({@code search.parliament.nsw.gov.au/s/search.json}, collection {@code
 * pon1~sp-members}, profile {@code members-current}) returns one result per sitting member with
 * name, surname, house, electorate (Legislative Assembly only), party and current ministries or
 * shadow ministries. The provider asks for those fields only, so the photos the full answer embeds
 * are not downloaded. Ids are {@code au-nsw-mp-} plus the member id in the member's page address.
 * Tagged {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a
 *     href="https://www.parliament.nsw.gov.au/members-and-electorates/members-and-ministers/all-members">Parliament
 *     of New South Wales, current members</a>
 */
public final class AuNswParliamentProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://search.parliament.nsw.gov.au/s/search.json?collection=pon1~sp-members"
                    + "&profile=members-current&num_ranks=500&query=!null"
                    + "&SF=%5BhouseName,memberName,electorate,party,currentMinistries%5D";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern MEMBER_ID = Pattern.compile("[?&]memberId=(\\d+)");

    /** Creates a provider that reads the Parliament's member search. */
    public AuNswParliamentProvider() {
        super(ListSource.AU_NSW_PARLIAMENT, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the search URL
     * @param httpClient the HTTP client to use
     */
    public AuNswParliamentProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.AU_NSW_PARLIAMENT,
                uri,
                "application/json",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        try {
            return parse(MAPPER.readTree(body));
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse NSW Parliament member search JSON: " + e.getMessage(),
                    ListSource.AU_NSW_PARLIAMENT,
                    e);
        }
    }

    /**
     * Builds the entities from the search answer.
     *
     * @param root the search answer
     * @return one entity per sitting member
     * @throws ListIngestionException if the answer holds no member
     */
    static List<SanctionedEntity> parse(JsonNode root) throws ListIngestionException {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode r : root.path("response").path("resultPacket").path("results")) {
            JsonNode meta = r.path("listMetadata");
            String name = first(meta, "memberName");
            Matcher id = MEMBER_ID.matcher(r.path("liveUrl").asText(""));
            if (name == null || !id.find() || !seen.add(id.group(1))) {
                continue;
            }
            String family = text(r, "title");
            String given = null;
            if (family != null && name.endsWith(" " + family)) {
                given = name.substring(0, name.length() - family.length()).strip();
            } else {
                family = null;
            }
            String house = first(meta, "houseName");
            boolean council = "Legislative Council".equalsIgnoreCase(house);
            StringBuilder role =
                    new StringBuilder(
                            council
                                    ? "Member of the New South Wales Legislative Council"
                                    : "Member of the New South Wales Legislative Assembly");
            String electorate = first(meta, "electorate");
            if (electorate != null && !council) {
                role.append(" for ").append(electorate);
            }
            String party = first(meta, "party");
            if (party != null) {
                role.append("; party: ").append(party);
            }
            List<String> offices = new ArrayList<>();
            for (JsonNode o : meta.path("currentMinistries")) {
                String office = o.asText("").strip();
                if (!office.isEmpty()) {
                    offices.add(office);
                }
            }
            if (!offices.isEmpty()) {
                role.append("; ").append(String.join("; ", offices));
            }
            entities.add(
                    new SanctionedEntity(
                            "au-nsw-mp-" + id.group(1),
                            EntityType.INDIVIDUAL,
                            ListSource.AU_NSW_PARLIAMENT,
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
                            List.of("AU"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            council ? "AU-NSW-LC" : "AU-NSW-LA",
                                            council
                                                    ? "Member of the New South Wales Legislative"
                                                            + " Council"
                                                    : "Member of the New South Wales Legislative"
                                                            + " Assembly",
                                            ListSource.AU_NSW_PARLIAMENT)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "NSW Parliament member search had no members; the search changed",
                    ListSource.AU_NSW_PARLIAMENT);
        }
        return entities;
    }

    private static String first(JsonNode meta, String field) {
        JsonNode v = meta.path(field);
        if (v.isArray()) {
            v = v.path(0);
        }
        String s = v.asText("").strip();
        return s.isEmpty() ? null : s;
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
