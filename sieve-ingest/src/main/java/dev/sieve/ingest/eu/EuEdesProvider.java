package dev.sieve.ingest.eu;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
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
import dev.sieve.ingest.StableIds;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Fetches the public cases of the European Commission's Early Detection and Exclusion System
 * (EDES): economic operators excluded from EU funds, or given a financial penalty, whose case the
 * Commission publishes.
 *
 * <p>The EDES page fills its table from a JSON endpoint ({@code /edes/api/cases/paginatedList},
 * POST with the page size), whose answer starts with a guard line against JSON hijacking that is
 * skipped. Each case gives the operator's name and address, its country code, the type of measure,
 * the period, the grounds and a comment. Names join parts with an asterisk ("HAMASHA AHMED*MUSTAPHA
 * HASAN AHMAD"); the parts are read as one name. A name with two parts and no word of a company
 * form is typed as a person, any other as an organisation. Dates are epoch milliseconds at midnight
 * Brussels time. The endpoint gives no case id, so ids are {@code eu-edes-} plus a hash of the
 * name, country and start date. Tagged {@link RiskTopic#DEBARMENT}.
 *
 * @see <a href="https://ec.europa.eu/edes/index#!/cases">EDES: published cases</a>
 */
public final class EuEdesProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://ec.europa.eu/edes/api/cases/paginatedList";
    private static final String QUERY =
            "{\"take\":1000,\"page\":0,\"ecOpName\":null,\"ecOpCountryCode\":null}";
    private static final ZoneId BRUSSELS = ZoneId.of("Europe/Brussels");
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern COMPANY =
            Pattern.compile(
                    "(?i)\\b(S\\.?P\\.?A|S\\.?R\\.?L|LTD|LIMITED|LLC|INC|GMBH|AG|SA|SAS|SARL|BV|NV"
                            + "|DOO|DOOEL|AD|OOD|EOOD|SP\\.? Z ?O\\.?O|COMPANY|CORPORATION|COOPERATIVA"
                            + "|ASSOCIATION|ASSOCIAZIONE|FOUNDATION|FONDAZIONE|INSTITUTE|UNIVERSITY"
                            + "|GROUP|CONSULTING|SERVICES|SOLUTIONS|SOCIETA|SOCIEDAD)\\b");

    /** Creates a provider that reads the EDES cases endpoint. */
    public EuEdesProvider() {
        super(ListSource.EU_EDES, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the cases endpoint
     * @param httpClient the HTTP client to use
     */
    public EuEdesProvider(URI uri, HttpClient httpClient) {
        super(ListSource.EU_EDES, uri, "application/json", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder) {
        return builder.header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(QUERY))
                .build();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        String text = new String(body, StandardCharsets.UTF_8);
        int start = text.indexOf('{');
        JsonNode cases;
        try {
            cases = MAPPER.readTree(start < 0 ? text : text.substring(start)).path("content");
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse EDES cases JSON: " + e.getMessage(), ListSource.EU_EDES, e);
        }
        if (!cases.isArray() || cases.isEmpty()) {
            throw new ListIngestionException(
                    "EDES answer holds no cases; the endpoint changed", ListSource.EU_EDES);
        }
        StableIds ids = new StableIds("eu-edes-");
        List<SanctionedEntity> entities = new ArrayList<>();
        for (JsonNode c : cases) {
            if (c.path("publicDisplay").isBoolean() && !c.path("publicDisplay").asBoolean()) {
                continue;
            }
            String listed = text(c, "ecOpName");
            if (listed == null) {
                continue;
            }
            List<String> parts = new ArrayList<>();
            for (String part : listed.split("\\*")) {
                if (!part.isBlank()) {
                    parts.add(part.strip());
                }
            }
            if (parts.isEmpty()) {
                continue;
            }
            String name = String.join(" ", parts).replaceAll("\\s+", " ");
            boolean person = parts.size() > 1 && !COMPANY.matcher(name).find();
            String country = text(c, "ecOpCountryCode");
            LocalDate from = date(c.path("from"));
            LocalDate to = date(c.path("to"));
            entities.add(
                    entity(
                            ids.next(name, country, from == null ? "" : from.toString()),
                            name,
                            person,
                            c,
                            country,
                            from,
                            to));
        }
        return entities;
    }

    private static SanctionedEntity entity(
            String id,
            String name,
            boolean person,
            JsonNode c,
            String country,
            LocalDate from,
            LocalDate to) {
        String address = text(c, "ecOpAddress");
        List<Address> addresses =
                address == null && country == null
                        ? List.of()
                        : List.of(new Address(null, null, null, null, country, address));
        String type = text(c, "typeLabel");
        String grounds = text(c, "grounds");
        List<String> remarks = new ArrayList<>();
        if (type != null) {
            StringBuilder measure = new StringBuilder("Measure: ").append(type);
            if ("FINANCIAL".equals(text(c, "type")) && c.path("fpAmount").asDouble() > 0) {
                measure.append(" (")
                        .append(c.path("fpAmount").asText())
                        .append(
                                text(c, "fpCurrencyCode") == null
                                        ? ""
                                        : " " + text(c, "fpCurrencyCode"))
                        .append(')');
            }
            remarks.add(measure.toString());
        }
        if (from != null || to != null) {
            remarks.add(
                    "Period: "
                            + (from == null ? "" : from.toString())
                            + " to "
                            + (to == null ? "" : to.toString()));
        }
        if (grounds != null) {
            remarks.add("Grounds: " + grounds);
        }
        String comments = text(c, "comments");
        if (comments != null) {
            remarks.add(comments);
        }
        return new SanctionedEntity(
                id,
                person ? EntityType.INDIVIDUAL : EntityType.ORGANIZATION,
                ListSource.EU_EDES,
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
                addresses,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                null,
                null,
                String.join("\n", remarks),
                grounds == null ? List.of() : List.of(grounds),
                null,
                List.of(
                        new SanctionsProgram(
                                "EU-EDES",
                                "EU Early Detection and Exclusion System: excluded from EU funds",
                                ListSource.EU_EDES)),
                from == null ? null : from.atStartOfDay(BRUSSELS).toInstant(),
                Instant.now(),
                Set.of(RiskTopic.DEBARMENT),
                List.of(),
                List.of());
    }

    private static LocalDate date(JsonNode millis) {
        if (!millis.isNumber()) {
            return null;
        }
        return Instant.ofEpochMilli(millis.asLong()).atZone(BRUSSELS).toLocalDate();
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
