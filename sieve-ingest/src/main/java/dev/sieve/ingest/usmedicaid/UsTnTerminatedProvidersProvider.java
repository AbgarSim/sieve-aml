package dev.sieve.ingest.usmedicaid;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.core.model.ScriptType;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.StableIds;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Fetches the TennCare Terminated Providers List: people and businesses the Tennessee Division of
 * TennCare has terminated from its Medicaid program.
 *
 * <p>TennCare's program-integrity page draws the list from a JSON feed of its data table: each row
 * has a last name (or a business name, with the first name left empty), first name, NPI ("N/A" when
 * there is none), effective date and reason. Rows with a first name are people; the rest are
 * businesses. Ids are {@code us-tn-med-} plus a hash of the name, NPI and date. Records are tagged
 * {@link RiskTopic#DEBARMENT}.
 *
 * @see <a href="https://www.tn.gov/tenncare/fraud-and-abuse/program-integrity.html">TennCare:
 *     program integrity</a>
 */
public final class UsTnTerminatedProvidersProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.tn.gov/tenncare/fraud-and-abuse/program-integrity/_jcr_content/content/"
                    + "tn_accordion/parsys_terminated_providerlist/tn_complex_datatable"
                    + ".tablejson.json";
    private static final String PROGRAM = "US-TN-TENNCARE-TERMINATION";
    private static final DateTimeFormatter US_DATE = DateTimeFormatter.ofPattern("M/d/yyyy");

    /** Creates a provider that reads TennCare's terminated-providers feed. */
    public UsTnTerminatedProvidersProvider() {
        super(ListSource.US_TN_TERMINATED_PROVIDERS, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the feed URL
     * @param httpClient the HTTP client to use
     */
    public UsTnTerminatedProvidersProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.US_TN_TERMINATED_PROVIDERS,
                uri,
                "application/json",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        JsonNode data;
        try {
            data = new ObjectMapper().readTree(body).path("data");
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to read TennCare terminated providers: " + e.getMessage(),
                    ListSource.US_TN_TERMINATED_PROVIDERS,
                    e);
        }
        if (!data.isArray()) {
            throw new ListIngestionException(
                    "TennCare terminated providers feed has no data array; the feed changed",
                    ListSource.US_TN_TERMINATED_PROVIDERS);
        }
        StableIds ids = new StableIds("us-tn-med-");
        Instant now = Instant.now();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode row : data) {
            String last = text(row, "Last Name");
            if (last == null) {
                continue;
            }
            String first = text(row, "First Name");
            String npi = text(row, "NPI");
            if (npi != null && npi.equalsIgnoreCase("N/A")) {
                npi = null;
            }
            String dateText = text(row, "Effective Date");
            LocalDate date = date(dateText);
            String reason = text(row, "Reason");
            NameInfo name =
                    first == null
                            ? new NameInfo(
                                    last,
                                    null,
                                    null,
                                    null,
                                    null,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN)
                            : new NameInfo(
                                    first + " " + last,
                                    first,
                                    last,
                                    null,
                                    null,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN);
            List<Identifier> identifiers =
                    npi == null
                            ? List.of()
                            : List.of(
                                    new Identifier(
                                            IdentifierType.OTHER,
                                            npi,
                                            "US",
                                            "National Provider Identifier (NPI)"));
            StringBuilder remarks = new StringBuilder("Terminated by TennCare");
            if (date != null) {
                remarks.append(" from ").append(date);
            }
            if (reason != null) {
                remarks.append("; reason: ").append(reason);
            }
            entities.add(
                    new SanctionedEntity(
                            ids.next(name.fullName(), npi, dateText),
                            first == null ? EntityType.ENTITY : EntityType.INDIVIDUAL,
                            ListSource.US_TN_TERMINATED_PROVIDERS,
                            name,
                            List.of(),
                            List.of(),
                            identifiers,
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of(),
                            remarks.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            PROGRAM,
                                            "TennCare terminated provider",
                                            ListSource.US_TN_TERMINATED_PROVIDERS)),
                            date == null ? null : date.atStartOfDay(ZoneOffset.UTC).toInstant(),
                            now,
                            Set.of(RiskTopic.DEBARMENT),
                            List.of()));
        }
        return entities;
    }

    private static String text(JsonNode row, String field) {
        String value = row.path(field).asText("").replace('\u00a0', ' ').strip();
        return value.isEmpty() ? null : value.replaceAll("\\s+", " ");
    }

    /** Reads "10/30/2015"; returns {@code null} for anything else. */
    static LocalDate date(String text) {
        if (text == null) {
            return null;
        }
        try {
            return LocalDate.parse(text, US_DATE);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
