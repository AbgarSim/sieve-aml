package dev.sieve.ingest.meskupstina;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityImage;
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
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the members of the Parliament of Montenegro (Skupština Crne Gore) from the Parliament's
 * website API, as politically exposed persons.
 *
 * <p>The API ({@code api.skupstina.me/v1/parliament-members}) lists the members of the current
 * convocation, with name, electoral list, party, parliamentary club, functions in the Parliament,
 * date and place of birth and photo, in Montenegrin. Members whose term has ended ({@code
 * term_expired}) are listed too and are loaded as former members. Dates of birth are free text
 * ("24. decembar 1975.", "29. 10. 1988."); a year alone is not read. Telephone numbers, e-mail and
 * office addresses are not read. Ids are {@code me-mp-} plus the Parliament's member id. Tagged
 * {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://www.skupstina.me/">Skupština Crne Gore</a>
 */
public final class MeSkupstinaProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://api.skupstina.me/v1/parliament-members?limit=500&extended_fields=translation,"
                    + "image,political_party.translation,parliamentary_group.translation";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern DAY_MONTH_YEAR =
            Pattern.compile("(\\d{1,2})\\.\\s*(\\d{1,2}\\.|[a-zčćšžđ]+)\\s*(\\d{4})");
    private static final List<String> MONTHS =
            List.of(
                    "jan", "feb", "mar", "apr", "maj", "jun", "jul", "avg", "sep", "okt", "nov",
                    "dec");

    /** Creates a provider that reads the Parliament of Montenegro members API. */
    public MeSkupstinaProvider() {
        super(ListSource.ME_SKUPSTINA, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the members URL
     * @param httpClient the HTTP client to use
     */
    public MeSkupstinaProvider(URI uri, HttpClient httpClient) {
        super(ListSource.ME_SKUPSTINA, uri, "application/json", httpClient, Duration.ofSeconds(90));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        try {
            return parse(MAPPER.readTree(body));
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Skupština JSON: " + e.getMessage(),
                    ListSource.ME_SKUPSTINA,
                    e);
        }
    }

    /**
     * Builds the entities from the members answer.
     *
     * @param root the answer, with the members under {@code data.data}
     * @return one entity per member
     */
    static List<SanctionedEntity> parse(JsonNode root) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode m : root.path("data").path("data")) {
            String id = text(m, "id");
            JsonNode t = m.path("translation");
            String name = text(t, "name");
            if (id == null || name == null || !seen.add(id)) {
                continue;
            }
            boolean former = m.path("term_expired").asInt(0) == 1;
            String title =
                    m.path("president").asInt(0) == 1
                            ? "President of the Parliament of Montenegro"
                            : m.path("vice_president").asInt(0) == 1
                                    ? "Vice-President of the Parliament of Montenegro"
                                    : "Member of the Parliament of Montenegro";
            StringBuilder role = new StringBuilder();
            if (former) {
                role.append("Former ")
                        .append(title.substring(0, 1).toLowerCase(Locale.ROOT))
                        .append(title.substring(1));
            } else {
                role.append(title);
            }
            String list = text(t, "electoral_list");
            if (list != null) {
                role.append("; electoral list: ").append(list);
            }
            String party = text(m.path("political_party").path("translation"), "name");
            if (party != null) {
                role.append("; party: ").append(party);
            }
            String club = text(m.path("parliamentary_group").path("translation"), "name");
            if (club != null) {
                role.append("; ").append(club);
            }
            LocalDate born = date(text(t, "date_of_birth"));
            String place = text(t, "place_of_birth");
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "me-mp-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.ME_SKUPSTINA,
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
                            List.of("ME"),
                            List.of(),
                            born == null ? List.of() : List.of(born),
                            place == null ? List.of() : List.of(place),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "ME-SKUPSTINA",
                                            "Member of the Parliament of Montenegro",
                                            ListSource.ME_SKUPSTINA)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            String photo = text(m.path("image"), "filename");
            if (photo != null && photo.startsWith("https://")) {
                entity =
                        entity.withImages(
                                List.of(
                                        new EntityImage(
                                                photo,
                                                null,
                                                "https://www.skupstina.me/",
                                                "Skupština Crne Gore",
                                                null)));
            }
            entities.add(entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Skupština API answered no members; the API changed", ListSource.ME_SKUPSTINA);
        }
        return entities;
    }

    /**
     * Reads a date of birth written in Montenegrin.
     *
     * @param s the text, such as {@code 24. decembar 1975.} or {@code 29. 10. 1988.}
     * @return the date, or {@code null} when the text has no day and month
     */
    static LocalDate date(String s) {
        if (s == null) {
            return null;
        }
        Matcher m = DAY_MONTH_YEAR.matcher(s.toLowerCase(Locale.ROOT));
        if (!m.find()) {
            return null;
        }
        String month = m.group(2);
        int monthNumber;
        if (month.endsWith(".")) {
            monthNumber = Integer.parseInt(month.substring(0, month.length() - 1));
        } else {
            monthNumber = month.length() < 3 ? 0 : MONTHS.indexOf(month.substring(0, 3)) + 1;
        }
        try {
            return LocalDate.of(
                    Integer.parseInt(m.group(3)), monthNumber, Integer.parseInt(m.group(1)));
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull() || v.isContainerNode()) {
            return null;
        }
        String s = v.asText().strip().replaceAll("\\s+", " ");
        return s.isEmpty() ? null : s;
    }
}
