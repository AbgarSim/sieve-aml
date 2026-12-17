package dev.sieve.ingest.ua;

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
import dev.sieve.core.model.VesselDetails;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.HtmlTables;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches War and Sanctions, the portal of Ukraine's Defence Intelligence (GUR) that names the
 * vessels, ship masters, companies and people it finds supporting russia's war against Ukraine.
 *
 * <p>The portal has no bulk download, so the provider reads the list pages of each section ({@code
 * /en/<section>?page=N}, twelve or twenty-four cards a page) and takes what the cards show: names,
 * IMO numbers, flags and ship types for vessels; date of birth, citizenship and tax number for ship
 * masters; registration and tax numbers for companies; role and description for people. The
 * portal's sections that republish partners' sanctions lists, and the weapons parts catalogue, are
 * not read. A vessel listed in more than one section becomes one entity keyed by IMO number; a
 * company or person in several sections becomes one entity keyed by the portal's own id. Ids are
 * {@code ua-gur-imo-<IMO>}, {@code ua-gur-c<id>} and {@code ua-gur-p<id>}.
 *
 * @see <a href="https://war-sanctions.gur.gov.ua/en">War and Sanctions</a>
 */
public final class UaGurProvider extends AbstractListProvider {

    /** The portal's English home page. */
    public static final String DEFAULT_URL = "https://war-sanctions.gur.gov.ua/en";

    private static final int MAX_PAGES = 400;
    private static final int PARALLEL = 4;

    /** What a section lists. */
    enum Kind {
        VESSEL,
        CAPTAIN,
        COMPANY,
        PERSON
    }

    /** One list section of the portal. */
    record Section(String path, Kind kind, String title) {}

    static final List<Section> SECTIONS =
            List.of(
                    new Section("transport/ships", Kind.VESSEL, "Marine vessels"),
                    new Section("transport/shadow-fleet", Kind.VESSEL, "Shadow fleet"),
                    new Section("transport/captains", Kind.CAPTAIN, "Ship masters"),
                    new Section(
                            "components/companies",
                            Kind.COMPANY,
                            "Enterprises making weapons components"),
                    new Section("uav/companies", Kind.COMPANY, "Unmanned systems makers"),
                    new Section("rostec", Kind.COMPANY, "Rostec companies"),
                    new Section("finances/companies", Kind.COMPANY, "War finances"),
                    new Section("executives", Kind.PERSON, "Managers of war"),
                    new Section("scientists/persons", Kind.PERSON, "Engineers of aggression"),
                    new Section("kidnappers/persons", Kind.PERSON, "Kidnappers of children"),
                    new Section("propaganda/persons", Kind.PERSON, "Mouthpieces of the Kremlin"),
                    new Section("sport/persons", Kind.PERSON, "Champions of terror"));

    private static final Pattern PAGE = Pattern.compile("[?&]page=(\\d+)");
    private static final Pattern PAIR =
            Pattern.compile(
                    "<div class=\"col-4[^\"]*\">(.*?)</div>\\s*<div class=\"col-8[^\"]*\">(.*?)</div>\\s*</div>",
                    Pattern.DOTALL);
    private static final Pattern IMG_ALT = Pattern.compile("<img[^>]*\\balt=\"([^\"]*)\"");
    private static final Pattern PHOTO_ID =
            Pattern.compile("/static/uploads/(?:person|company)/\\d+/\\d+/(\\d+)_");
    private static final Pattern MEDIUM =
            Pattern.compile("<div class=\"font-weight-medium[^\"]*\">(.*?)</div>", Pattern.DOTALL);
    private static final Pattern ROLE =
            Pattern.compile(
                    "<div class=\"(?:yellow|font-size-1 yellow[^\"]*)\">(.*?)</div>",
                    Pattern.DOTALL);
    private static final Pattern DESCRIPTION =
            Pattern.compile(
                    "<div class=\"long-text-multiline text-left\">(.*?)</div>", Pattern.DOTALL);
    private static final Pattern DATE = Pattern.compile("(\\d{2})\\.(\\d{2})\\.(\\d{4})");
    private static final Pattern IMO = Pattern.compile("\\b(\\d{7})\\b");
    private static final int DESCRIPTION_LIMIT = 400;

    private volatile List<Page> pages = List.of();

    /** One fetched list page. */
    record Page(Section section, String html) {}

    /** One card read from a list page. */
    record Card(
            Section section,
            String portalId,
            String name,
            Map<String, String> fields,
            String role,
            String description) {}

    /** Creates a provider that reads the portal. */
    public UaGurProvider() {
        super(ListSource.UA_GUR, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom base URI and HTTP client (for testing).
     *
     * @param baseUri the portal's English home page
     * @param httpClient the HTTP client to use
     */
    public UaGurProvider(URI baseUri, HttpClient httpClient) {
        super(ListSource.UA_GUR, baseUri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    /** A failed page starts the whole download again. */
    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        List<Page> fetched = new ArrayList<>();
        Semaphore permits = new Semaphore(PARALLEL);
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (Section section : SECTIONS) {
                String first = get(client, pageUri(section, 1));
                fetched.add(new Page(section, first));
                int last = Math.min(lastPage(first), MAX_PAGES);
                List<Future<String>> rest = new ArrayList<>();
                for (int n = 2; n <= last; n++) {
                    URI uri = pageUri(section, n);
                    rest.add(
                            pool.submit(
                                    () -> {
                                        permits.acquire();
                                        try {
                                            return get(client, uri);
                                        } finally {
                                            permits.release();
                                        }
                                    }));
                }
                for (Future<String> f : rest) {
                    fetched.add(new Page(section, f.get()));
                }
            }
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            throw cause instanceof IOException io ? io : new IOException(cause);
        }
        log.info("UA GUR pages fetched [pages={}]", fetched.size());
        pages = fetched;
        return builder.GET().build();
    }

    private URI pageUri(Section section, int page) {
        return URI.create(sourceUri() + "/" + section.path() + "?page=" + page);
    }

    private static String get(HttpClient client, URI uri) throws IOException, InterruptedException {
        HttpResponse<byte[]> response =
                client.send(
                        HttpRequest.newBuilder(uri)
                                .timeout(Duration.ofSeconds(60))
                                .header("User-Agent", "sieve-aml/1.0")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) {
            throw new IOException(
                    "War and Sanctions page failed [uri="
                            + uri
                            + ", status="
                            + response.statusCode()
                            + "]");
        }
        return new String(response.body(), StandardCharsets.UTF_8);
    }

    /** The highest page number the pagination links to, or 1. */
    static int lastPage(String html) {
        int last = 1;
        Matcher m = PAGE.matcher(html);
        while (m.find()) {
            last = Math.max(last, Integer.parseInt(m.group(1)));
        }
        return last;
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        List<Card> cards = new ArrayList<>();
        for (Page page : pages) {
            cards.addAll(cards(page.section(), page.html()));
        }
        if (cards.isEmpty()) {
            throw new ListIngestionException(
                    "War and Sanctions pages held no cards", ListSource.UA_GUR);
        }
        return build(cards);
    }

    /**
     * Reads the cards of one list page.
     *
     * @param section the section the page belongs to
     * @param html the page
     * @return the cards in page order
     */
    static List<Card> cards(Section section, String html) {
        int start = html.indexOf("id=\"main-grid\"");
        if (start < 0) {
            return List.of();
        }
        int end = html.indexOf("class=\"pagination", start);
        String grid = html.substring(start, end < 0 ? html.length() : end);
        Pattern marker =
                Pattern.compile(
                        "<a\\b[^>]*href=\"[^\"]*/en/"
                                + Pattern.quote(section.path())
                                + "/(\\d+)\"|<div class=\"[^\"]*css-captain[^\"]*\">");
        Matcher m = marker.matcher(grid);
        List<Integer> starts = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        while (m.find()) {
            starts.add(m.start());
            ids.add(m.group(1));
        }
        List<Card> cards = new ArrayList<>();
        for (int i = 0; i < starts.size(); i++) {
            String chunk =
                    grid.substring(
                            starts.get(i),
                            i + 1 < starts.size() ? starts.get(i + 1) : grid.length());
            Card card = card(section, ids.get(i), chunk);
            if (card != null) {
                cards.add(card);
            }
        }
        return cards;
    }

    private static Card card(Section section, String urlId, String chunk) {
        Map<String, String> fields = new LinkedHashMap<>();
        Matcher p = PAIR.matcher(chunk);
        while (p.find()) {
            String label = HtmlTables.text(p.group(1));
            List<String> lines = new ArrayList<>(HtmlTables.lines(p.group(2)));
            lines.removeIf(l -> l.equals("/"));
            String value = String.join("; ", lines);
            if (!label.isEmpty() && !value.isEmpty()) {
                fields.putIfAbsent(label, value);
            }
        }
        String name = fields.getOrDefault("Name", fields.get("Ship name"));
        if (name == null) {
            Matcher n = MEDIUM.matcher(chunk);
            if (n.find()) {
                name = HtmlTables.text(n.group(1));
            }
        }
        if (name == null || name.isEmpty()) {
            Matcher a = IMG_ALT.matcher(chunk);
            if (a.find()) {
                name = HtmlTables.text(a.group(1));
            }
        }
        if (name == null || name.isEmpty()) {
            return null;
        }
        String id = urlId;
        Matcher photo = PHOTO_ID.matcher(chunk);
        if (photo.find() && section.kind() != Kind.VESSEL) {
            id = photo.group(1);
        }
        String role = null;
        String description = null;
        if (fields.isEmpty()) {
            Matcher r = ROLE.matcher(chunk);
            if (r.find()) {
                role = blank(HtmlTables.text(r.group(1)));
            }
        }
        Matcher d = DESCRIPTION.matcher(chunk);
        if (d.find()) {
            description = blank(HtmlTables.text(d.group(1)));
        }
        return new Card(section, id, name, fields, role, description);
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    /**
     * Joins cards into entities.
     *
     * @param cards the cards of every page
     * @return one entity per vessel, company or person
     */
    static List<SanctionedEntity> build(List<Card> cards) {
        Map<String, Builder> byKey = new LinkedHashMap<>();
        for (Card card : cards) {
            String key;
            if (card.section().kind() == Kind.VESSEL) {
                String imo = imo(card.fields().get("IMO"));
                key = imo != null ? "imo-" + imo : "v" + card.portalId();
            } else if (card.section().kind() == Kind.COMPANY) {
                key = "c" + card.portalId();
            } else {
                key = "p" + card.portalId();
            }
            if (key.endsWith("null")) {
                key = key.charAt(0) + Integer.toHexString(card.name().hashCode());
            }
            byKey.computeIfAbsent(key, Builder::new).add(card);
        }
        Instant now = Instant.now();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Builder b : byKey.values()) {
            entities.add(b.build(now));
        }
        return entities;
    }

    private static String imo(String value) {
        if (value == null) {
            return null;
        }
        Matcher m = IMO.matcher(value);
        return m.find() ? m.group(1) : null;
    }

    private static LocalDate date(String value) {
        if (value == null) {
            return null;
        }
        Matcher m = DATE.matcher(value);
        if (!m.find()) {
            return null;
        }
        try {
            return LocalDate.of(
                    Integer.parseInt(m.group(3)),
                    Integer.parseInt(m.group(2)),
                    Integer.parseInt(m.group(1)));
        } catch (DateTimeException e) {
            return null;
        }
    }

    /** Collects the cards of one vessel, company or person. */
    private static final class Builder {
        private final String key;
        private Card first;
        private final Set<String> aliases = new LinkedHashSet<>();
        private final Set<String> sections = new LinkedHashSet<>();
        private final List<Identifier> identifiers = new ArrayList<>();
        private final Set<String> identifierValues = new LinkedHashSet<>();
        private final Set<String> citizenships = new LinkedHashSet<>();
        private final List<LocalDate> births = new ArrayList<>();
        private final List<String> remarks = new ArrayList<>();
        private final Set<RiskTopic> topics = EnumSet.of(RiskTopic.SANCTION_LINKED);
        private String flag;
        private String shipType;

        Builder(String key) {
            this.key = key;
        }

        void add(Card card) {
            if (first == null) {
                first = card;
            } else if (!card.name().equalsIgnoreCase(first.name())) {
                aliases.add(card.name());
            }
            sections.add(card.section().title());
            if (card.section().path().startsWith("kidnappers")) {
                topics.add(RiskTopic.CRIME);
            }
            Map<String, String> f = card.fields();
            String imo = imo(f.get("IMO"));
            if (imo != null) {
                identifier(IdentifierType.IMO_NUMBER, imo, null, null);
            }
            if (f.get("Flag (current)") != null && flag == null) {
                flag = f.get("Flag (current)");
            }
            if (f.get("Ship type") != null && shipType == null) {
                shipType = f.get("Ship type");
            }
            for (String label : List.of("Registration number", "PSRN")) {
                if (f.get(label) != null) {
                    identifier(IdentifierType.REGISTRATION_NUMBER, f.get(label), "RU", "PSRN");
                }
            }
            if (f.get("RNTRN") != null) {
                identifier(IdentifierType.TAX_ID, f.get("RNTRN"), "RU", "RNTRN");
            }
            String both = f.get("PSRN / RNTRN");
            if (both != null) {
                String[] parts = both.split("/");
                identifier(IdentifierType.REGISTRATION_NUMBER, parts[0], "RU", "PSRN");
                if (parts.length > 1) {
                    identifier(IdentifierType.TAX_ID, parts[1], "RU", "RNTRN");
                }
            }
            if (f.get("SWIFT") != null) {
                identifier(IdentifierType.SWIFT_BIC, f.get("SWIFT"), null, null);
            }
            String citizenship = f.get("Citizenship");
            if (citizenship != null) {
                citizenships.add(citizenship);
            }
            LocalDate born = date(f.get("Date and place of birth"));
            if (born != null && !births.contains(born)) {
                births.add(born);
            }
            List<String> parts = new ArrayList<>();
            parts.add(card.section().title());
            if (card.role() != null) {
                parts.add(card.role());
            }
            for (String label :
                    List.of(
                            "Category",
                            "Master of the vessel",
                            "Ship category",
                            "Products",
                            "Means of destruction",
                            "Sanctions",
                            "Sanctions jurisdictions")) {
                if (f.get(label) != null) {
                    parts.add(label + ": " + f.get(label));
                }
            }
            if (card.description() != null) {
                String d = card.description();
                parts.add(
                        d.length() > DESCRIPTION_LIMIT
                                ? d.substring(0, DESCRIPTION_LIMIT) + "…"
                                : d);
            }
            remarks.add(String.join(". ", parts));
        }

        private void identifier(IdentifierType type, String value, String country, String remark) {
            String v = value == null ? "" : value.replaceAll("\\s+", "").strip();
            if (!v.isEmpty() && identifierValues.add(type + ":" + v)) {
                identifiers.add(new Identifier(type, v, country, remark));
            }
        }

        SanctionedEntity build(Instant now) {
            Kind kind = first.section().kind();
            EntityType type =
                    switch (kind) {
                        case VESSEL -> EntityType.VESSEL;
                        case COMPANY -> EntityType.ENTITY;
                        case CAPTAIN, PERSON -> EntityType.INDIVIDUAL;
                    };
            List<NameInfo> aliasNames = new ArrayList<>();
            for (String alias : aliases) {
                aliasNames.add(
                        new NameInfo(alias, null, null, null, null, NameType.AKA, null, null));
            }
            List<SanctionsProgram> programs = new ArrayList<>();
            for (String section : sections) {
                programs.add(new SanctionsProgram("UA-GUR", section, ListSource.UA_GUR));
            }
            VesselDetails vessel =
                    kind == Kind.VESSEL && (flag != null || shipType != null)
                            ? new VesselDetails(flag, shipType, null, null, null)
                            : null;
            return new SanctionedEntity(
                    "ua-gur-" + key.toLowerCase(Locale.ROOT),
                    type,
                    ListSource.UA_GUR,
                    new NameInfo(
                            first.name(),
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
                    List.copyOf(citizenships),
                    births,
                    List.of(),
                    null,
                    null,
                    String.join("\n", remarks),
                    List.of(),
                    vessel,
                    programs,
                    null,
                    now,
                    Set.copyOf(topics),
                    List.of(),
                    List.of());
        }
    }
}
