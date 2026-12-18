package dev.sieve.ingest.br;

import dev.sieve.core.ListIngestionException;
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
import dev.sieve.ingest.CsvRows;
import dev.sieve.ingest.StableIds;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Fetches Brazil's list of politically exposed persons from the federal transparency portal (Portal
 * da Transparência) of the Comptroller General (CGU).
 *
 * <p>The download page lists the monthly files it offers in its script ({@code arquivos.push({"ano"
 * : "2026", "mes" : "10", ...})}); the provider picks the latest month and downloads {@code
 * download-de-dados/pep/YYYYMM}, a ZIP that holds one semicolon-separated Latin-1 CSV with the
 * masked CPF, name, function, level, body, and the start, end and end-of-grace-period dates of each
 * function. People stay on the list for five years after leaving office; rows whose grace period
 * has ended are left out. Rows of one person (same masked CPF and name) become one record with
 * every function; ids are {@code br-pep-} plus a hash of masked CPF and name. Tagged {@link
 * RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://portaldatransparencia.gov.br/download-de-dados/pep">Portal da
 *     Transparência, PEP download</a>
 */
public final class BrPepProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://portaldatransparencia.gov.br/download-de-dados/pep";
    private static final Pattern MONTH =
            Pattern.compile("\"ano\"\\s*:\\s*\"(\\d{4})\"\\s*,\\s*\"mes\"\\s*:\\s*\"(\\d{2})\"");
    private static final Pattern PREFIX = Pattern.compile("^\\([^)]*\\)\\s*");
    private static final DateTimeFormatter DMY = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final int MAX_ROLES = 6;

    /** Creates a provider that reads the Portal da Transparência PEP download. */
    public BrPepProvider() {
        super(ListSource.BR_PEP, URI.create(DEFAULT_URL), "application/zip");
    }

    /**
     * Creates a provider with a custom download page URI and HTTP client (for testing).
     *
     * @param uri the PEP download page
     * @param httpClient the HTTP client to use
     */
    public BrPepProvider(URI uri, HttpClient httpClient) {
        super(ListSource.BR_PEP, uri, "application/zip", httpClient, Duration.ofSeconds(300));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        HttpResponse<String> page =
                client.send(
                        HttpRequest.newBuilder(sourceUri())
                                .timeout(Duration.ofSeconds(60))
                                .header("User-Agent", "sieve-aml/1.0")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (page.statusCode() != 200) {
            throw new IOException(
                    "Brazil PEP download page failed [status=" + page.statusCode() + "]");
        }
        String month = latestMonth(page.body());
        if (month == null) {
            throw new IOException("Brazil PEP download page lists no monthly file");
        }
        URI file = URI.create(sourceUri() + "/" + month);
        log.info("Brazil PEP file chosen [month={}]", month);
        return builder.uri(file).GET().build();
    }

    /**
     * Finds the latest month the download page offers.
     *
     * @param html the download page
     * @return the month as {@code YYYYMM}, or {@code null} when the page lists none
     */
    static String latestMonth(String html) {
        Matcher m = MONTH.matcher(html);
        String latest = null;
        while (m.find()) {
            String month = m.group(1) + m.group(2);
            if (latest == null || month.compareTo(latest) > 0) {
                latest = month;
            }
        }
        return latest;
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(csv(body), LocalDate.now(ZoneOffset.UTC));
    }

    private static String csv(byte[] zip) {
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
                if (e.getName().toLowerCase(Locale.ROOT).endsWith(".csv")) {
                    return new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
                }
            }
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to read the Brazil PEP ZIP: " + e.getMessage(), ListSource.BR_PEP, e);
        }
        throw new ListIngestionException("Brazil PEP ZIP holds no CSV file", ListSource.BR_PEP);
    }

    /** One person's functions while the file is read. */
    private static final class Person {
        final String cpf;
        final String name;
        final List<String> roles = new ArrayList<>();
        final List<SanctionsProgram> programs = new ArrayList<>();
        int more;
        LocalDate since;

        Person(String cpf, String name) {
            this.cpf = cpf;
            this.name = name;
        }
    }

    /**
     * Builds the entities from the CSV text.
     *
     * @param text the CSV file
     * @param today the date the grace periods are checked against
     * @return one entity per person still in a function or its grace period
     */
    static List<SanctionedEntity> parse(String text, LocalDate today) {
        List<List<String>> rows = CsvRows.parse(text, ';');
        if (rows.isEmpty()) {
            throw new ListIngestionException("Brazil PEP file is empty", ListSource.BR_PEP);
        }
        Map<String, Integer> header = new HashMap<>();
        List<String> head = rows.get(0);
        for (int i = 0; i < head.size(); i++) {
            header.putIfAbsent(plain(head.get(i)), i);
        }
        if (!header.containsKey("nome_pep") || !header.containsKey("cpf")) {
            throw new ListIngestionException(
                    "Brazil PEP file has no CPF or name column; the format changed",
                    ListSource.BR_PEP);
        }
        Map<String, Person> people = new LinkedHashMap<>();
        for (List<String> row : rows.subList(1, rows.size())) {
            String rawName = field(header, row, "nome_pep");
            if (rawName == null) {
                continue;
            }
            String name = PREFIX.matcher(rawName).replaceFirst("").strip();
            if (name.isEmpty()) {
                continue;
            }
            LocalDate graceEnd = date(field(header, row, "data_fim_carencia"));
            if (graceEnd != null && graceEnd.isBefore(today)) {
                continue;
            }
            String cpf = field(header, row, "cpf");
            Person p =
                    people.computeIfAbsent(
                            (cpf == null ? "" : cpf) + "|" + name.toUpperCase(Locale.ROOT),
                            k -> new Person(cpf, name));
            String code = field(header, row, "sigla_funcao");
            String function = field(header, row, "descricao_funcao");
            String body = field(header, row, "nome_orgao");
            LocalDate start = date(field(header, row, "data_inicio_exercicio"));
            LocalDate end = date(field(header, row, "data_fim_exercicio"));
            if (start != null && (p.since == null || start.isBefore(p.since))) {
                p.since = start;
            }
            if (p.roles.size() >= MAX_ROLES) {
                p.more++;
                continue;
            }
            StringBuilder role = new StringBuilder(function == null ? "Public function" : function);
            if (code != null) {
                role.append(" (").append(code).append(')');
            }
            if (body != null) {
                role.append(", ").append(body);
            }
            if (start != null) {
                role.append(", from ").append(start);
            }
            if (end != null) {
                role.append(" to ").append(end);
            }
            p.roles.add(role.toString());
            if (code != null
                    && p.programs.stream().noneMatch(s -> s.code().equals("BR-PEP-" + code))) {
                p.programs.add(
                        new SanctionsProgram(
                                "BR-PEP-" + code,
                                function == null ? code : function,
                                ListSource.BR_PEP));
            }
        }
        if (people.isEmpty()) {
            throw new ListIngestionException(
                    "Brazil PEP file held no people; the format changed", ListSource.BR_PEP);
        }
        StableIds ids = new StableIds("br-pep-");
        List<SanctionedEntity> entities = new ArrayList<>(people.size());
        for (Person p : people.values()) {
            String remarks = String.join("; ", p.roles);
            if (p.more > 0) {
                remarks += "; and " + p.more + " more functions";
            }
            entities.add(
                    new SanctionedEntity(
                            ids.next(p.cpf, p.name),
                            EntityType.INDIVIDUAL,
                            ListSource.BR_PEP,
                            new NameInfo(
                                    p.name,
                                    null,
                                    null,
                                    null,
                                    null,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of("BR"),
                            List.of(),
                            List.of(),
                            List.of(),
                            remarks,
                            p.programs.isEmpty()
                                    ? List.of(
                                            new SanctionsProgram(
                                                    "BR-PEP",
                                                    "Politically exposed person",
                                                    ListSource.BR_PEP))
                                    : List.copyOf(p.programs),
                            p.since == null
                                    ? null
                                    : p.since.atStartOfDay(ZoneOffset.UTC).toInstant(),
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        return entities;
    }

    private static String plain(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .strip()
                .toLowerCase(Locale.ROOT);
    }

    private static LocalDate date(String value) {
        if (value == null || value.length() != 10 || value.charAt(2) != '/') {
            return null;
        }
        try {
            return LocalDate.parse(value, DMY);
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static String field(Map<String, Integer> header, List<String> row, String column) {
        Integer i = header.get(column);
        return i == null ? null : CsvRows.field(row, i);
    }
}
