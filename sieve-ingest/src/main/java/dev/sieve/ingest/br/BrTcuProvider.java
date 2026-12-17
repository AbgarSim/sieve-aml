package dev.sieve.ingest.br;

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
import dev.sieve.ingest.CsvRows;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Fetches a list published by Brazil's Federal Court of Accounts (Tribunal de Contas da União, TCU)
 * on its certificates platform.
 *
 * <p>The platform's public export answers a POST to {@code /api/publico/<list>/exportar-para-csv}
 * with a pipe-separated CSV in Latin-1 whose first line is {@code sep=|}. Each row is one person or
 * company in one TCU case, so rows for the same CPF or CNPJ are joined into one entity. Rows whose
 * sanction has ended are left out. Ids are the list's prefix followed by the CPF or CNPJ digits.
 *
 * <p>Two lists are read this way: firms and people declared unfit to bid ({@link #inidoneos()}) and
 * people barred from positions of trust in the federal administration ({@link #inabilitados()}).
 *
 * @see <a href="https://certidoes.apps.tcu.gov.br/lista-inidoneos">TCU lists</a>
 */
public final class BrTcuProvider extends AbstractListProvider {

    /** The platform that serves the exports. */
    public static final String BASE_URL = "https://certidoes.apps.tcu.gov.br";

    private static final String QUERY = "/exportar-para-csv?paginaAtual=1&tamanhoPagina=50000";
    private static final DateTimeFormatter BR_DATE = DateTimeFormatter.ofPattern("dd/MM/uuuu");
    private static final ZoneId BRASILIA = ZoneId.of("America/Sao_Paulo");

    /** What a TCU list is and how its records are named. */
    record Kind(
            ListSource source, String path, String idPrefix, String programCode, String program) {}

    /** Firms and people declared unfit to bid in federal tenders (Lei 8.443/1992, art. 46). */
    static final Kind INIDONEOS =
            new Kind(
                    ListSource.BR_TCU_INIDONEOS,
                    "responsaveis-inidoneos",
                    "br-tcu-inidoneo-",
                    "TCU-INIDONEO",
                    "Declared unfit to bid in federal tenders (TCU, Lei 8.443/1992, art. 46)");

    /**
     * People barred from positions of trust in the federal administration (Lei 8.443/1992, art.
     * 60).
     */
    static final Kind INABILITADOS =
            new Kind(
                    ListSource.BR_TCU_INABILITADOS,
                    "responsaveis-inabilitados",
                    "br-tcu-inabilitado-",
                    "TCU-INABILITADO",
                    "Barred from positions of trust in the federal administration (TCU, Lei"
                            + " 8.443/1992, art. 60)");

    private final Kind kind;
    private final Clock clock;

    private BrTcuProvider(Kind kind, URI base, HttpClient httpClient, Clock clock) {
        super(
                kind.source(),
                URI.create(base + "/api/publico/" + kind.path() + QUERY),
                "*/*",
                httpClient,
                Duration.ofSeconds(120));
        this.kind = kind;
        this.clock = clock;
    }

    /**
     * Creates the provider for the TCU list of firms and people declared unfit to bid.
     *
     * @return the provider
     */
    public static BrTcuProvider inidoneos() {
        return inidoneos(URI.create(BASE_URL), HttpClient.newHttpClient(), Clock.systemUTC());
    }

    /**
     * Creates the provider for the list of firms and people declared unfit to bid (for testing).
     *
     * @param base the platform's base URI
     * @param httpClient the HTTP client to use
     * @param clock the clock that gives today's date
     * @return the provider
     */
    static BrTcuProvider inidoneos(URI base, HttpClient httpClient, Clock clock) {
        return new BrTcuProvider(INIDONEOS, base, httpClient, clock);
    }

    /**
     * Creates the provider for the TCU list of people barred from positions of trust.
     *
     * @return the provider
     */
    public static BrTcuProvider inabilitados() {
        return inabilitados(URI.create(BASE_URL), HttpClient.newHttpClient(), Clock.systemUTC());
    }

    /**
     * Creates the provider for the list of people barred from positions of trust (for testing).
     *
     * @param base the platform's base URI
     * @param httpClient the HTTP client to use
     * @param clock the clock that gives today's date
     * @return the provider
     */
    static BrTcuProvider inabilitados(URI base, HttpClient httpClient, Clock clock) {
        return new BrTcuProvider(INABILITADOS, base, httpClient, clock);
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        return builder.header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{}"))
                .build();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        return parseCsv(
                new String(responseBody, StandardCharsets.ISO_8859_1),
                kind,
                LocalDate.now(clock.withZone(BRASILIA)));
    }

    /**
     * Reads a TCU export.
     *
     * @param csv the export text
     * @param kind the list it belongs to
     * @param today the day against which sanction end dates are checked
     * @return one entity per CPF or CNPJ with a sanction in force
     * @throws ListIngestionException if the header is not the expected one
     */
    static List<SanctionedEntity> parseCsv(String csv, Kind kind, LocalDate today)
            throws ListIngestionException {
        String text = csv.startsWith("\uFEFF") ? csv.substring(1) : csv;
        if (text.startsWith("sep=")) {
            int eol = text.indexOf('\n');
            text = eol < 0 ? "" : text.substring(eol + 1);
        }
        List<List<String>> rows = CsvRows.parse(text, '|');
        if (rows.isEmpty()) {
            throw new ListIngestionException("The TCU export is empty", kind.source());
        }
        Map<String, Integer> columns = new HashMap<>();
        List<String> header = rows.get(0);
        for (int i = 0; i < header.size(); i++) {
            String label = header.get(i).strip().toUpperCase(Locale.ROOT);
            if (label.startsWith("CPF")) {
                label = "CPF";
            }
            columns.putIfAbsent(label, i);
        }
        for (String required : List.of("NOME", "CPF", "DATA FINAL DA SANÇÃO")) {
            if (!columns.containsKey(required)) {
                throw new ListIngestionException(
                        "Unexpected TCU export header, no column " + required, kind.source());
            }
        }
        Map<String, Builder> byKey = new LinkedHashMap<>();
        for (List<String> cells : rows.subList(1, rows.size())) {
            Row r = new Row(cells, columns);
            String name = r.get("NOME");
            if (name == null) {
                continue;
            }
            LocalDate end = date(r.get("DATA FINAL DA SANÇÃO"));
            if (end != null && end.isBefore(today)) {
                continue;
            }
            String digits = r.get("CPF");
            digits = digits == null ? "" : digits.replaceAll("\\D", "");
            String key =
                    digits.length() == 11 || digits.length() == 14
                            ? digits
                            : "n" + Integer.toHexString(name.toUpperCase(Locale.ROOT).hashCode());
            byKey.computeIfAbsent(key, k -> new Builder(k, name, kind)).add(r);
        }
        Instant now = Instant.now();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Builder b : byKey.values()) {
            entities.add(b.build(now));
        }
        return entities;
    }

    static LocalDate date(String text) {
        if (text == null) {
            return null;
        }
        try {
            return LocalDate.parse(text.strip(), BR_DATE);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** One export row read by header label. */
    private record Row(List<String> cells, Map<String, Integer> columns) {
        String get(String label) {
            Integer i = columns.get(label);
            if (i == null) {
                return null;
            }
            String v = CsvRows.field(cells, i);
            return v == null || v.isBlank() ? null : v.strip();
        }
    }

    /** Collects the cases of one CPF or CNPJ. */
    private static final class Builder {
        private final String key;
        private final String name;
        private final Kind kind;
        private final Set<Address> addresses = new LinkedHashSet<>();
        private final List<String> remarks = new ArrayList<>();
        private LocalDate earliest;

        Builder(String key, String name, Kind kind) {
            this.key = key;
            this.name = name;
            this.kind = kind;
        }

        void add(Row r) {
            String city = r.get("MUNICÍPIO");
            String state = r.get("UF");
            if (city != null || state != null) {
                addresses.add(new Address(null, city, state, null, "BR", null));
            }
            LocalDate decided = date(r.get("DATA DO ACÓRDÃO"));
            if (decided != null && (earliest == null || decided.isBefore(earliest))) {
                earliest = decided;
            }
            StringBuilder line = new StringBuilder("TCU case");
            append(line, " ", r.get("PROCESSO"));
            append(line, ", ruling ", r.get("ACÓRDÃO"));
            append(line, " of ", r.get("DATA DO ACÓRDÃO"));
            append(line, ", final from ", r.get("TRÂNSITO EM JULGADO"));
            append(line, ", in force until ", r.get("DATA FINAL DA SANÇÃO"));
            append(line, " - ", r.get("LINK DO PROCESSO"));
            remarks.add(line.toString());
        }

        private static void append(StringBuilder sb, String prefix, String value) {
            if (value != null) {
                sb.append(prefix).append(value);
            }
        }

        SanctionedEntity build(Instant now) {
            boolean company = key.length() == 14;
            boolean person = key.length() == 11;
            List<Identifier> identifiers = new ArrayList<>();
            if (company || person) {
                identifiers.add(
                        new Identifier(IdentifierType.TAX_ID, key, "BR", company ? "CNPJ" : "CPF"));
            }
            return new SanctionedEntity(
                    kind.idPrefix() + key,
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
                            null),
                    List.of(),
                    List.copyOf(addresses),
                    identifiers,
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    String.join("\n", remarks),
                    List.of(
                            new SanctionsProgram(
                                    kind.programCode(), kind.program(), kind.source())),
                    earliest == null ? null : earliest.atStartOfDay(ZoneOffset.UTC).toInstant(),
                    now,
                    Set.of(RiskTopic.DEBARMENT),
                    List.of());
        }
    }
}
