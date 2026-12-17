package dev.sieve.ingest.br;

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
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.CsvRows;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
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
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Fetches CEIS, Brazil's national register of companies and people barred from public contracts
 * (Cadastro Nacional de Empresas Inidôneas e Suspensas), published daily by the Comptroller General
 * of the Union (CGU) on the Portal da Transparência.
 *
 * <p>The portal serves each day's file at {@code /download-de-dados/ceis/YYYYMMDD} as a zip holding
 * one semicolon-separated CSV in Latin-1; the provider asks for today's file and steps back a day
 * at a time, up to a week, until one exists. Each row is one sanction; rows for the same CPF or
 * CNPJ become one entity carrying every sanction in force as a program. Sanctions whose end date
 * has passed are left out. Ids are {@code br-ceis-} followed by the CPF or CNPJ digits, or by the
 * sanction code when a row has neither.
 *
 * <p>{@link BrCnepProvider} reads CNEP, the register of companies punished under the Clean Company
 * Act, which the portal serves in the same layout.
 *
 * @see <a href="https://portaldatransparencia.gov.br/download-de-dados/ceis">CEIS downloads</a>
 */
public class BrCeisProvider extends AbstractListProvider {

    /** The portal path that serves a day's file when a date is appended. */
    public static final String DEFAULT_URL =
            "https://portaldatransparencia.gov.br/download-de-dados/ceis";

    private static final int DAYS_BACK = 7;
    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;
    private static final DateTimeFormatter BR_DATE = DateTimeFormatter.ofPattern("dd/MM/uuuu");
    private static final ZoneId BRASILIA = ZoneId.of("America/Sao_Paulo");

    private final Clock clock;
    private final String register;

    /** Creates a provider that reads the portal. */
    public BrCeisProvider() {
        this(ListSource.BR_CEIS, URI.create(DEFAULT_URL));
    }

    /**
     * Creates a provider for another register the portal serves in the CEIS layout.
     *
     * @param source the list the register is loaded as
     * @param baseUri the path a date is appended to
     */
    protected BrCeisProvider(ListSource source, URI baseUri) {
        super(source, baseUri, "*/*");
        this.clock = Clock.systemUTC();
        this.register = registerName(source);
    }

    /**
     * Creates a provider for another register with a custom HTTP client and clock (for testing).
     *
     * @param source the list the register is loaded as
     * @param baseUri the path a date is appended to
     * @param httpClient the HTTP client to use for requests
     * @param clock the clock that gives today's date
     */
    protected BrCeisProvider(ListSource source, URI baseUri, HttpClient httpClient, Clock clock) {
        super(source, baseUri, "*/*", httpClient, Duration.ofSeconds(120));
        this.clock = clock;
        this.register = registerName(source);
    }

    private static String registerName(ListSource source) {
        return source == ListSource.BR_CNEP ? "CNEP" : "CEIS";
    }

    /**
     * Creates a provider with a custom base URI, HTTP client and clock (for testing).
     *
     * @param baseUri the path a date is appended to
     * @param httpClient the HTTP client to use for requests
     * @param clock the clock that gives today's date
     */
    public BrCeisProvider(URI baseUri, HttpClient httpClient, Clock clock) {
        this(ListSource.BR_CEIS, baseUri, httpClient, clock);
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        LocalDate today = LocalDate.now(clock.withZone(BRASILIA));
        for (int back = 0; back <= DAYS_BACK; back++) {
            URI day = URI.create(sourceUri() + "/" + today.minusDays(back).format(DAY));
            HttpResponse<Void> head =
                    client.send(
                            HttpRequest.newBuilder(day)
                                    .timeout(Duration.ofSeconds(60))
                                    .method("HEAD", HttpRequest.BodyPublishers.noBody())
                                    .build(),
                            HttpResponse.BodyHandlers.discarding());
            if (head.statusCode() == 200
                    && head.headers()
                            .firstValue("content-type")
                            .map(t -> t.contains("zip"))
                            .orElse(false)) {
                log.info("BR {} file found [uri={}]", register, day);
                return builder.uri(day).GET().build();
            }
        }
        throw new IOException("No " + register + " file in the last " + DAYS_BACK + " days");
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        String csv;
        try {
            csv = unzip(responseBody);
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to unzip the " + register + " file: " + e.getMessage(), source(), e);
        }
        return parseCsv(csv, LocalDate.now(clock.withZone(BRASILIA)), source());
    }

    /**
     * Reads the CEIS CSV.
     *
     * @param csv the CSV text
     * @param today the day against which sanction end dates are checked
     * @return one entity per sanctioned CPF or CNPJ with a sanction in force
     * @throws ListIngestionException if the header is not the expected one
     */
    static List<SanctionedEntity> parseCsv(String csv, LocalDate today)
            throws ListIngestionException {
        return parseCsv(csv, today, ListSource.BR_CEIS);
    }

    /**
     * Reads a CSV in the CEIS layout as the given list.
     *
     * @param csv the CSV text
     * @param today the day against which sanction end dates are checked
     * @param source {@link ListSource#BR_CEIS} or {@link ListSource#BR_CNEP}
     * @return one entity per sanctioned CPF or CNPJ with a sanction in force
     * @throws ListIngestionException if the header is not the expected one
     */
    static List<SanctionedEntity> parseCsv(String csv, LocalDate today, ListSource source)
            throws ListIngestionException {
        String register = registerName(source);
        List<List<String>> rows = CsvRows.parse(csv, ';');
        if (rows.isEmpty()) {
            throw new ListIngestionException("The " + register + " file is empty", source);
        }
        Map<String, Integer> columns = new HashMap<>();
        List<String> header = rows.get(0);
        for (int i = 0; i < header.size(); i++) {
            columns.putIfAbsent(header.get(i).strip().toUpperCase(Locale.ROOT), i);
        }
        for (String required : List.of("NOME DO SANCIONADO", "CPF OU CNPJ DO SANCIONADO")) {
            if (!columns.containsKey(required)) {
                throw new ListIngestionException(
                        "Unexpected " + register + " header, no column " + required, source);
            }
        }
        Map<String, Builder> byKey = new LinkedHashMap<>();
        for (List<String> row : rows.subList(1, rows.size())) {
            Row r = new Row(row, columns);
            String name = r.get("NOME DO SANCIONADO");
            if (name == null) {
                continue;
            }
            LocalDate end = date(r.get("DATA FINAL SANÇÃO"));
            if (end != null && end.isBefore(today)) {
                continue;
            }
            String digits = r.get("CPF OU CNPJ DO SANCIONADO");
            digits = digits == null ? "" : digits.replaceAll("\\D", "");
            // People's CPFs are published masked (***.456.789-**), so the visible digits alone
            // could join two people; the name keeps them apart.
            String key =
                    digits.length() == 11 || digits.length() == 14
                            ? digits
                            : (digits.isEmpty() ? "s" : digits + "-")
                                    + Integer.toHexString(name.toUpperCase(Locale.ROOT).hashCode());
            byKey.computeIfAbsent(key, k -> new Builder(k, name, r.get("TIPO DE PESSOA"), source))
                    .add(r);
        }
        Instant now = Instant.now();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Builder b : byKey.values()) {
            entities.add(b.build(now));
        }
        return entities;
    }

    private static String unzip(byte[] zip) throws IOException {
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                if (entry.getName().toLowerCase(Locale.ROOT).endsWith(".csv")) {
                    return new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
                }
            }
        }
        throw new IOException("no CSV in the zip");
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

    /** One CSV row read by header label. */
    private record Row(List<String> cells, Map<String, Integer> columns) {
        String get(String label) {
            Integer i = columns.get(label);
            if (i == null) {
                return null;
            }
            String v = CsvRows.field(cells, i);
            return v == null || v.isBlank() || v.equalsIgnoreCase("Sem Informação")
                    ? null
                    : v.strip();
        }
    }

    /** Collects the sanctions of one CPF or CNPJ. */
    private static final class Builder {
        private final String key;
        private final String name;
        private final boolean person;
        private final Set<String> aliases = new LinkedHashSet<>();
        private final List<SanctionsProgram> programs = new ArrayList<>();
        private final Set<String> programCodes = new LinkedHashSet<>();
        private final List<String> remarks = new ArrayList<>();
        private final ListSource source;
        private final String register;
        private LocalDate earliest;

        Builder(String key, String name, String kind, ListSource source) {
            this.key = key;
            this.name = name;
            this.person = "F".equalsIgnoreCase(kind);
            this.source = source;
            this.register = registerName(source);
        }

        void add(Row r) {
            for (String label :
                    List.of(
                            "NOME INFORMADO PELO ÓRGÃO SANCIONADOR",
                            "RAZÃO SOCIAL - CADASTRO RECEITA",
                            "NOME FANTASIA - CADASTRO RECEITA")) {
                String alias = r.get(label);
                if (alias != null && !alias.equalsIgnoreCase(name)) {
                    aliases.add(alias);
                }
            }
            String category = r.get("CATEGORIA DA SANÇÃO");
            String authority = r.get("ÓRGÃO SANCIONADOR");
            String code = r.get("CÓDIGO DA SANÇÃO");
            String description =
                    (category == null ? register + " sanction" : category)
                            + (authority == null ? "" : " (" + authority + ")");
            if (programCodes.add(description)) {
                programs.add(new SanctionsProgram(register, description, source));
            }
            LocalDate start = date(r.get("DATA INÍCIO SANÇÃO"));
            if (start != null && (earliest == null || start.isBefore(earliest))) {
                earliest = start;
            }
            String end = r.get("DATA FINAL SANÇÃO");
            String basis = r.get("FUNDAMENTAÇÃO LEGAL");
            String fine = r.get("VALOR DA MULTA");
            String line =
                    "Sanction "
                            + (code == null ? "" : code + " ")
                            + (r.get("DATA INÍCIO SANÇÃO") == null
                                    ? ""
                                    : "from " + r.get("DATA INÍCIO SANÇÃO"))
                            + (end == null ? "" : " to " + end)
                            + (fine == null || fine.matches("[0,.]*") ? "" : ", fine R$ " + fine)
                            + (basis == null
                                    ? ""
                                    : ": "
                                            + (basis.length() > 160
                                                    ? basis.substring(0, 160) + "…"
                                                    : basis));
            remarks.add(line);
        }

        SanctionedEntity build(Instant now) {
            List<NameInfo> aliasNames = new ArrayList<>();
            for (String alias : aliases) {
                aliasNames.add(
                        new NameInfo(alias, null, null, null, null, NameType.AKA, null, null));
            }
            List<Identifier> identifiers = new ArrayList<>();
            if (key.length() == 11 || key.length() == 14) {
                identifiers.add(
                        new Identifier(IdentifierType.TAX_ID, key, "BR", person ? "CPF" : "CNPJ"));
            }
            return new SanctionedEntity(
                    "br-" + register.toLowerCase(Locale.ROOT) + "-" + key,
                    person ? EntityType.INDIVIDUAL : EntityType.ORGANIZATION,
                    source,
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
                    List.of(),
                    identifiers,
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    String.join("\n", remarks),
                    programs,
                    earliest == null ? null : earliest.atStartOfDay(ZoneOffset.UTC).toInstant(),
                    now,
                    Set.of(RiskTopic.DEBARMENT),
                    List.of());
        }
    }
}
