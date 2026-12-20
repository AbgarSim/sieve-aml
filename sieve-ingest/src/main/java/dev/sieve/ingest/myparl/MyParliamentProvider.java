package dev.sieve.ingest.myparl;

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
import dev.sieve.ingest.HtmlTables;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the members of both houses of the Parliament of Malaysia from the Parliament's lists of
 * members, as politically exposed persons.
 *
 * <p>The Dewan Rakyat page ({@code ahli-dewan.html?uweb=dr}) lists each member with the honorific
 * "YB" or "YAB", the coalition, the seat number (such as {@code P078}) and the seat's name; the
 * Speaker is listed with no seat. The page also lists the Secretary of the house, who is not a
 * member and has no "YB" honorific, so is left out. The Dewan Negara page ({@code
 * ahli-dewan-dn.html?uweb=dn}) lists each senator as "name, YB Senator title" with the party and
 * whether the King appointed the senator or a State Legislative Assembly elected them. Leading
 * honorifics and titles (YB, Tan Sri, Dato' Seri, Dr., Puan and so on) are kept as the title and
 * left out of the name. Photos are not read and the lists publish no date of birth. Ids are {@code
 * my-dr-} or {@code my-dn-} plus the Parliament's member id. Tagged {@link RiskTopic#PEP}, so the
 * public site does not publish these records.
 *
 * @see <a href="https://www.parlimen.gov.my/ahli-dewan.html?uweb=dr&lang=en">Parliament of
 *     Malaysia, members of the Dewan Rakyat</a>
 */
public final class MyParliamentProvider extends AbstractListProvider {

    private static final String BASE = "https://www.parlimen.gov.my/";
    private static final Pattern ITEM = Pattern.compile("<li>(.*?)</li>", Pattern.DOTALL);
    private static final Pattern LINK =
            Pattern.compile("href=\"profile-ahli\\.html\\?uweb=(dr|dn)&(?:amp;)?id=(\\d+)\"");
    private static final Pattern NAME =
            Pattern.compile("<span class=\"first-name\">(.*?)</span>", Pattern.DOTALL);
    private static final Pattern CAUCUS =
            Pattern.compile("<div class=\"caucus\">(.*?)</div>", Pattern.DOTALL);
    private static final Pattern SEAT =
            Pattern.compile("<div class=\"constituency\">(.*?)</div>", Pattern.DOTALL);
    private static final Pattern PROVINCE =
            Pattern.compile("<div class=\"province\">(.*?)</div>", Pattern.DOTALL);
    private static final Pattern HONORIFIC =
            Pattern.compile(
                    "^(YAB|YB|Senator|Tan Sri|Tun|Toh Puan|Dato['’]? S(?:e)?ri|Datuk S(?:e)?ri"
                            + "|Datuk Patinggi|Datuk Amar|Datin Paduka|Dato['’]?|Datuk|Datin"
                            + "|Dr\\.?|Ir\\.?|Ts\\.?|Sr\\.?|Ar\\.?|Prof\\.?|Profesor|Haji|Hajah"
                            + "|Hj\\.?|Hjh\\.?|Ustaz|Ustazah|Kapten|Puan|Tuan|Cik|Encik)\\s+");
    private static final Pattern COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);

    private final URI senateUri;
    private volatile byte[] senate = new byte[0];

    /** Creates a provider that reads both houses' lists of members. */
    public MyParliamentProvider() {
        super(
                ListSource.MY_PARLIAMENT,
                URI.create(BASE + "ahli-dewan.html?uweb=dr&lang=en"),
                "text/html");
        this.senateUri = URI.create(BASE + "ahli-dewan-dn.html?uweb=dn&lang=en");
    }

    /**
     * Creates a provider with custom URIs and HTTP client (for testing).
     *
     * @param houseUri the Dewan Rakyat list
     * @param senateUri the Dewan Negara list
     * @param httpClient the HTTP client to use
     */
    public MyParliamentProvider(URI houseUri, URI senateUri, HttpClient httpClient) {
        super(ListSource.MY_PARLIAMENT, houseUri, "text/html", httpClient, Duration.ofSeconds(60));
        this.senateUri = senateUri;
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        HttpResponse<byte[]> response =
                client.send(
                        HttpRequest.newBuilder()
                                .uri(senateUri)
                                .timeout(Duration.ofSeconds(60))
                                .header("Accept", "text/html")
                                .header("User-Agent", "sieve-aml/1.0")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) {
            throw new IOException(
                    "Malaysian Dewan Negara list download failed [uri="
                            + senateUri
                            + ", status="
                            + response.statusCode()
                            + "]");
        }
        senate = response.body();
        return builder.GET().build();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(
                new String(body, StandardCharsets.UTF_8),
                new String(senate, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from both houses' lists.
     *
     * @param house the Dewan Rakyat page
     * @param senate the Dewan Negara page
     * @return one entity per member
     * @throws ListIngestionException if either page lists no member
     */
    static List<SanctionedEntity> parse(String house, String senate) throws ListIngestionException {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        int before = entities.size();
        read(house, "dr", seen, entities);
        if (entities.size() == before) {
            throw new ListIngestionException(
                    "Malaysian Dewan Rakyat list had no members; the page changed",
                    ListSource.MY_PARLIAMENT);
        }
        before = entities.size();
        read(senate, "dn", seen, entities);
        if (entities.size() == before) {
            throw new ListIngestionException(
                    "Malaysian Dewan Negara list had no members; the page changed",
                    ListSource.MY_PARLIAMENT);
        }
        return entities;
    }

    private static void read(
            String html, String house, Set<String> seen, List<SanctionedEntity> entities) {
        Matcher item = ITEM.matcher(COMMENT.matcher(html).replaceAll(""));
        while (item.find()) {
            String block = item.group(1);
            Matcher link = LINK.matcher(block);
            Matcher n = NAME.matcher(block);
            if (!link.find() || !link.group(1).equals(house) || !n.find()) {
                continue;
            }
            String id = "my-" + house + "-" + link.group(2);
            String shown = HtmlTables.text(n.group(1));
            String titles;
            String rest;
            if (house.equals("dn")) {
                int comma = shown.lastIndexOf(", YB");
                if (comma < 0) {
                    continue;
                }
                rest = shown.substring(0, comma).strip();
                titles = shown.substring(comma + 2).strip();
            } else {
                if (!shown.startsWith("YB ") && !shown.startsWith("YAB ")) {
                    continue;
                }
                rest = shown;
                titles = "";
            }
            StringBuilder title = new StringBuilder(titles);
            Matcher h = HONORIFIC.matcher(rest);
            while (h.find()) {
                if (!title.isEmpty()) {
                    title.append(' ');
                }
                title.append(h.group(1));
                rest = rest.substring(h.end());
                h = HONORIFIC.matcher(rest);
            }
            if (rest.isBlank() || !seen.add(id)) {
                continue;
            }
            String caucus = field(CAUCUS, block);
            String province = field(PROVINCE, block);
            String role;
            String program;
            String programName;
            if (house.equals("dn")) {
                program = "MY-DN";
                programName = "Member of the Dewan Negara (Senate) of Malaysia";
                role = "Senator of Malaysia" + (province.isEmpty() ? "" : ", " + lower(province));
            } else {
                program = "MY-DR";
                programName = "Member of the Dewan Rakyat (House of Representatives) of Malaysia";
                String seat = field(SEAT, block);
                role =
                        seat.isEmpty()
                                ? "Listed by the Dewan Rakyat of Malaysia with no seat"
                                : "Member of the Dewan Rakyat of Malaysia for "
                                        + (province.isEmpty()
                                                ? seat
                                                : province + " (" + seat + ")");
            }
            if (!caucus.isEmpty()) {
                role = role + "; " + caucus;
            }
            entities.add(
                    new SanctionedEntity(
                            id,
                            EntityType.INDIVIDUAL,
                            ListSource.MY_PARLIAMENT,
                            new NameInfo(
                                    rest.strip(),
                                    null,
                                    null,
                                    null,
                                    title.isEmpty() ? null : title.toString(),
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of("MY"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role,
                            List.of(
                                    new SanctionsProgram(
                                            program, programName, ListSource.MY_PARLIAMENT)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
    }

    private static String lower(String province) {
        return province.isEmpty()
                ? province
                : Character.toLowerCase(province.charAt(0)) + province.substring(1);
    }

    private static String field(Pattern pattern, String block) {
        Matcher m = pattern.matcher(block);
        return m.find() ? HtmlTables.text(m.group(1)) : "";
    }
}
