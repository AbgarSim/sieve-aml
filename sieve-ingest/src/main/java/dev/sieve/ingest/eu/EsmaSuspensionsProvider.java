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
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Fetches the ESMA register of suspensions and removals of financial instruments from trading
 * (SARIS), which EU and EEA market authorities notify to the European Securities and Markets
 * Authority.
 *
 * <p>The register is served by ESMA's public Solr search ({@code esma_registers_saris_new}). Most
 * of its entries are routine: bonds removed at maturity, suspensions lifted the same day. Sieve
 * keeps the issuers of the entries that matter for screening: suspensions still in force, and any
 * suspension or removal ordered because of EU sanctions or market abuse. Entries of one issuer (by
 * LEI, or by name) become one entity with each instrument's ISIN as an identifier. Issuers whose
 * instruments were banned from trading because of EU sanctions also carry the sanction-linked
 * topic. Ids are {@code esma-saris-} followed by the LEI, or by a hash of the name.
 *
 * @see <a
 *     href="https://registers.esma.europa.eu/publication/searchRegister?core=esma_registers_saris_new">ESMA
 *     suspensions and removals register</a>
 */
public final class EsmaSuspensionsProvider extends AbstractListProvider {

    /** The Solr query that returns every suspension and removal. */
    public static final String DEFAULT_URL =
            "https://registers.esma.europa.eu/solr/esma_registers_saris_new/select"
                    + "?q=type_s:parent&rows=50000&wt=json";

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern LEI = Pattern.compile("[A-Z0-9]{18}[0-9]{2}");
    private static final Pattern ISIN = Pattern.compile("[A-Z]{2}[A-Z0-9]{9}[0-9]");

    /** Creates a provider that reads ESMA's register. */
    public EsmaSuspensionsProvider() {
        super(ListSource.EU_ESMA_SUSPENSIONS, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the Solr query URI
     * @param httpClient the HTTP client to use
     */
    public EsmaSuspensionsProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.EU_ESMA_SUSPENSIONS,
                uri,
                "application/json",
                httpClient,
                Duration.ofSeconds(180));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        JsonNode docs;
        try {
            docs = MAPPER.readTree(responseBody).path("response").path("docs");
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse the ESMA suspensions register: " + e.getMessage(),
                    ListSource.EU_ESMA_SUSPENSIONS,
                    e);
        }
        if (!docs.isArray() || docs.isEmpty()) {
            throw new ListIngestionException(
                    "The ESMA suspensions register returned no entries",
                    ListSource.EU_ESMA_SUSPENSIONS);
        }
        return parse(docs);
    }

    /**
     * Turns the register's documents into entities.
     *
     * @param docs the Solr documents
     * @return one entity per issuer with an entry that matters for screening
     */
    static List<SanctionedEntity> parse(JsonNode docs) {
        Map<String, Builder> byKey = new LinkedHashMap<>();
        for (JsonNode doc : docs) {
            if (!"parent".equals(text(doc, "type_s")) || !relevant(doc)) {
                continue;
            }
            String name = text(doc, "issuerName");
            if (name == null) {
                continue;
            }
            String lei = lei(text(doc, "issuer"));
            String key =
                    lei != null
                            ? lei
                            : "n"
                                    + Integer.toHexString(
                                            name.toUpperCase(Locale.ROOT)
                                                    .replaceAll("[^\\p{L}\\p{N}]", "")
                                                    .hashCode());
            byKey.computeIfAbsent(key, k -> new Builder(k, name, lei)).add(doc);
        }
        Instant now = Instant.now();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Builder b : byKey.values()) {
            entities.add(b.build(now));
        }
        return entities;
    }

    /** Whether an entry is still in force or was ordered for sanctions or market abuse. */
    static boolean relevant(JsonNode doc) {
        String action = lower(text(doc, "actionType"));
        if (action.startsWith("lifting")) {
            return false;
        }
        String reason = lower(text(doc, "reasonsForTheAction"));
        if (sanctions(reason) || reason.contains("market abuse")) {
            return true;
        }
        return action.equals("suspension") && "yes".equals(lower(text(doc, "onGoing")));
    }

    private static boolean sanctions(String reason) {
        return reason.contains("sanction");
    }

    private static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }

    private static String text(JsonNode doc, String field) {
        JsonNode v = doc.get(field);
        if (v == null || v.isNull()) {
            return null;
        }
        String s;
        if (v.isArray()) {
            List<String> parts = new ArrayList<>();
            v.forEach(x -> parts.add(x.asText().strip()));
            s = String.join(", ", parts);
        } else {
            s = v.asText();
        }
        return s.isBlank() ? null : s.strip();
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

    /** Collects the entries of one issuer. */
    private static final class Builder {
        private final String key;
        private final String name;
        private final String lei;
        private final Set<String> isins = new LinkedHashSet<>();
        private final Set<String> countries = new LinkedHashSet<>();
        private final List<SanctionsProgram> programs = new ArrayList<>();
        private final Set<String> programNames = new LinkedHashSet<>();
        private final List<String> remarks = new ArrayList<>();
        private final Set<RiskTopic> topics = EnumSet.of(RiskTopic.REGULATORY);
        private Instant earliest;

        Builder(String key, String name, String lei) {
            this.key = key;
            this.name = name;
            this.lei = lei;
        }

        void add(JsonNode doc) {
            String isin = text(doc, "instrumentIdentifier");
            if (isin != null && ISIN.matcher(isin).matches()) {
                isins.add(isin);
            }
            String state = text(doc, "memberStateOfNotifyingCA");
            if (state != null) {
                countries.add(state);
            }
            String action = text(doc, "actionType");
            String reason = text(doc, "reasonsForTheAction");
            if (sanctions(lower(reason))) {
                topics.add(RiskTopic.SANCTION_LINKED);
            }
            String program =
                    (action == null ? "Trading action" : action)
                            + (reason == null || reason.equalsIgnoreCase(action)
                                    ? ""
                                    : ": " + reason.replaceFirst("^\\d+(_OLD_|\\. )", ""));
            if (programNames.add(program)) {
                programs.add(
                        new SanctionsProgram(
                                "ESMA-SARIS", program, ListSource.EU_ESMA_SUSPENSIONS));
            }
            Instant from = instant(text(doc, "effectiveFrom"));
            if (from != null && (earliest == null || from.isBefore(earliest))) {
                earliest = from;
            }
            StringBuilder line = new StringBuilder();
            String day = text(doc, "effectiveFromStr");
            line.append(day == null ? "Undated" : day.split(" ")[0]).append(": ");
            line.append(action == null ? "Action" : action);
            String instrument = text(doc, "instrumentFullName");
            if (instrument != null || isin != null) {
                line.append(" of ")
                        .append(instrument == null ? isin : instrument)
                        .append(instrument != null && isin != null ? " (" + isin + ")" : "");
            }
            String markets = text(doc, "markets");
            if (markets != null) {
                line.append(" on ").append(markets);
            }
            String authority = text(doc, "notifyingCA");
            if (authority != null) {
                line.append(" by ").append(authority);
            }
            if (reason != null && !reason.equalsIgnoreCase(action)) {
                line.append(": ").append(reason);
            }
            if ("yes".equals(lower(text(doc, "onGoing")))) {
                line.append(" (ongoing)");
            }
            remarks.add(line.toString());
        }

        SanctionedEntity build(Instant now) {
            List<Identifier> identifiers = new ArrayList<>();
            if (lei != null) {
                identifiers.add(new Identifier(IdentifierType.LEI, lei, null, null));
            }
            for (String isin : isins) {
                identifiers.add(
                        new Identifier(IdentifierType.ISIN, isin, isin.substring(0, 2), null));
            }
            List<Address> addresses = new ArrayList<>();
            for (String country : countries) {
                addresses.add(new Address(null, null, null, null, country, null));
            }
            return new SanctionedEntity(
                    "esma-saris-" + key.toLowerCase(Locale.ROOT),
                    EntityType.ENTITY,
                    ListSource.EU_ESMA_SUSPENSIONS,
                    new NameInfo(
                            name,
                            null,
                            null,
                            null,
                            null,
                            NameType.PRIMARY,
                            NameStrength.STRONG,
                            null),
                    List.of(),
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
                    Set.copyOf(topics),
                    List.of());
        }
    }
}
