package dev.sieve.ingest.cz;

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
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.HtmlTables;
import dev.sieve.ingest.StableIds;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the Czech national list of terrorists, the annex to Government Regulation No. 210/2008
 * Coll. on special measures to combat terrorism.
 *
 * <p>The regulation applies EU Common Position 2001/931/CFSP nationally: it bans providing goods
 * and services to the 31 people and 18 groups in its annex. The current consolidated text is read
 * from e-Sbírka, the Czech official Collection of Laws, in three steps: the document id of the
 * version, a request for its informative consolidated text as JSON, and the file itself. Each annex
 * point ({@code Bod_Dd}) becomes one entity.
 *
 * <p>People's points read "SURNAMES, Given names, born on d.m.yyyy in place (country), identity
 * card No. N – remark"; the birth date and place, and the Spanish identity card number, are parsed
 * out. Groups' points list their names in quotation marks: the first is the primary name, the
 * others (other names, acronyms, Czech translations) are aliases. Ids are {@code cz-terror-} plus a
 * hash of the name.
 *
 * @see <a href="https://www.e-sbirka.cz/sb/2008/210">Regulation 210/2008 Coll. on e-Sbírka</a>
 */
public final class CzTerroristsProvider extends AbstractListProvider {

    /** The e-Sbírka host. */
    public static final String DEFAULT_URL = "https://e-sbirka.gov.cz";

    /** The current version of the regulation (in force since 1 April 2009). */
    static final String VERSION = "/sb/2008/210/2009-04-01";

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final SanctionsProgram PROGRAM =
            new SanctionsProgram(
                    "CZ NV 210/2008",
                    "Government Regulation 210/2008 Coll. on special measures to combat terrorism",
                    ListSource.CZ_TERRORISTS);

    private static final Pattern PERSON =
            Pattern.compile(
                    "^\\d+\\.\\s*(?<family>[^,]+),\\s*(?<given>[^,]+),\\s*narozen[a]?\\s+dne\\s+"
                            + "(?<d>\\d{1,2})\\.\\s*(?<m>\\d{1,2})\\.\\s*(?<y>\\d{4})\\s+(?<place>.+?)"
                            + "(?:,\\s*průkaz totožnosti č\\.\\s*(?<id>[\\d.]+))?\\s*(?:[–-]\\s*(?<rest>.*))?$");
    private static final Pattern NUMBER = Pattern.compile("^\\d+\\.\\s*");
    private static final Pattern QUOTED = Pattern.compile("„([^“”\"]+)[“”\"]");
    private static final Pattern IN_PARENS = Pattern.compile("\\(([^()]*)\\)");

    /** Creates a provider that reads e-Sbírka. */
    public CzTerroristsProvider() {
        super(ListSource.CZ_TERRORISTS, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom host and HTTP client (for testing).
     *
     * @param host the e-Sbírka host
     * @param httpClient the HTTP client to use for requests
     */
    public CzTerroristsProvider(URI host, HttpClient httpClient) {
        super(
                ListSource.CZ_TERRORISTS,
                host,
                "application/json",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        String documentId =
                get(
                                client,
                                sourceUri()
                                        + "/sbr-cache/dokumenty-sbirky/"
                                        + URLEncoder.encode(VERSION, StandardCharsets.UTF_8)
                                        + "/id")
                        .replace("\"", "")
                        .strip();
        if (!documentId.matches("\\d+")) {
            throw new IOException("Unexpected e-Sbírka document id: " + documentId);
        }
        JsonNode file = null;
        for (int attempt = 0; attempt < 6; attempt++) {
            file =
                    MAPPER.readTree(
                            get(
                                    client,
                                    sourceUri()
                                            + "/sbr-cache/stahni/informativni-zneni/"
                                            + documentId
                                            + "/JSON"));
            if ("OK".equals(file.path("stavPozadavku").asText())) {
                break;
            }
            Thread.sleep(2_000);
        }
        String fileId = file == null ? "" : file.path("id").asText();
        if (!"OK".equals(file.path("stavPozadavku").asText()) || fileId.isEmpty()) {
            throw new IOException("e-Sbírka did not prepare the consolidated text: " + file);
        }
        return builder.uri(URI.create(sourceUri() + "/souborove-sluzby/soubory/" + fileId))
                .GET()
                .build();
    }

    private static String get(HttpClient client, String uri)
            throws IOException, InterruptedException {
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(URI.create(uri))
                                .timeout(Duration.ofSeconds(60))
                                .header("Accept", "application/json")
                                .header("User-Agent", "sieve-aml/1.0")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() != 200) {
            throw new IOException("e-Sbírka " + uri + " answered " + response.statusCode());
        }
        return response.body();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        try {
            List<SanctionedEntity> entities = parse(MAPPER.readTree(responseBody));
            if (entities.isEmpty()) {
                throw new ListIngestionException(
                        "No annex points in the regulation text", ListSource.CZ_TERRORISTS);
            }
            return entities;
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to read the regulation text: " + e.getMessage(),
                    ListSource.CZ_TERRORISTS,
                    e);
        }
    }

    /**
     * Reads the annex points of the consolidated text.
     *
     * @param document the e-Sbírka JSON document
     * @return one entity per person or group
     */
    static List<SanctionedEntity> parse(JsonNode document) {
        StableIds ids = new StableIds("cz-terror-");
        Instant now = Instant.now();
        List<SanctionedEntity> entities = new ArrayList<>();
        boolean groups = false;
        for (JsonNode fragment : document.path("fragmenty")) {
            String type = fragment.path("typ").asText();
            String text =
                    fragment.path("xhtml").isTextual()
                            ? HtmlTables.text(fragment.path("xhtml").asText()).strip()
                            : "";
            if (type.equals("Nadpis_pod")) {
                groups = text.toLowerCase().contains("skupiny");
            }
            if (!type.equals("Bod_Dd") || text.isEmpty()) {
                continue;
            }
            SanctionedEntity entity = groups ? group(text, ids, now) : person(text, ids, now);
            if (entity != null) {
                entities.add(entity);
            }
        }
        return entities;
    }

    private static SanctionedEntity person(String text, StableIds ids, Instant now) {
        Matcher m = PERSON.matcher(text);
        if (!m.matches()) {
            String name = NUMBER.matcher(text).replaceFirst("").split("[,–]")[0].strip();
            return name.isEmpty()
                    ? null
                    : entity(
                            ids.next(name),
                            EntityType.INDIVIDUAL,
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
                            List.of(),
                            List.of(),
                            List.of(),
                            text,
                            now);
        }
        String family = m.group("family").strip();
        String given = m.group("given").strip();
        String full = given + " " + family;
        LocalDate born = null;
        try {
            born =
                    LocalDate.of(
                            Integer.parseInt(m.group("y")),
                            Integer.parseInt(m.group("m")),
                            Integer.parseInt(m.group("d")));
        } catch (DateTimeException e) {
            // Leave the birth date out when the text holds an impossible one.
        }
        String place = m.group("place").replaceFirst("^(v|ve)\\s+", "").strip();
        List<Identifier> identifiers =
                m.group("id") == null
                        ? List.of()
                        : List.of(
                                new Identifier(
                                        IdentifierType.NATIONAL_ID,
                                        m.group("id"),
                                        "ES",
                                        "Identity card"));
        String rest = m.group("rest");
        return entity(
                ids.next(full),
                EntityType.INDIVIDUAL,
                new NameInfo(
                        full,
                        given,
                        family,
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        null),
                List.of(),
                identifiers,
                born == null ? List.of() : List.of(born),
                List.of(place),
                rest == null ? null : rest.strip(),
                now);
    }

    private static SanctionedEntity group(String text, StableIds ids, Instant now) {
        String body = NUMBER.matcher(text).replaceFirst("");
        int semicolon = body.indexOf(';');
        String names = semicolon < 0 ? body : body.substring(0, semicolon);
        String remark = semicolon < 0 ? null : body.substring(semicolon + 1).strip();
        Set<String> all = new LinkedHashSet<>();
        Matcher q = QUOTED.matcher(names);
        while (q.find()) {
            all.add(q.group(1).strip());
        }
        Matcher p = IN_PARENS.matcher(names);
        while (p.find()) {
            String inner = p.group(1).strip();
            if (!inner.isEmpty() && !inner.contains("„")) {
                all.add(inner);
            }
        }
        if (all.isEmpty()) {
            return null;
        }
        List<String> list = new ArrayList<>(all);
        String primary = list.get(0);
        List<NameInfo> aliases = new ArrayList<>();
        for (String alias : list.subList(1, list.size())) {
            aliases.add(new NameInfo(alias, null, null, null, null, NameType.AKA, null, null));
        }
        return entity(
                ids.next(primary),
                EntityType.ORGANIZATION,
                new NameInfo(
                        primary,
                        null,
                        null,
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        null),
                aliases,
                List.of(),
                List.of(),
                List.of(),
                remark,
                now);
    }

    private static SanctionedEntity entity(
            String id,
            EntityType type,
            NameInfo name,
            List<NameInfo> aliases,
            List<Identifier> identifiers,
            List<LocalDate> born,
            List<String> places,
            String remarks,
            Instant now) {
        return new SanctionedEntity(
                id,
                type,
                ListSource.CZ_TERRORISTS,
                name,
                aliases,
                List.of(),
                identifiers,
                List.of(),
                List.of(),
                born,
                places,
                remarks,
                List.of(PROGRAM),
                null,
                now,
                Set.of(RiskTopic.SANCTION),
                List.of());
    }
}
