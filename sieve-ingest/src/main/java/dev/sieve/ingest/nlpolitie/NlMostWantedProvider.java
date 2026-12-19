package dev.sieve.ingest.nlpolitie;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityImage;
import dev.sieve.core.model.EntityLink;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.LinkKind;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.StableIds;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the Dutch police's national most wanted list (Nationale Opsporingslijst), as published in
 * English on {@code politie.nl}.
 *
 * <p>The site has no download. Its pages are drawn from a content API the site serves to every
 * visitor ({@code /hl-content}), which answers the list page as JSON, nine people a page. Each
 * person's case page, read from the same API while the request is built, adds date and place of
 * birth, nationality, sex and the names the person is also known as. A case page that fails to load
 * leaves its person without those details rather than failing the list.
 *
 * <p>Nicknames in brackets after the name ("Igor Vsevolodovich Girkin (Strelkov or Perviy)") become
 * aliases, the place the person was last seen goes into the remarks, and the published photo is
 * kept unless the site blurs it. Ids are {@code nl-politie-} plus a hash of the case page's path.
 *
 * @see <a href="https://www.politie.nl/en/wanted/most-wanted-list">Most wanted list</a>
 */
public final class NlMostWantedProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.politie.nl/hl-content";
    private static final String SITE = "https://www.politie.nl/en";
    private static final String LIST_PATH = "/wanted/most-wanted-list";
    private static final int MAX_PAGES = 20;

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern BRACKETS = Pattern.compile("\\s*\\(([^)]*)\\)\\s*$");
    private static final Pattern ALIAS_SEPARATOR =
            Pattern.compile("\\s*(?:,|\\bor\\b|\\band\\b)\\s*");
    private static final DateTimeFormatter BIRTH_DATE = DateTimeFormatter.ofPattern("d-M-uuuu");

    /** What a case page adds to its list entry. */
    record Details(
            List<NameInfo> aliases,
            List<LocalDate> datesOfBirth,
            List<String> placesOfBirth,
            List<String> nationalities,
            Gender gender,
            boolean solved) {

        static final Details NONE =
                new Details(List.of(), List.of(), List.of(), List.of(), null, false);
    }

    private volatile List<byte[]> laterPages = List.of();
    private volatile Map<String, Details> details = Map.of();

    /** Creates a provider that reads the list from politie.nl. */
    public NlMostWantedProvider() {
        super(ListSource.NL_MOST_WANTED, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom content API URI and HTTP client (for testing).
     *
     * @param apiUri the content endpoint, without query parameters
     * @param httpClient the HTTP client to use for requests
     */
    public NlMostWantedProvider(URI apiUri, HttpClient httpClient) {
        super(
                ListSource.NL_MOST_WANTED,
                apiUri,
                "application/json",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        List<byte[]> pages = new ArrayList<>();
        List<String> paths = new ArrayList<>();
        int total = Integer.MAX_VALUE;
        for (int page = 1; page <= MAX_PAGES && paths.size() < total; page++) {
            HttpResponse<byte[]> response = client.send(get(pageUri(page)), bodyHandler());
            if (response.statusCode() != 200) {
                throw new IOException(
                        "Politie most wanted page "
                                + page
                                + " download failed [status="
                                + response.statusCode()
                                + "]");
            }
            JsonNode models = listModels(MAPPER.readTree(response.body()));
            JsonNode documents = models == null ? null : models.get("overzichtDocuments");
            if (documents == null || !documents.isArray() || documents.isEmpty()) {
                break;
            }
            total = models.path("totalResults").asInt(Integer.MAX_VALUE);
            if (page > 1) {
                pages.add(response.body());
            }
            for (JsonNode document : documents) {
                String path = text(document, "url");
                if (path != null) {
                    paths.add(path);
                }
            }
        }
        Map<String, Details> found = new HashMap<>();
        for (String path : paths) {
            if (!found.containsKey(path)) {
                Details casePage = fetchDetails(client, path);
                if (casePage != null) {
                    found.put(path, casePage);
                }
            }
        }
        laterPages = pages;
        details = found;
        return builder.uri(pageUri(1)).GET().build();
    }

    private Details fetchDetails(HttpClient client, String path) throws InterruptedException {
        URI uri = contentUri(path);
        try {
            HttpResponse<byte[]> response = client.send(get(uri), bodyHandler());
            if (response.statusCode() == 200) {
                return parseDetails(MAPPER.readTree(response.body()));
            }
            log.warn("Politie case page skipped [uri={}, status={}]", uri, response.statusCode());
        } catch (IOException e) {
            log.warn("Politie case page skipped [uri={}, error={}]", uri, e.getMessage());
        }
        return null;
    }

    private URI pageUri(int page) {
        return contentUri(LIST_PATH + "?page=" + page);
    }

    private URI contentUri(String path) {
        return URI.create(
                sourceUri() + "?locale=en&url=" + URLEncoder.encode(path, StandardCharsets.UTF_8));
    }

    private static HttpRequest get(URI uri) {
        return HttpRequest.newBuilder()
                .uri(uri)
                .timeout(Duration.ofSeconds(60))
                .header("Accept", "application/json")
                .header("User-Agent", "sieve-aml/1.0")
                .GET()
                .build();
    }

    private static HttpResponse.BodyHandler<byte[]> bodyHandler() {
        return HttpResponse.BodyHandlers.ofByteArray();
    }

    /** Returns the list component's models from a page answer, or {@code null}. */
    private static JsonNode listModels(JsonNode root) {
        for (JsonNode node : root.path("page")) {
            JsonNode models = node.path("models");
            if (models.has("overzichtDocuments")) {
                return models;
            }
        }
        return null;
    }

    /**
     * Reads the personal details from a case page's content answer.
     *
     * @param root the case page's JSON
     * @return the details found, with empty lists or {@code null} for what is missing
     */
    static Details parseDetails(JsonNode root) {
        JsonNode data = null;
        for (JsonNode node : root.path("page")) {
            if ("document".equals(node.path("type").asText())) {
                data = node.path("data");
                break;
            }
        }
        if (data == null) {
            return Details.NONE;
        }
        Map<String, List<String>> fields = new LinkedHashMap<>();
        for (JsonNode block : data.path("signalement")) {
            for (JsonNode property : block.path("eigenschappen")) {
                String label = text(property, "label");
                String value = text(property, "waarde");
                if (label != null && value != null) {
                    fields.computeIfAbsent(label.toLowerCase(Locale.ROOT), k -> new ArrayList<>())
                            .add(value);
                }
            }
        }

        List<NameInfo> aliases = new ArrayList<>();
        for (String value : fields.getOrDefault("also known as", List.of())) {
            aliases.addAll(aliases(value, false));
        }
        for (String value : fields.getOrDefault("nicknames", List.of())) {
            aliases.addAll(aliases(value, true));
        }
        List<LocalDate> datesOfBirth = new ArrayList<>();
        for (String value : fields.getOrDefault("date of birth", List.of())) {
            try {
                datesOfBirth.add(LocalDate.parse(value.replace(" ", ""), BIRTH_DATE));
            } catch (DateTimeParseException e) {
                // A date the page gives only in part is left out.
            }
        }
        List<String> nationalities = new ArrayList<>();
        for (String value : fields.getOrDefault("nationality", List.of())) {
            for (String part : value.split("[/,]")) {
                String nationality = part.strip();
                if (!nationality.isEmpty() && !nationalities.contains(nationality)) {
                    nationalities.add(nationality);
                }
            }
        }
        Gender gender = null;
        for (String label : List.of("sex", "gender")) {
            for (String value : fields.getOrDefault(label, List.of())) {
                gender = Gender.parse(value).orElse(gender);
            }
        }
        return new Details(
                aliases,
                datesOfBirth,
                fields.getOrDefault("place of birth", List.of()),
                nationalities,
                gender,
                data.path("opgelost").asBoolean(false));
    }

    /**
     * Splits a list of other names ("Bolle Jos, Omar Sharif and Umar Sherrif."). A single word is a
     * nickname and a weak alias; a full name is a strong alias unless the page calls them all
     * nicknames.
     */
    static List<NameInfo> aliases(String value, boolean nicknames) {
        List<NameInfo> aliases = new ArrayList<>();
        for (String part : ALIAS_SEPARATOR.split(value.strip().replaceAll("\\.$", ""))) {
            String name = part.strip();
            // Spelling variants written with slashes ("Omar/Umar Sharif/Sherrif") are not one name.
            if (name.isEmpty() || name.contains("/")) {
                continue;
            }
            NameStrength strength =
                    nicknames || !name.contains(" ") ? NameStrength.WEAK : NameStrength.STRONG;
            aliases.add(new NameInfo(name, null, null, null, null, NameType.AKA, strength, null));
        }
        return aliases;
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        List<byte[]> pages = new ArrayList<>();
        pages.add(responseBody);
        pages.addAll(laterPages);
        StableIds ids = new StableIds("nl-politie-");
        List<SanctionedEntity> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (byte[] page : pages) {
            JsonNode root;
            try {
                root = MAPPER.readTree(page);
            } catch (IOException e) {
                throw new ListIngestionException(
                        "Failed to parse politie.nl JSON: " + e.getMessage(),
                        ListSource.NL_MOST_WANTED,
                        e);
            }
            JsonNode models = listModels(root);
            if (models == null) {
                throw new ListIngestionException(
                        "politie.nl answer has no list documents; the page layout may have changed",
                        ListSource.NL_MOST_WANTED);
            }
            for (JsonNode document : models.path("overzichtDocuments")) {
                String path = text(document, "url");
                if (path != null && seen.add(path)) {
                    SanctionedEntity entity = parseDocument(document, root.path("page"), ids);
                    if (entity != null) {
                        result.add(entity);
                    }
                }
            }
        }
        return result;
    }

    private SanctionedEntity parseDocument(JsonNode document, JsonNode pageMap, StableIds ids) {
        String title = text(document, "title");
        String path = text(document, "url");
        if (title == null || document.path("slachtoffer").asBoolean(false)) {
            return null;
        }
        Details casePage = details.getOrDefault(path, Details.NONE);
        if (casePage.solved()) {
            return null;
        }

        // Nicknames in brackets after the name become aliases.
        List<NameInfo> aliases = new ArrayList<>();
        String name = title;
        Matcher brackets = BRACKETS.matcher(title);
        if (brackets.find()) {
            name = title.substring(0, brackets.start()).strip();
            aliases.addAll(aliases(brackets.group(1), false));
        }
        Set<String> known = new HashSet<>();
        known.add(name.toLowerCase(Locale.ROOT));
        aliases.removeIf(a -> !known.add(a.fullName().toLowerCase(Locale.ROOT)));
        for (NameInfo alias : casePage.aliases()) {
            if (known.add(alias.fullName().toLowerCase(Locale.ROOT))) {
                aliases.add(alias);
            }
        }
        NameInfo primary =
                new NameInfo(
                        name, null, null, null, null, NameType.PRIMARY, NameStrength.STRONG, null);

        String pageUrl = SITE + path;
        StringJoiner remarks = new StringJoiner("\n");
        String location = text(document, "location");
        if (location != null) {
            remarks.add("Last seen in: " + location);
        }
        JsonNode updated = document.get("date");
        Instant lastUpdated =
                updated != null && updated.isNumber()
                        ? Instant.ofEpochMilli(updated.asLong())
                        : Instant.now();

        return new SanctionedEntity(
                        ids.next(path),
                        EntityType.INDIVIDUAL,
                        ListSource.NL_MOST_WANTED,
                        primary,
                        aliases,
                        List.of(),
                        List.of(),
                        casePage.nationalities(),
                        List.of(),
                        casePage.datesOfBirth(),
                        casePage.placesOfBirth(),
                        remarks.length() == 0 ? null : remarks.toString(),
                        List.of(),
                        null,
                        lastUpdated,
                        Set.of(RiskTopic.WANTED),
                        List.of())
                .withGender(casePage.gender())
                .withImages(images(document.path("image"), pageMap, pageUrl))
                .withLinks(
                        List.of(
                                new EntityLink(
                                        pageUrl,
                                        "Politie most wanted page",
                                        LinkKind.SOURCE_PAGE,
                                        null)));
    }

    /** The list photo, unless the site blurs it, resolved from the answer's image set. */
    static List<EntityImage> images(JsonNode image, JsonNode pageMap, String pageUrl) {
        if (image.path("blurred").asBoolean(false)) {
            return List.of();
        }
        String ref = text(image.path("image"), "$ref");
        if (ref == null) {
            return List.of();
        }
        JsonNode set = pageMap.path(ref.substring(ref.lastIndexOf('/') + 1)).path("data");
        String original = text(set.path("original").path("links").path("site"), "href");
        if (original == null) {
            return List.of();
        }
        String thumbnail = text(set.path("thumbnail").path("links").path("site"), "href");
        return List.of(new EntityImage(original, thumbnail, pageUrl, "Politie", null));
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || value.isContainerNode()) {
            return null;
        }
        String s = value.asText().strip();
        return s.isEmpty() ? null : s;
    }
}
