package dev.sieve.ingest.ukpsc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Looks up the current owners of one UK company through the Companies House public data API: the
 * register of people with significant control for that company. Both servers use it to add a
 * company's registered owners to an onboarding scan, so that a customer's real owners are screened
 * and not only the ones it declares.
 *
 * <p>The API is free but needs a key (create one at developer.company-information.service.gov.uk)
 * and allows 600 requests per five minutes. Set it in {@value #API_KEY_ENV}.
 *
 * @see <a href="https://developer.company-information.service.gov.uk/">Companies House API</a>
 */
public final class CompaniesHouseOwnerLookup {

    /** Environment variable holding the Companies House API key. */
    public static final String API_KEY_ENV = "SIEVE_COMPANIES_HOUSE_API_KEY";

    static final URI DEFAULT_API = URI.create("https://api.company-information.service.gov.uk/");

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern NUMBER = Pattern.compile("[A-Z]{0,2}\\d{1,8}");

    private final String authorization;
    private final URI api;
    private final HttpClient client;

    /**
     * Creates a lookup.
     *
     * @param apiKey the Companies House API key
     * @param api the API's base address
     * @param client the HTTP client
     */
    public CompaniesHouseOwnerLookup(String apiKey, URI api, HttpClient client) {
        Objects.requireNonNull(apiKey, "apiKey must not be null");
        this.authorization =
                "Basic "
                        + Base64.getEncoder()
                                .encodeToString((apiKey + ":").getBytes(StandardCharsets.UTF_8));
        this.api = Objects.requireNonNull(api, "api must not be null");
        this.client = Objects.requireNonNull(client, "client must not be null");
    }

    /**
     * The lookup configured by {@value #API_KEY_ENV}, empty when the key is not set.
     *
     * @return the lookup, or empty
     */
    public static Optional<CompaniesHouseOwnerLookup> fromEnvironment() {
        String key = System.getenv(API_KEY_ENV);
        if (key == null || key.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(
                new CompaniesHouseOwnerLookup(
                        key.strip(),
                        DEFAULT_API,
                        HttpClient.newBuilder()
                                .connectTimeout(Duration.ofSeconds(10))
                                .followRedirects(HttpClient.Redirect.NORMAL)
                                .build()));
    }

    /**
     * A company number as the register writes it: upper case, padded to eight characters.
     *
     * @param number the number as given, such as "sc12345" or "6527449"
     * @return the number, or empty when it is not a UK company number
     */
    public static Optional<String> normalize(String number) {
        if (number == null) {
            return Optional.empty();
        }
        String compact = number.strip().toUpperCase(Locale.ROOT).replaceAll("[\\s.-]", "");
        return NUMBER.matcher(compact).matches()
                ? Optional.of(PscLinkFinder.pad(compact))
                : Optional.empty();
    }

    /**
     * The company's current owners.
     *
     * @param companyNumber the company number, normalized
     * @return the owners in the register's order; empty when the register names none
     * @throws IOException if the company is unknown or the API cannot be reached
     * @throws InterruptedException if interrupted
     */
    public List<RegisteredOwner> owners(String companyNumber)
            throws IOException, InterruptedException {
        URI uri =
                api.resolve(
                        "company/"
                                + URLEncoder.encode(companyNumber, StandardCharsets.UTF_8)
                                + "/persons-with-significant-control?items_per_page=100");
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri)
                                .timeout(Duration.ofSeconds(20))
                                .header("Authorization", authorization)
                                .header("Accept", "application/json")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() == 404) {
            throw new IOException("Companies House knows no owners for company " + companyNumber);
        }
        if (response.statusCode() == 401) {
            throw new IOException("Companies House refused the API key");
        }
        if (response.statusCode() != 200) {
            throw new IOException(
                    "Companies House answered " + response.statusCode() + " for " + companyNumber);
        }
        return parse(MAPPER.readTree(response.body()));
    }

    /** The current owners in an API answer. */
    static List<RegisteredOwner> parse(JsonNode answer) {
        List<RegisteredOwner> owners = new ArrayList<>();
        for (JsonNode item : answer.path("items")) {
            if (item.hasNonNull("ceased_on") || item.path("ceased").asBoolean(false)) {
                continue;
            }
            String kind = item.path("kind").asText("");
            String type;
            if (kind.startsWith("individual-")) {
                type = "person";
            } else if (kind.startsWith("corporate-entity-")) {
                type = "company";
            } else if (kind.startsWith("legal-person-")) {
                type = "legal-person";
            } else if (kind.startsWith("super-secure-")) {
                type = "protected";
            } else {
                continue;
            }
            List<String> natures = new ArrayList<>();
            item.path("natures_of_control").forEach(n -> natures.add(n.asText()));
            PscControl control = new PscControl(natures);
            String name = null;
            String birth = null;
            String country;
            String registration = null;
            if (type.equals("person")) {
                JsonNode elements = item.path("name_elements");
                List<String> parts = new ArrayList<>();
                for (String field : List.of("forename", "middle_name", "surname")) {
                    String part = text(elements.get(field));
                    if (part != null) {
                        parts.add(part);
                    }
                }
                name = parts.isEmpty() ? text(item.get("name")) : String.join(" ", parts);
                JsonNode born = item.path("date_of_birth");
                if (born.path("year").asInt(0) > 0) {
                    birth =
                            born.path("month").asInt(0) > 0
                                    ? String.format(
                                            "%04d-%02d",
                                            born.path("year").asInt(), born.path("month").asInt())
                                    : String.valueOf(born.path("year").asInt());
                }
                country = text(item.get("country_of_residence"));
            } else {
                name = text(item.get("name"));
                JsonNode id = item.path("identification");
                country = text(id.get("country_registered"));
                if (country == null) {
                    country = text(id.get("legal_authority"));
                }
                registration = text(id.get("registration_number"));
            }
            owners.add(
                    new RegisteredOwner(
                            type,
                            name,
                            birth,
                            text(item.get("nationality")),
                            country,
                            registration,
                            type.equals("protected")
                                    ? "details withheld by Companies House"
                                    : control.describe(),
                            control.share()));
        }
        return owners;
    }

    private static String text(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        String text = node.asText().strip();
        return text.isEmpty() ? null : text;
    }
}
