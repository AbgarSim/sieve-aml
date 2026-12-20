package dev.sieve.ingest.npparl;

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
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the sitting members of the House of Representatives of Nepal from the service behind the
 * House's list of members, as politically exposed persons.
 *
 * <p>The service ({@code hr.parliament.gov.np/api/v1/members?getAllMemberDownload=true}) answers
 * every member the site knows, past ones included, each with an English name, a Nepali name, the
 * kind of member (member, speaker, vice-speaker), the district, the constituency number, the party,
 * whether the member was elected directly or by proportional representation (listed as {@code
 * Indirect}), and the end of the member's term. Only members whose term ends after today are kept.
 * A leading "Dr." goes to the title. Photos and the published date of birth are not read. Ids are
 * {@code np-hr-} plus the service's member id. Tagged {@link RiskTopic#PEP}, so the public site
 * does not publish these records.
 *
 * @see <a href="https://hr.parliament.gov.np/en/members">House of Representatives of Nepal,
 *     members</a>
 */
public final class NpParliamentProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://hr.parliament.gov.np/api/v1/members?getAllMemberDownload=true";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final ZoneId NEPAL = ZoneId.of("Asia/Kathmandu");
    private static final Pattern TITLE = Pattern.compile("^(Dr\\.?)\\s+(.+)$");

    /** Creates a provider that reads the House's list of members. */
    public NpParliamentProvider() {
        super(ListSource.NP_PARLIAMENT, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the list of members
     * @param httpClient the HTTP client to use
     */
    public NpParliamentProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.NP_PARLIAMENT,
                uri,
                "application/json",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        try {
            return parse(MAPPER.readTree(body), LocalDate.now(NEPAL));
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Nepal House of Representatives member JSON: " + e.getMessage(),
                    ListSource.NP_PARLIAMENT,
                    e);
        }
    }

    /**
     * Builds the entities for the members whose term has not ended.
     *
     * @param root the service's answer
     * @param today the date terms are compared with
     * @return one entity per sitting member
     * @throws ListIngestionException if no member is sitting
     */
    static List<SanctionedEntity> parse(JsonNode root, LocalDate today)
            throws ListIngestionException {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode m : root.path("data")) {
            String end = text(m, "tenure_end_date");
            LocalDate ends;
            try {
                ends = end.isEmpty() ? null : LocalDate.parse(end);
            } catch (DateTimeParseException e) {
                ends = null;
            }
            String name = text(m, "name");
            if (ends == null || !ends.isAfter(today) || name.isEmpty()) {
                continue;
            }
            String id = "np-hr-" + text(m, "id");
            if (!seen.add(id)) {
                continue;
            }
            String title = null;
            Matcher t = TITLE.matcher(name);
            if (t.matches()) {
                title = t.group(1);
                name = t.group(2).strip();
            }
            List<NameInfo> aliases = new ArrayList<>();
            for (JsonNode tr : m.path("parliament_member_translations")) {
                String local = text(tr, "name");
                if ("np".equals(text(tr, "locale")) && !local.isEmpty()) {
                    aliases.add(
                            new NameInfo(
                                    local,
                                    null,
                                    null,
                                    null,
                                    null,
                                    NameType.AKA,
                                    NameStrength.STRONG,
                                    ScriptType.OTHER));
                }
            }
            entities.add(
                    new SanctionedEntity(
                            id,
                            EntityType.INDIVIDUAL,
                            ListSource.NP_PARLIAMENT,
                            new NameInfo(
                                    name,
                                    null,
                                    null,
                                    null,
                                    title,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN),
                            aliases,
                            List.of(),
                            List.of(),
                            List.of("NP"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role(m),
                            List.of(
                                    new SanctionsProgram(
                                            "NP-HR",
                                            "Member of the House of Representatives of Nepal",
                                            ListSource.NP_PARLIAMENT)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Nepal House of Representatives list had no sitting members; the service"
                            + " changed",
                    ListSource.NP_PARLIAMENT);
        }
        return entities;
    }

    private static String role(JsonNode m) {
        String district = text(m.path("district"), "name_en");
        String area = text(m, "election_area_no");
        String party = text(m.path("political_party"), "party_name_en");
        String election = text(m.path("election_type"), "election_type_en");
        String designation = text(m, "designation");
        StringBuilder role =
                new StringBuilder(
                        switch (text(m, "member_type")) {
                            case "speaker" -> "Speaker of the House of Representatives of Nepal";
                            case "vicespeaker" ->
                                    "Deputy Speaker of the House of Representatives of Nepal";
                            default -> "Member of the House of Representatives of Nepal";
                        });
        if ("Direct".equalsIgnoreCase(election) && !district.isEmpty()) {
            role.append(", elected for ").append(district);
            if (!area.isEmpty() && !area.equals("0")) {
                role.append('-').append(area);
            }
        } else if ("Indirect".equalsIgnoreCase(election)) {
            role.append(", elected by proportional representation");
            if (!district.isEmpty()) {
                role.append(" (").append(district).append(')');
            }
        }
        if ("member".equals(text(m, "member_type"))
                && !designation.isEmpty()
                && !designation.equals("null")) {
            role.append("; ").append(designation);
        }
        if (!party.isEmpty()) {
            role.append("; ").append(party);
        }
        return role.toString();
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.path(field);
        return v.isNull() || v.isMissingNode() ? "" : v.asText().strip();
    }
}
