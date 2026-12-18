package dev.sieve.ingest.nltk;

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
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Fetches the sitting members of the Dutch House of Representatives (Tweede Kamer) from the House's
 * open data service (Gegevensmagazijn), as politically exposed persons.
 *
 * <p>The OData query reads the current seat assignments ({@code FractieZetelPersoon} with no end
 * date) with each member's person record expanded: given names, name in use, family name with its
 * prefix, gender, date and place of birth. Ids are {@code nl-mp-} plus the person number. Tagged
 * {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://opendata.tweedekamer.nl/">Tweede Kamer open data</a>
 */
public final class NlTweedeKamerProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://gegevensmagazijn.tweedekamer.nl/OData/v4/2.0/FractieZetelPersoon"
                    + "?$filter=TotEnMet%20eq%20null%20and%20Verwijderd%20eq%20false"
                    + "&$expand=Persoon,FractieZetel($expand=Fractie)";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Creates a provider that reads the Tweede Kamer open data service. */
    public NlTweedeKamerProvider() {
        super(ListSource.NL_TWEEDE_KAMER, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the seat query
     * @param httpClient the HTTP client to use
     */
    public NlTweedeKamerProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.NL_TWEEDE_KAMER,
                uri,
                "application/json",
                httpClient,
                Duration.ofSeconds(90));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        try {
            return parse(MAPPER.readTree(body));
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse Tweede Kamer JSON: " + e.getMessage(),
                    ListSource.NL_TWEEDE_KAMER,
                    e);
        }
    }

    /**
     * Builds the entities from the OData answer.
     *
     * @param root the parsed answer
     * @return one entity per sitting member
     */
    static List<SanctionedEntity> parse(JsonNode root) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode seat : root.path("value")) {
            JsonNode p = seat.path("Persoon");
            String number = text(p, "Nummer");
            String family = text(p, "Achternaam");
            if (number == null || family == null || !seen.add(number)) {
                continue;
            }
            String prefix = text(p, "Tussenvoegsel");
            String surname = prefix == null ? family : prefix + " " + family;
            String called = text(p, "Roepnaam");
            String givenNames = text(p, "Voornamen");
            String first = called != null ? called : givenNames;
            String primary = first == null ? surname : first + " " + surname;
            List<NameInfo> aliases = new ArrayList<>();
            if (givenNames != null && !givenNames.equals(first)) {
                aliases.add(name(givenNames + " " + surname, givenNames, surname, NameType.AKA));
            }
            LocalDate born = date(text(p, "Geboortedatum"));
            String place = text(p, "Geboorteplaats");
            String country = text(p, "Geboorteland");
            if (place != null && country != null) {
                place = place + ", " + country;
            }
            StringBuilder role =
                    new StringBuilder("Member of the House of Representatives of the Netherlands");
            String party = text(seat.path("FractieZetel").path("Fractie"), "NaamNL");
            if (party == null) {
                party = text(seat.path("FractieZetel").path("Fractie"), "Afkorting");
            }
            if (party != null) {
                role.append("; group: ").append(party);
            }
            LocalDate since = date(text(seat, "Van"));
            if (since != null) {
                role.append("; seat since ").append(since);
            }
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "nl-mp-" + number,
                            EntityType.INDIVIDUAL,
                            ListSource.NL_TWEEDE_KAMER,
                            name(primary, first, surname, NameType.PRIMARY),
                            aliases,
                            List.of(),
                            List.of(),
                            List.of("NL"),
                            List.of(),
                            born == null ? List.of() : List.of(born),
                            place == null ? List.of() : List.of(place),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "NL-TWEEDE-KAMER",
                                            "Member of the House of Representatives of the"
                                                    + " Netherlands",
                                            ListSource.NL_TWEEDE_KAMER)),
                            since == null ? null : since.atStartOfDay(ZoneOffset.UTC).toInstant(),
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            String gender = text(p, "Geslacht");
            entities.add(
                    "man".equalsIgnoreCase(gender)
                            ? entity.withGender(Gender.MALE)
                            : "vrouw".equalsIgnoreCase(gender)
                                    ? entity.withGender(Gender.FEMALE)
                                    : entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Tweede Kamer open data answered no members; the service changed",
                    ListSource.NL_TWEEDE_KAMER);
        }
        return entities;
    }

    private static NameInfo name(String full, String given, String family, NameType type) {
        return new NameInfo(
                full, given, family, null, null, type, NameStrength.STRONG, ScriptType.LATIN);
    }

    private static LocalDate date(String s) {
        if (s == null || s.length() < 10) {
            return null;
        }
        try {
            return LocalDate.parse(s.substring(0, 10));
        } catch (DateTimeException e) {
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
