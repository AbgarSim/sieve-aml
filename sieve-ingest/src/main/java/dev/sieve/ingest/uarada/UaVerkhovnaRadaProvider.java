package dev.sieve.ingest.uarada;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Gender;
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
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Fetches the members of the Verkhovna Rada of Ukraine (the 9th convocation) from the Rada's open
 * data portal, as politically exposed persons.
 *
 * <p>The file {@code mps09-data.json} lists every deputy of the convocation with the full name in
 * Ukrainian (family name, given name, patronymic), date of birth, gender, electoral district or
 * party list, nominating party and the start and, for those who left, the end of the mandate. The
 * provider keeps sitting deputies and those who left less than five years ago. Ids are {@code
 * ua-mp-} plus the Rada's person id. Tagged {@link RiskTopic#PEP}, so the public site does not
 * publish these records.
 *
 * @see <a href="https://data.rada.gov.ua/open/data/mps-skl9">Verkhovna Rada open data: deputies of
 *     the 9th convocation</a>
 */
public final class UaVerkhovnaRadaProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://data.rada.gov.ua/ogd/mps/skl9/mps09-data.json";
    private static final int KEEP_YEARS = 5;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Creates a provider that reads the Verkhovna Rada open data file. */
    public UaVerkhovnaRadaProvider() {
        super(ListSource.UA_VERKHOVNA_RADA, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the deputies file
     * @param httpClient the HTTP client to use
     */
    public UaVerkhovnaRadaProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.UA_VERKHOVNA_RADA,
                uri,
                "application/json",
                httpClient,
                Duration.ofSeconds(90));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        JsonNode root;
        try {
            root = MAPPER.readTree(body);
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Verkhovna Rada JSON: " + e.getMessage(),
                    ListSource.UA_VERKHOVNA_RADA,
                    e);
        }
        return parse(root, LocalDate.now(ZoneOffset.UTC));
    }

    /**
     * Builds the entities from the deputies file.
     *
     * @param root the parsed file, a JSON array of deputies
     * @param today the day to measure the five years from
     * @return one entity per sitting or recently departed deputy
     */
    static List<SanctionedEntity> parse(JsonNode root, LocalDate today) {
        LocalDate cutoff = today.minusYears(KEEP_YEARS);
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode m : root) {
            String id = text(m, "id");
            String full = text(m, "full_name");
            if (id == null || full == null || !seen.add(id)) {
                continue;
            }
            LocalDate end = date(text(m, "date_end"));
            if (end != null && end.isBefore(cutoff)) {
                continue;
            }
            LocalDate start = date(text(m, "date_begin"));
            LocalDate born = date(text(m, "birthday"));
            String given = text(m, "first_name");
            String family = text(m, "last_name");
            String patronymic = text(m, "second_name");
            List<NameInfo> aliases = new ArrayList<>();
            if (given != null && family != null) {
                String natural =
                        given + (patronymic == null ? "" : " " + patronymic) + " " + family;
                if (!natural.equals(full)) {
                    aliases.add(name(natural, given, family, patronymic, NameType.AKA));
                }
            }
            StringBuilder role =
                    new StringBuilder("Member of the Verkhovna Rada of Ukraine (9th convocation)");
            String district = text(m, "district_text");
            if (district != null) {
                role.append("; ").append(district);
            }
            String party = text(m, "party_name");
            if (party != null) {
                role.append("; party: ").append(party);
            }
            if (start != null) {
                role.append("; since ").append(start);
            }
            if (end != null) {
                role.append("; until ").append(end);
            }
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "ua-mp-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.UA_VERKHOVNA_RADA,
                            name(full, given, family, patronymic, NameType.PRIMARY),
                            aliases,
                            List.of(),
                            List.of(),
                            List.of("UA"),
                            List.of(),
                            born == null ? List.of() : List.of(born),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "UA-VERKHOVNA-RADA",
                                            "Member of the Verkhovna Rada of Ukraine",
                                            ListSource.UA_VERKHOVNA_RADA)),
                            start == null ? null : start.atStartOfDay(ZoneOffset.UTC).toInstant(),
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            int gender = m.path("gender").asInt(0);
            entities.add(
                    gender == 1
                            ? entity.withGender(Gender.MALE)
                            : gender == 2 ? entity.withGender(Gender.FEMALE) : entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Verkhovna Rada open data answered no deputies; the file changed",
                    ListSource.UA_VERKHOVNA_RADA);
        }
        return entities;
    }

    private static NameInfo name(
            String full, String given, String family, String patronymic, NameType type) {
        return new NameInfo(
                full,
                given,
                family,
                patronymic,
                null,
                type,
                NameStrength.STRONG,
                ScriptType.CYRILLIC);
    }

    private static LocalDate date(String s) {
        if (s == null || s.length() < 10) {
            return null;
        }
        try {
            return LocalDate.parse(s.substring(0, 10));
        } catch (DateTimeParseException e) {
            return null;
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
