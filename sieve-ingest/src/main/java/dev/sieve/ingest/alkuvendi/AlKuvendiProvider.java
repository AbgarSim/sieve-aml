package dev.sieve.ingest.alkuvendi;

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
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Fetches the members of Albania's parliament, the Kuvendi, from the API behind the Kuvendi's
 * website, as politically exposed persons.
 *
 * <p>The API ({@code /api/Anetaret}) lists the deputies of the current and earlier legislatures
 * with first name, father's name, family name, date and place of birth, party and photo. Each
 * record carries a {@code status}; the 140 records with status {@code 0} are the deputies of the
 * legislature elected in 2025 (the Kuvendi has 140 seats) and are the ones loaded. Dates of birth
 * are written as UTC times of local midnight ({@code 1962-04-15T23:00:00} for 16 April 1962); other
 * times are placeholders and are not read. E-mail addresses are not read. Ids are {@code al-mp-}
 * plus the Kuvendi's record uuid. Tagged {@link RiskTopic#PEP}, so the public site does not publish
 * these records.
 *
 * @see <a href="https://www.parlament.al/">Kuvendi i Shqipërisë</a>
 */
public final class AlKuvendiProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://kuvendiapi.azurewebsites.net/api/Anetaret?$top=1000";
    private static final String CURRENT = "0";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Creates a provider that reads the Kuvendi members API. */
    public AlKuvendiProvider() {
        super(ListSource.AL_KUVENDI, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the members URL
     * @param httpClient the HTTP client to use
     */
    public AlKuvendiProvider(URI uri, HttpClient httpClient) {
        super(ListSource.AL_KUVENDI, uri, "application/json", httpClient, Duration.ofSeconds(90));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        try {
            return parse(MAPPER.readTree(body));
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Kuvendi JSON: " + e.getMessage(), ListSource.AL_KUVENDI, e);
        }
    }

    /**
     * Builds the entities from the members answer.
     *
     * @param root the answer, an array of deputies
     * @return one entity per current deputy
     */
    static List<SanctionedEntity> parse(JsonNode root) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode m : root) {
            String id = text(m, "id");
            String first = text(m, "emer");
            String last = text(m, "mbiemer");
            if (id == null
                    || first == null
                    || last == null
                    || !CURRENT.equals(text(m, "status"))
                    || !seen.add(id)) {
                continue;
            }
            String father = text(m, "atesi");
            if (father != null && father.chars().noneMatch(Character::isLetter)) {
                father = null;
            }
            StringBuilder role = new StringBuilder("Member of the Kuvendi (Albania)");
            String party = text(m, "partia");
            if (party != null) {
                role.append("; party: ").append(party);
            }
            LocalDate born = date(text(m, "ditlindje"));
            String place = text(m, "vendlindje");
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "al-mp-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.AL_KUVENDI,
                            new NameInfo(
                                    first + " " + last,
                                    first,
                                    last,
                                    father,
                                    null,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of("AL"),
                            List.of(),
                            born == null ? List.of() : List.of(born),
                            place == null ? List.of() : List.of(place),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "AL-KUVENDI",
                                            "Member of the Kuvendi of Albania",
                                            ListSource.AL_KUVENDI)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            String photo = text(m, "fotoProfil");
            if (photo != null && photo.startsWith("https://")) {
                entity =
                        entity.withImages(
                                List.of(
                                        new EntityImage(
                                                photo.replace(" ", "%20"),
                                                null,
                                                "https://www.parlament.al/",
                                                "Kuvendi i Shqipërisë",
                                                null)));
            }
            entities.add(entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Kuvendi API answered no current deputies; the API changed",
                    ListSource.AL_KUVENDI);
        }
        return entities;
    }

    /**
     * Reads a date of birth written as the UTC time of local midnight.
     *
     * @param s the value, such as {@code 1962-04-15T23:00:00}
     * @return the date, or {@code null} when the time is not 22:00, 23:00 or midnight
     */
    static LocalDate date(String s) {
        if (s == null || s.length() < 19) {
            return null;
        }
        try {
            LocalDateTime t = LocalDateTime.parse(s.substring(0, 19));
            if (t.getYear() < 1900) {
                return null;
            }
            String time = s.substring(10);
            if (time.equals("T22:00:00") || time.equals("T23:00:00")) {
                return t.toLocalDate().plusDays(1);
            }
            return time.equals("T00:00:00") ? t.toLocalDate() : null;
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
