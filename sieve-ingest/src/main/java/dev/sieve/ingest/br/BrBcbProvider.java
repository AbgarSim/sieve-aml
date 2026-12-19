package dev.sieve.ingest.br;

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
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Fetches a register of the Central Bank of Brazil (Banco Central do Brasil, BCB) of penalties from
 * its administrative sanctioning proceedings (processo administrativo sancionador, PAS), from the
 * bank's Olinda open data service.
 *
 * <p>Two registers are read this way: people barred from senior posts in financial institutions
 * ({@link #disqualified()}) and people and firms prohibited from auditing institutions the bank
 * supervises ({@link #prohibited()}).
 *
 * <p>The OData endpoint answers JSON whose {@code value} array holds one row per penalty: the PAS
 * number(s), name, CPF or CNPJ (masked by the publisher, as {@code ***.123.456-**}), penalty, term
 * in years, start date and end date. When several penalties of one person have been merged, the
 * merged rows carry {@code Consolidado} instead of an end date and one more row gives the combined
 * term with every PAS number; the merged rows are skipped and the combined row is read. Rows whose
 * end date has passed are left out. Rows of one person (same masked CPF and name) become one record
 * with every case; ids are the list's prefix plus a hash of the masked CPF or CNPJ and the name.
 *
 * @see <a
 *     href="https://dadosabertos.bcb.gov.br/dataset/processo-administrativo-sancionador---qgi-e-qgp">BCB
 *     open data, QGI and QGP</a>
 */
public final class BrBcbProvider extends AbstractListProvider {

    /** The Olinda service that serves both registers. */
    public static final String BASE_URL =
            "https://olinda.bcb.gov.br/olinda/servico/Gepad_QuadrosGeraisInternet/versao/v1/odata";

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final ZoneId BRASILIA = ZoneId.of("America/Sao_Paulo");

    /** What a BCB register is and how its records are named. */
    record Kind(
            ListSource source,
            String entitySet,
            String idPrefix,
            String programCode,
            String program) {}

    /**
     * People barred from serving as directors or board members of financial institutions and
     * consortium administrators (Quadro Geral de Inabilitados, QGI).
     */
    static final Kind DISQUALIFIED =
            new Kind(
                    ListSource.BR_BCB_DISQUALIFIED,
                    "QuadroGeralInabilitados",
                    "br-bcb-qgi-",
                    "BCB-INABILITACAO",
                    "Barred from senior posts in financial institutions (Banco Central do Brasil,"
                            + " Lei 13.506/2017)");

    /**
     * People and firms prohibited from providing auditing services to institutions the bank
     * authorises (Quadro Geral de Proibidos, QGP).
     */
    static final Kind PROHIBITED =
            new Kind(
                    ListSource.BR_BCB_PROHIBITED,
                    "QuadroGeralProibidos",
                    "br-bcb-qgp-",
                    "BCB-PROIBICAO",
                    "Prohibited from auditing institutions the Banco Central do Brasil authorises"
                            + " (Lei 13.506/2017)");

    private final Kind kind;
    private final Clock clock;

    private BrBcbProvider(Kind kind, URI base, HttpClient httpClient, Clock clock) {
        super(
                kind.source(),
                URI.create(base + "/" + kind.entitySet() + "?$format=json"),
                "application/json",
                httpClient,
                Duration.ofSeconds(60));
        this.kind = kind;
        this.clock = clock;
    }

    /**
     * Creates the provider for the register of people disqualified from senior posts (QGI).
     *
     * @return the provider
     */
    public static BrBcbProvider disqualified() {
        return disqualified(URI.create(BASE_URL), HttpClient.newHttpClient(), Clock.systemUTC());
    }

    /**
     * Creates the provider for the register of people disqualified from senior posts (for testing).
     *
     * @param base the OData service root
     * @param httpClient the HTTP client to use
     * @param clock the clock that gives today's date
     * @return the provider
     */
    static BrBcbProvider disqualified(URI base, HttpClient httpClient, Clock clock) {
        return new BrBcbProvider(DISQUALIFIED, base, httpClient, clock);
    }

    /**
     * Creates the provider for the register of people and firms prohibited from auditing (QGP).
     *
     * @return the provider
     */
    public static BrBcbProvider prohibited() {
        return prohibited(URI.create(BASE_URL), HttpClient.newHttpClient(), Clock.systemUTC());
    }

    /**
     * Creates the provider for the register of people and firms prohibited from auditing (for
     * testing).
     *
     * @param base the OData service root
     * @param httpClient the HTTP client to use
     * @param clock the clock that gives today's date
     * @return the provider
     */
    static BrBcbProvider prohibited(URI base, HttpClient httpClient, Clock clock) {
        return new BrBcbProvider(PROHIBITED, base, httpClient, clock);
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        return parseJson(responseBody, kind, LocalDate.now(clock.withZone(BRASILIA)));
    }

    /**
     * Reads one register.
     *
     * @param json the OData response
     * @param kind the register it belongs to
     * @param today the day against which end dates are checked
     * @return one entity per person or firm with a penalty in force
     * @throws ListIngestionException if the response is not the expected JSON
     */
    static List<SanctionedEntity> parseJson(byte[] json, Kind kind, LocalDate today)
            throws ListIngestionException {
        JsonNode rows;
        try {
            rows = MAPPER.readTree(json).path("value");
        } catch (IOException e) {
            throw new ListIngestionException(
                    "The BCB register is not valid JSON", kind.source(), e);
        }
        if (!rows.isArray()) {
            throw new ListIngestionException(
                    "The BCB register has no value array; the format changed", kind.source());
        }
        Map<String, Party> parties = new LinkedHashMap<>();
        for (JsonNode row : rows) {
            String name = text(row, "Nome");
            String end = text(row, "Prazo_final_penalidade");
            if (name == null || end == null) {
                continue;
            }
            LocalDate until;
            try {
                until = LocalDate.parse(end);
            } catch (DateTimeParseException e) {
                // "Consolidado": merged into the combined row of the same person
                continue;
            }
            if (until.isBefore(today)) {
                continue;
            }
            String document = text(row, "CPF");
            if (document == null) {
                document = text(row, "CPF_CNPJ");
            }
            String doc = document == null ? "" : document;
            parties.computeIfAbsent(
                            doc + "|" + name.toUpperCase(Locale.ROOT), k -> new Party(doc, name))
                    .add(row, until);
        }
        StableIds ids = new StableIds(kind.idPrefix());
        Instant now = Instant.now();
        List<SanctionedEntity> entities = new ArrayList<>(parties.size());
        for (Party p : parties.values()) {
            entities.add(p.build(kind, ids, now));
        }
        return entities;
    }

    private static String text(JsonNode row, String field) {
        JsonNode node = row.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        String value = node.asText().strip();
        return value.isEmpty() ? null : value;
    }

    /** The cases of one person or firm. */
    private static final class Party {
        private final String document;
        private final String name;
        private final List<String> cases = new ArrayList<>();
        private LocalDate since;

        Party(String document, String name) {
            this.document = document;
            this.name = name;
        }

        void add(JsonNode row, LocalDate until) {
            String start = text(row, "Inicio_do_cumprimento");
            LocalDate from = null;
            if (start != null) {
                try {
                    from = LocalDate.parse(start);
                } catch (DateTimeParseException e) {
                    from = null;
                }
            }
            if (from != null && (since == null || from.isBefore(since))) {
                since = from;
            }
            StringBuilder line = new StringBuilder("BCB case (PAS) ");
            String pas = text(row, "PAS");
            line.append(pas == null ? "unknown" : pas);
            String penalty = text(row, "Penalidade");
            if (penalty != null) {
                line.append(": ").append(penalty);
            }
            JsonNode years = row.get("Prazo_em_anos");
            if (years != null && years.isNumber()) {
                line.append(", ")
                        .append(years.decimalValue().stripTrailingZeros().toPlainString())
                        .append(" years");
            }
            if (start != null) {
                line.append(" from ").append(start);
            }
            line.append(", in force until ").append(until);
            cases.add(line.toString());
        }

        SanctionedEntity build(Kind kind, StableIds ids, Instant now) {
            String digits = document.replaceAll("\\D", "");
            boolean company = document.contains("/");
            List<Identifier> identifiers =
                    company && digits.length() == 14
                            ? List.of(new Identifier(IdentifierType.TAX_ID, digits, "BR", "CNPJ"))
                            : List.of();
            return new SanctionedEntity(
                    ids.next(document, name),
                    company ? EntityType.ORGANIZATION : EntityType.INDIVIDUAL,
                    kind.source(),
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
                    identifiers,
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    String.join("\n", cases),
                    List.of(
                            new SanctionsProgram(
                                    kind.programCode(), kind.program(), kind.source())),
                    since == null ? null : since.atStartOfDay(ZoneOffset.UTC).toInstant(),
                    now,
                    Set.of(RiskTopic.REGULATORY),
                    List.of());
        }
    }
}
