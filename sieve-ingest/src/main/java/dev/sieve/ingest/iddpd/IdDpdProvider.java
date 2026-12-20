package dev.sieve.ingest.iddpd;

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
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Fetches the members of Indonesia's Regional Representative Council (Dewan Perwakilan Daerah, DPD)
 * from the public member profile API of the DPD, as politically exposed persons.
 *
 * <p>The API answers one array with every member of the current and earlier terms since 2004: name
 * with academic and religious titles, place and date of birth, and the terms served, each with its
 * years and the province represented. Titles before the name (separated from it by two spaces) and
 * after it (after the first comma) are dropped from the name. Dates of birth are UTC times; the
 * date is read in Western Indonesia Time (UTC+7), which gives the dates the members' own
 * biographies state. Records without a name are skipped. The gender code, religion, e-mail and
 * social media fields are not read, and the photo paths are relative to a host the API does not
 * name, so photos are not kept. Some members have more than one record; each record is loaded. Ids
 * are {@code id-dpd-} plus the API's member id. Tagged {@link RiskTopic#PEP}, so the public site
 * does not publish these records.
 *
 * @see <a href="https://www.dpd.go.id/">Dewan Perwakilan Daerah Republik Indonesia</a>
 */
public final class IdDpdProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://service.dpd.go.id/anggota/api/v1/member/public/profile";
    private static final ZoneOffset WIB = ZoneOffset.ofHours(7);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Creates a provider that reads the DPD member profile API. */
    public IdDpdProvider() {
        super(ListSource.ID_DPD, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the member profile URL
     * @param httpClient the HTTP client to use
     */
    public IdDpdProvider(URI uri, HttpClient httpClient) {
        super(ListSource.ID_DPD, uri, "application/json", httpClient, Duration.ofSeconds(120));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        try {
            return parse(MAPPER.readTree(body));
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse DPD JSON: " + e.getMessage(), ListSource.ID_DPD, e);
        }
    }

    /**
     * Builds the entities from the member profile answer.
     *
     * @param root the answer, an array of members
     * @return one entity per named member record
     */
    static List<SanctionedEntity> parse(JsonNode root) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode m : root) {
            String id = text(m, "id");
            String name = name(text(m, "fullName"));
            if (id == null || name == null || !seen.add(id)) {
                continue;
            }
            List<JsonNode> periods = new ArrayList<>();
            m.path("memberPeriods").forEach(periods::add);
            periods.sort(
                    Comparator.comparingInt(
                                    (JsonNode p) -> p.path("period").path("startYear").asInt(0))
                            .reversed());
            StringBuilder role =
                    new StringBuilder("Member of the Regional Representative Council of Indonesia");
            List<String> terms = new ArrayList<>();
            for (JsonNode p : periods) {
                String start = text(p.path("period"), "startYear");
                String end = text(p.path("period"), "endYear");
                if (start == null || end == null) {
                    continue;
                }
                String province = text(p.path("region"), "name");
                terms.add(start + "-" + end + (province == null ? "" : " (" + province + ")"));
            }
            if (!terms.isEmpty()) {
                role.append("; terms: ").append(String.join(", ", terms));
            }
            LocalDate born = date(text(m, "dateOfBirth"));
            String place = text(m, "placeOfBirth");
            entities.add(
                    new SanctionedEntity(
                            "id-dpd-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.ID_DPD,
                            new NameInfo(
                                    name,
                                    null,
                                    null,
                                    null,
                                    null,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of("ID"),
                            List.of(),
                            born == null ? List.of() : List.of(born),
                            place == null ? List.of() : List.of(place),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "ID-DPD",
                                            "Member of the Regional Representative Council of"
                                                    + " Indonesia",
                                            ListSource.ID_DPD)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "DPD member API answered no members; the API changed", ListSource.ID_DPD);
        }
        return entities;
    }

    /**
     * Drops the titles around a member's name.
     *
     * @param full the name as published, such as {@code Dra. Ir. Hj. ENI SUMARNI, M.Kes.}
     * @return the name, such as {@code ENI SUMARNI}, or {@code null} when nothing is left
     */
    static String name(String full) {
        if (full == null) {
            return null;
        }
        String s = full;
        int gap = s.indexOf("  ");
        if (gap >= 0) {
            s = s.substring(gap + 2);
        }
        int comma = s.indexOf(',');
        if (comma >= 0) {
            s = s.substring(0, comma);
        }
        s = s.strip().replaceAll("\\s+", " ");
        return s.isEmpty() ? null : s;
    }

    /**
     * Reads a date of birth written as a UTC time.
     *
     * @param s the value, such as {@code 1952-05-19T17:38:52.002+00:00}
     * @return the date in Western Indonesia Time, or {@code null} when it cannot be read
     */
    static LocalDate date(String s) {
        if (s == null) {
            return null;
        }
        try {
            LocalDate d = OffsetDateTime.parse(s).withOffsetSameInstant(WIB).toLocalDate();
            return d.getYear() < 1900 ? null : d;
        } catch (DateTimeException e) {
            return null;
        }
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
