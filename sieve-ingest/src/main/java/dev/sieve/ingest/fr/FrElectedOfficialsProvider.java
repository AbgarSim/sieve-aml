package dev.sieve.ingest.fr;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Gender;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Fetches France's national register of elected officials (Répertoire national des élus) from
 * data.gouv.fr, for the offices that make a politically exposed person, as PEP records.
 *
 * <p>The Ministry of the Interior publishes one semicolon-separated CSV file per kind of mandate in
 * the dataset {@code repertoire-national-des-elus-1}. The provider reads the dataset's resource
 * list from the data.gouv.fr API and fetches the files for deputies, senators, members of the
 * European Parliament elected in France, regional and departmental councillors, members of the
 * assemblies of Corsica and the overseas collectivities, and mayors. Municipal, intercommunal and
 * arrondissement councillors are left out. A person who holds several mandates (a mayor who is also
 * a departmental councillor) becomes one record with every role, keyed by family name, given name
 * and date of birth; ids are {@code fr-elu-} plus a hash of that key. Licence Ouverte 2.0. Tagged
 * {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://www.data.gouv.fr/fr/datasets/repertoire-national-des-elus-1/">Répertoire
 *     national des élus</a>
 */
public final class FrElectedOfficialsProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.data.gouv.fr/api/1/datasets/repertoire-national-des-elus-1/";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** The mandates read, by the file-name suffix the ministry uses. */
    enum Mandate {
        DEPUTY("-dep.csv", "FR-DEPUTE", "Member of the National Assembly (député)"),
        SENATOR("-sen.csv", "FR-SENATEUR", "Senator (sénateur)"),
        MEP("-rpe.csv", "FR-MEP", "Member of the European Parliament elected in France"),
        REGIONAL("-cr.csv", "FR-CONSEIL-REGIONAL", "Regional councillor (conseiller régional)"),
        DEPARTMENTAL(
                "-cd.csv",
                "FR-CONSEIL-DEPARTEMENTAL",
                "Departmental councillor (conseiller départemental)"),
        ASSEMBLY(
                "-ma.csv",
                "FR-ASSEMBLEE-TERRITORIALE",
                "Member of a territorial assembly (Corsica or overseas)"),
        MAYOR("-mai.csv", "FR-MAIRE", "Mayor (maire)");

        final String suffix;
        final String code;
        final String label;

        Mandate(String suffix, String code, String label) {
            this.suffix = suffix;
            this.code = code;
            this.label = label;
        }

        static Mandate of(String url) {
            for (Mandate m : values()) {
                if (url.endsWith(m.suffix)) {
                    return m;
                }
            }
            return null;
        }
    }

    private volatile Map<Mandate, String> files = Map.of();

    /** Creates a provider that reads the register from data.gouv.fr. */
    public FrElectedOfficialsProvider() {
        super(ListSource.FR_ELECTED_OFFICIALS, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom dataset URI and HTTP client (for testing).
     *
     * @param uri the data.gouv.fr API address of the dataset
     * @param httpClient the HTTP client to use
     */
    public FrElectedOfficialsProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.FR_ELECTED_OFFICIALS,
                uri,
                "application/json",
                httpClient,
                Duration.ofSeconds(120));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        Map<Mandate, URI> urls = resources(MAPPER.readTree(get(client, sourceUri())));
        if (urls.size() < Mandate.values().length) {
            throw new IOException(
                    "data.gouv.fr dataset lists only "
                            + urls.keySet()
                            + " of the register files; the dataset changed");
        }
        Map<Mandate, String> all = new LinkedHashMap<>();
        for (Map.Entry<Mandate, URI> e : urls.entrySet()) {
            all.put(e.getKey(), new String(get(client, e.getValue()), StandardCharsets.UTF_8));
        }
        log.info("French elected officials files fetched [files={}]", all.size());
        files = all;
        return builder.uri(sourceUri()).GET().build();
    }

    /**
     * Picks the register files to read from the dataset's resource list.
     *
     * @param dataset the data.gouv.fr dataset JSON
     * @return the file address for each mandate the dataset lists
     */
    static Map<Mandate, URI> resources(JsonNode dataset) {
        Map<Mandate, URI> urls = new LinkedHashMap<>();
        for (JsonNode r : dataset.path("resources")) {
            String url = r.path("url").asText("");
            Mandate m = Mandate.of(url);
            if (m != null && !urls.containsKey(m)) {
                urls.put(m, URI.create(url));
            }
        }
        return urls;
    }

    private static byte[] get(HttpClient client, URI uri) throws IOException, InterruptedException {
        HttpResponse<byte[]> r =
                client.send(
                        HttpRequest.newBuilder(uri)
                                .timeout(Duration.ofSeconds(120))
                                .header("User-Agent", "sieve-aml/1.0")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (r.statusCode() != 200) {
            throw new IOException(
                    "French elected officials download failed [uri="
                            + uri
                            + ", status="
                            + r.statusCode()
                            + "]");
        }
        return r.body();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        Map<Mandate, String> all = files;
        if (all.isEmpty()) {
            throw new ListIngestionException(
                    "French elected officials files were not fetched",
                    ListSource.FR_ELECTED_OFFICIALS);
        }
        return parse(all);
    }

    /** One person's mandates while the files are read. */
    private static final class Person {
        final String family;
        final String given;
        final LocalDate born;
        final String sex;
        final List<String> roles = new ArrayList<>();
        final Set<Mandate> mandates = new LinkedHashSet<>();
        LocalDate since;

        Person(String family, String given, LocalDate born, String sex) {
            this.family = family;
            this.given = given;
            this.born = born;
            this.sex = sex;
        }
    }

    /**
     * Builds the entities from the register files.
     *
     * @param files each mandate's CSV text
     * @return one entity per person
     */
    static List<SanctionedEntity> parse(Map<Mandate, String> files) {
        Map<String, Person> people = new LinkedHashMap<>();
        for (Map.Entry<Mandate, String> file : files.entrySet()) {
            Mandate mandate = file.getKey();
            List<List<String>> rows = CsvRows.parse(file.getValue(), ';');
            if (rows.isEmpty()) {
                continue;
            }
            Map<String, Integer> header = header(rows.get(0));
            if (!header.containsKey("nom de l'elu") || !header.containsKey("prenom de l'elu")) {
                throw new ListIngestionException(
                        "French register file "
                                + mandate.suffix
                                + " has no name columns; the format changed",
                        ListSource.FR_ELECTED_OFFICIALS);
            }
            for (List<String> row : rows.subList(1, rows.size())) {
                String family = field(header, row, "nom de l'elu");
                String given = field(header, row, "prenom de l'elu");
                if (family == null || given == null) {
                    continue;
                }
                LocalDate born = date(field(header, row, "date de naissance"));
                String key = family + "|" + given + "|" + born;
                Person p =
                        people.computeIfAbsent(
                                key.toLowerCase(Locale.ROOT),
                                k ->
                                        new Person(
                                                family,
                                                given,
                                                born,
                                                field(header, row, "code sexe")));
                p.mandates.add(mandate);
                p.roles.add(role(mandate, header, row));
                LocalDate start = date(field(header, row, "date de debut du mandat"));
                if (start != null && (p.since == null || start.isBefore(p.since))) {
                    p.since = start;
                }
            }
        }
        if (people.isEmpty()) {
            throw new ListIngestionException(
                    "French register files held no elected officials; the format changed",
                    ListSource.FR_ELECTED_OFFICIALS);
        }
        StableIds ids = new StableIds("fr-elu-");
        List<SanctionedEntity> entities = new ArrayList<>(people.size());
        for (Person p : people.values()) {
            entities.add(entity(ids.next(p.family, p.given, String.valueOf(p.born)), p));
        }
        return entities;
    }

    private static String role(Mandate mandate, Map<String, Integer> header, List<String> row) {
        StringBuilder role = new StringBuilder(mandate.label);
        String place =
                switch (mandate) {
                    case DEPUTY ->
                            join(
                                    field(header, row, "libelle de la circonscription legislative"),
                                    first(
                                            field(header, row, "libelle du departement"),
                                            field(
                                                    header,
                                                    row,
                                                    "libelle de la collectivite a statut particulier")));
                    case SENATOR ->
                            first(
                                    field(header, row, "libelle du departement"),
                                    field(
                                            header,
                                            row,
                                            "libelle de la collectivite a statut particulier"));
                    case REGIONAL -> field(header, row, "libelle de la region");
                    case DEPARTMENTAL ->
                            join(
                                    field(header, row, "libelle du canton"),
                                    field(header, row, "libelle du departement"));
                    case ASSEMBLY ->
                            first(
                                    field(
                                            header,
                                            row,
                                            "libelle de la collectivite a statut particulier"),
                                    field(header, row, "libelle de la region"));
                    case MAYOR ->
                            join(
                                    field(header, row, "libelle de la commune"),
                                    first(
                                            field(header, row, "libelle du departement"),
                                            field(
                                                    header,
                                                    row,
                                                    "libelle de la collectivite a statut particulier")));
                    case MEP -> null;
                };
        if (place != null) {
            role.append(", ").append(place);
        }
        String function = field(header, row, "libelle de la fonction");
        if (function != null) {
            role.append(" (").append(function).append(')');
        }
        return role.toString();
    }

    private static SanctionedEntity entity(String id, Person p) {
        String full = p.given + " " + p.family;
        List<SanctionsProgram> programs = new ArrayList<>();
        for (Mandate m : p.mandates) {
            programs.add(new SanctionsProgram(m.code, m.label, ListSource.FR_ELECTED_OFFICIALS));
        }
        SanctionedEntity entity =
                new SanctionedEntity(
                        id,
                        EntityType.INDIVIDUAL,
                        ListSource.FR_ELECTED_OFFICIALS,
                        new NameInfo(
                                full,
                                p.given,
                                p.family,
                                null,
                                null,
                                NameType.PRIMARY,
                                NameStrength.STRONG,
                                ScriptType.LATIN),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of("FR"),
                        List.of(),
                        p.born == null ? List.of() : List.of(p.born),
                        List.of(),
                        String.join("; ", p.roles),
                        programs,
                        p.since == null
                                ? null
                                : p.since.atStartOfDay(java.time.ZoneOffset.UTC).toInstant(),
                        Instant.now(),
                        Set.of(RiskTopic.PEP),
                        List.of());
        if ("M".equals(p.sex)) {
            return entity.withGender(Gender.MALE);
        }
        if ("F".equals(p.sex)) {
            return entity.withGender(Gender.FEMALE);
        }
        return entity;
    }

    private static Map<String, Integer> header(List<String> head) {
        Map<String, Integer> header = new HashMap<>();
        for (int i = 0; i < head.size(); i++) {
            header.putIfAbsent(plain(head.get(i)), i);
        }
        return header;
    }

    /** Lower case, accents dropped, runs of spaces collapsed. */
    static String plain(String s) {
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return n.replace('’', '\'').replaceAll("\\s+", " ").strip().toLowerCase(Locale.ROOT);
    }

    private static String first(String a, String b) {
        return a != null ? a : b;
    }

    private static String join(String a, String b) {
        if (a == null) {
            return b;
        }
        return b == null ? a : a + " (" + b + ")";
    }

    private static LocalDate date(String value) {
        if (value == null || value.length() < 10) {
            return null;
        }
        try {
            return LocalDate.parse(value.substring(0, 10));
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static String field(Map<String, Integer> header, List<String> row, String column) {
        Integer i = header.get(column);
        return i == null ? null : CsvRows.field(row, i);
    }
}
