package dev.sieve.ingest.eu;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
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
import dev.sieve.ingest.AbstractListProvider;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Fetches the ESMA sanctions register: administrative and criminal sanctions that national
 * financial regulators in the EU and EEA have imposed under MiFID II, UCITS, EMIR, MAR and related
 * laws and reported to the European Securities and Markets Authority.
 *
 * <p>The register is served by ESMA's public Solr search ({@code esma_registers_sanctions}); one
 * request returns every sanction as JSON. Sanctions of the same firm (by LEI, or by name when there
 * is none) become one entity carrying each sanction as a program and a remark line with its date,
 * authority and text. Ids are {@code esma-sn-} followed by the LEI, or by a hash of the name.
 *
 * @see <a
 *     href="https://registers.esma.europa.eu/publication/searchRegister?core=esma_registers_sanctions">ESMA
 *     sanctions register</a>
 */
public final class EsmaSanctionsProvider extends AbstractListProvider {

    /** The Solr query that returns every sanction. */
    public static final String DEFAULT_URL =
            "https://registers.esma.europa.eu/solr/esma_registers_sanctions/select"
                    + "?q=entity_type:sn&rows=20000&wt=json";

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern TAG = Pattern.compile("<[^>]+>");
    private static final Pattern LEI = Pattern.compile("[A-Z0-9]{18}[0-9]{2}");
    private static final int TEXT_LIMIT = 280;

    /** Creates a provider that reads ESMA's register. */
    public EsmaSanctionsProvider() {
        super(ListSource.EU_ESMA_SANCTIONS, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the Solr query URI
     * @param httpClient the HTTP client to use
     */
    public EsmaSanctionsProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.EU_ESMA_SANCTIONS,
                uri,
                "application/json",
                httpClient,
                Duration.ofSeconds(120));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        JsonNode docs;
        try {
            docs = MAPPER.readTree(responseBody).path("response").path("docs");
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse the ESMA sanctions register: " + e.getMessage(),
                    ListSource.EU_ESMA_SANCTIONS,
                    e);
        }
        if (!docs.isArray() || docs.isEmpty()) {
            throw new ListIngestionException(
                    "The ESMA sanctions register returned no sanctions",
                    ListSource.EU_ESMA_SANCTIONS);
        }
        return parse(docs);
    }

    /**
     * Turns the register's documents into entities.
     *
     * @param docs the Solr documents
     * @return one entity per sanctioned firm or person
     */
    static List<SanctionedEntity> parse(JsonNode docs) {
        Map<String, Builder> byKey = new LinkedHashMap<>();
        for (JsonNode doc : docs) {
            if (!"sn".equals(text(doc, "entity_type"))) {
                continue;
            }
            String name = clean(text(doc, "sn_entityName"));
            if (name == null) {
                name = clean(text(doc, "sn_otherEntityName"));
            }
            if (name == null) {
                continue;
            }
            String lei = lei(text(doc, "sn_entityLEI"));
            if (lei == null) {
                lei = lei(text(doc, "sn_otherEntityLEI"));
            }
            String key =
                    lei != null
                            ? lei
                            : "n"
                                    + Integer.toHexString(
                                            name.toUpperCase(Locale.ROOT)
                                                    .replaceAll("[^\\p{L}\\p{N}]", "")
                                                    .hashCode());
            String finalName = name;
            String finalLei = lei;
            byKey.computeIfAbsent(key, k -> new Builder(k, finalName, finalLei)).add(doc);
        }
        Instant now = Instant.now();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Builder b : byKey.values()) {
            entities.add(b.build(now));
        }
        return entities;
    }

    private static String text(JsonNode doc, String field) {
        JsonNode v = doc.get(field);
        if (v == null || v.isNull()) {
            return null;
        }
        String s = v.isArray() ? (v.isEmpty() ? "" : v.get(0).asText()) : v.asText();
        return s.isBlank() ? null : s.strip();
    }

    /** Strips the HTML link the register wraps some names in. */
    static String clean(String value) {
        if (value == null) {
            return null;
        }
        String s =
                TAG.matcher(value)
                        .replaceAll("")
                        .replace("&amp;", "&")
                        .replace("&quot;", "\"")
                        .replace("&#39;", "'")
                        .replaceAll("\\s+", " ")
                        .strip();
        return s.isEmpty() ? null : s;
    }

    private static String lei(String value) {
        if (value == null) {
            return null;
        }
        String s = value.strip().toUpperCase(Locale.ROOT);
        return LEI.matcher(s).matches() ? s : null;
    }

    private static Instant instant(String value) {
        if (value == null) {
            return null;
        }
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** Collects the sanctions of one firm or person. */
    private static final class Builder {
        private final String key;
        private final String name;
        private final String lei;
        private final Set<String> aliases = new LinkedHashSet<>();
        private final Set<String> countries = new LinkedHashSet<>();
        private final List<SanctionsProgram> programs = new ArrayList<>();
        private final Set<String> programNames = new LinkedHashSet<>();
        private final List<String> remarks = new ArrayList<>();
        private Instant earliest;

        Builder(String key, String name, String lei) {
            this.key = key;
            this.name = name;
            this.lei = lei;
        }

        void add(JsonNode doc) {
            for (String field : List.of("sn_entityName", "sn_otherEntityName")) {
                String other = clean(text(doc, field));
                if (other != null && !other.equalsIgnoreCase(name)) {
                    aliases.add(other);
                }
            }
            String country = text(doc, "sn_countryName");
            if (country != null) {
                countries.add(country);
            }
            String framework = text(doc, "sn_sanctionLegalFrameworkName");
            String authority = text(doc, "sn_ncaCodeFullName");
            String program =
                    (framework == null ? "Financial regulation" : framework)
                            + " sanction"
                            + (authority == null ? "" : " (" + authority + ")");
            if (programNames.add(program)) {
                programs.add(
                        new SanctionsProgram(
                                framework == null ? "ESMA" : "ESMA-" + framework,
                                program,
                                ListSource.EU_ESMA_SANCTIONS));
            }
            Instant date = instant(text(doc, "sn_date"));
            if (date != null && (earliest == null || date.isBefore(earliest))) {
                earliest = date;
            }
            String body = text(doc, "sn_translatedText");
            if (body == null) {
                body = text(doc, "sn_text");
            }
            body = clean(body);
            StringBuilder line = new StringBuilder();
            String day = text(doc, "sn_dateStr");
            line.append(day == null ? "Undated" : day).append(": ");
            String nature = text(doc, "sn_natureFullName");
            line.append(nature == null ? "Sanction" : nature);
            if (framework != null) {
                line.append(" under ").append(framework);
            }
            if (authority != null) {
                line.append(" by ").append(authority);
            }
            if (body != null) {
                line.append(": ")
                        .append(
                                body.length() > TEXT_LIMIT
                                        ? body.substring(0, TEXT_LIMIT) + "…"
                                        : body);
            }
            remarks.add(line.toString());
        }

        SanctionedEntity build(Instant now) {
            List<NameInfo> aliasNames = new ArrayList<>();
            for (String alias : aliases) {
                aliasNames.add(
                        new NameInfo(alias, null, null, null, null, NameType.AKA, null, null));
            }
            List<Address> addresses = new ArrayList<>();
            for (String country : countries) {
                addresses.add(new Address(null, null, null, null, country, null));
            }
            List<Identifier> identifiers =
                    lei == null
                            ? List.of()
                            : List.of(new Identifier(IdentifierType.LEI, lei, null, null));
            return new SanctionedEntity(
                    "esma-sn-" + key.toLowerCase(Locale.ROOT),
                    EntityType.ENTITY,
                    ListSource.EU_ESMA_SANCTIONS,
                    new NameInfo(
                            name,
                            null,
                            null,
                            null,
                            null,
                            NameType.PRIMARY,
                            NameStrength.STRONG,
                            null),
                    aliasNames,
                    addresses,
                    identifiers,
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    String.join("\n", remarks),
                    programs,
                    earliest,
                    now,
                    Set.of(RiskTopic.REGULATORY),
                    List.of());
        }
    }
}
