package dev.sieve.ingest.au;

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
import dev.sieve.core.model.ScriptType;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.HtmlTables;
import dev.sieve.ingest.StableIds;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Fetches the Australian Border Force register of sanctioned sponsors: businesses (companies,
 * partnerships and sole traders) sanctioned since 18 March 2015 for breaching their obligations as
 * sponsors of skilled foreign worker visas, published under subsection 140K(4) of the Migration Act
 * 1958.
 *
 * <p>The register page loads its rows from a JSON page method ({@code Data.aspx/GetSanctionsData},
 * POST with an empty JSON body). Each row gives the sponsor and trading names, ABN, state and
 * postcode, the sanction imposed (cancellation, bar, infringement notice), the obligations
 * breached, the start and end dates and any infringement notice amount. A sponsor sanctioned more
 * than once is one entity with every sanction in its remarks; ids are {@code au-sponsor-} plus the
 * ABN, or a hash of the name where the ABN is missing. A trailing {@code *} marks a sanction under
 * Administrative Review Tribunal review; it is dropped from the name and noted. Every row is typed
 * as an organisation, since the register lists the sponsoring business, and tagged {@link
 * RiskTopic#REGULATORY}.
 *
 * @see <a
 *     href="https://www.abf.gov.au/about-us/what-we-do/sponsor-sanctions/register-of-sanctioned-sponsors">ABF:
 *     register of sanctioned sponsors</a>
 */
public final class AuSanctionedSponsorsProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.abf.gov.au/_layouts/15/api/Data.aspx/GetSanctionsData";
    private static final String PROGRAM = "AU-ABF-SPONSOR";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Creates a provider that reads the register's data endpoint. */
    public AuSanctionedSponsorsProvider() {
        super(ListSource.AU_SANCTIONED_SPONSORS, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the data endpoint
     * @param httpClient the HTTP client to use
     */
    public AuSanctionedSponsorsProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.AU_SANCTIONED_SPONSORS,
                uri,
                "application/json",
                httpClient,
                Duration.ofSeconds(90));
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        return builder.header("Content-Type", "application/json; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString("{}"))
                .build();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        JsonNode rows;
        try {
            rows = MAPPER.readTree(body).path("d").path("data");
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse ABF sanctioned sponsors JSON: " + e.getMessage(),
                    ListSource.AU_SANCTIONED_SPONSORS,
                    e);
        }
        if (!rows.isArray() || rows.isEmpty()) {
            throw new ListIngestionException(
                    "ABF sanctioned sponsors answer holds no rows; the endpoint changed",
                    ListSource.AU_SANCTIONED_SPONSORS);
        }
        Map<String, List<JsonNode>> bySponsor = new LinkedHashMap<>();
        for (JsonNode row : rows) {
            String name = name(text(row, "sponsorname"));
            if (name == null) {
                continue;
            }
            String abn = abn(text(row, "abn"));
            String key = abn != null ? abn : "name:" + name.toLowerCase(Locale.ROOT);
            bySponsor.computeIfAbsent(key, k -> new ArrayList<>()).add(row);
        }
        StableIds ids = new StableIds("au-sponsor-");
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Map.Entry<String, List<JsonNode>> e : bySponsor.entrySet()) {
            entities.add(entity(e.getKey(), e.getValue(), ids));
        }
        return entities;
    }

    private static SanctionedEntity entity(String key, List<JsonNode> rows, StableIds ids) {
        JsonNode first = rows.get(0);
        String name = name(text(first, "sponsorname"));
        List<NameInfo> aliases = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        seen.add(name.toLowerCase(Locale.ROOT));
        for (JsonNode row : rows) {
            for (String field : List.of("sponsorname", "tradingname")) {
                String alias = name(text(row, field));
                if (alias != null && !seen.contains(alias.toLowerCase(Locale.ROOT))) {
                    seen.add(alias.toLowerCase(Locale.ROOT));
                    aliases.add(nameInfo(alias, NameType.AKA));
                }
            }
        }

        List<Identifier> identifiers = new ArrayList<>();
        String abn = abn(text(first, "abn"));
        if (abn != null) {
            identifiers.add(new Identifier(IdentifierType.REGISTRATION_NUMBER, abn, "AU", "ABN"));
        }

        String state = text(first, "state");
        String postcode = text(first, "postcode");
        List<Address> addresses = new ArrayList<>();
        if (state != null || postcode != null) {
            String st = state == null ? null : state.toUpperCase(Locale.ROOT);
            addresses.add(
                    new Address(
                            null,
                            null,
                            st,
                            postcode,
                            "AU",
                            String.join(" ", nonNull(st, postcode)) + ", Australia"));
        }

        List<String> remarks = new ArrayList<>();
        LocalDate listed = null;
        for (JsonNode row : rows) {
            remarks.add(sanction(row));
            LocalDate imposed = imposed(text(row, "sanctionimposeddate"));
            if (imposed != null && (listed == null || imposed.isBefore(listed))) {
                listed = imposed;
            }
        }

        String id = abn != null ? "au-sponsor-" + abn : ids.next(key);
        return new SanctionedEntity(
                id,
                EntityType.ENTITY,
                ListSource.AU_SANCTIONED_SPONSORS,
                nameInfo(name, NameType.PRIMARY),
                aliases,
                addresses,
                identifiers,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                String.join("\n", remarks),
                List.of(
                        new SanctionsProgram(
                                PROGRAM,
                                "Australia: sponsors sanctioned for breaching skilled visa"
                                        + " sponsorship obligations (Migration Act 1958 s 140K)",
                                ListSource.AU_SANCTIONED_SPONSORS)),
                listed == null ? null : listed.atStartOfDay(ZoneOffset.UTC).toInstant(),
                Instant.now(),
                Set.of(RiskTopic.REGULATORY),
                List.of());
    }

    /** One line describing a sanction row. */
    static String sanction(JsonNode row) {
        StringBuilder line = new StringBuilder("Sanction: ");
        String kind = text(row, "sanctionimposed");
        line.append(kind == null ? "not stated" : kind);
        String from = text(row, "sanctionimposeddatetext");
        if (from != null) {
            line.append(", imposed ").append(from);
        }
        String to = text(row, "sanctionenddate");
        if (to != null) {
            line.append(", ends ").append(to);
        }
        String breached = text(row, "obligationbreached");
        if (breached != null) {
            line.append("; obligations breached: ").append(breached);
        }
        String noticeDate = text(row, "sanctioninfrinoticedate");
        String amount = text(row, "sanctioninfrinoticeamount");
        if (amount != null) {
            String status = text(row, "amountstatus");
            String paid =
                    status == null
                            ? ""
                            : status.contains("alt='Paid'")
                                    ? " (paid)"
                                    : status.contains("alt='Unpaid'") ? " (unpaid)" : "";
            String plain = HtmlTables.text(amount).strip();
            if (!plain.isEmpty()) {
                line.append("; infringement notice ")
                        .append(plain)
                        .append(paid)
                        .append(noticeDate == null ? "" : " issued " + noticeDate);
            }
        }
        String raw = text(row, "sponsorname");
        if (raw != null && raw.strip().endsWith("*")) {
            line.append("; Administrative Review Tribunal review pending");
        }
        return line.toString();
    }

    private static List<String> nonNull(String... values) {
        List<String> out = new ArrayList<>();
        for (String v : values) {
            if (v != null) {
                out.add(v);
            }
        }
        return out;
    }

    private static LocalDate imposed(String yyyymmdd) {
        if (yyyymmdd == null || !yyyymmdd.matches("\\d{8}")) {
            return null;
        }
        try {
            return LocalDate.of(
                    Integer.parseInt(yyyymmdd.substring(0, 4)),
                    Integer.parseInt(yyyymmdd.substring(4, 6)),
                    Integer.parseInt(yyyymmdd.substring(6, 8)));
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static String abn(String value) {
        if (value == null) {
            return null;
        }
        String digits = value.replaceAll("\\D", "");
        return digits.isEmpty() ? null : digits;
    }

    /** The name without the review marker and with spaces collapsed. */
    static String name(String value) {
        if (value == null) {
            return null;
        }
        String n = value.replaceAll("\\*+\\s*$", "").replaceAll("\\s+", " ").strip();
        return n.isEmpty() ? null : n;
    }

    private static NameInfo nameInfo(String full, NameType type) {
        return new NameInfo(
                full, null, null, null, null, type, NameStrength.STRONG, ScriptType.LATIN);
    }

    private static String text(JsonNode row, String field) {
        JsonNode v = row.get(field);
        if (v == null || v.isNull()) {
            return null;
        }
        String s = v.asText().strip();
        return s.isEmpty() ? null : s;
    }
}
