package dev.sieve.ingest.debka;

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
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.StableIds;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the people Germany's Federal Criminal Police Office (Bundeskriminalamt, BKA) publishes as
 * wanted for arrest ("Fahndungen zur Festnahme").
 *
 * <p>The BKA has no download. Its search form, filtered to known people ({@code
 * cl2Categories_Art=bekannte_person}), lists every named suspect on one page as a teaser with name,
 * offence, crime scene and time. Wanted people the BKA cannot name (the "unbekannte Personen",
 * shown only as photos) are left out, as there is no name to screen against.
 *
 * <p>Date and place of birth, nationality, sex, aliases and the portrait appear only on each case
 * page, so those pages are read while the request is built. A case page that fails to load leaves
 * its person without those details rather than failing the list. The offence becomes the program,
 * crime scene, time and whereabouts go into the remarks, and ids are {@code de-bka-} plus a hash of
 * the case page's path.
 *
 * @see <a href="https://www.bka.de/DE/IhreSicherheit/Fahndungen/fahndungen_node.html">BKA
 *     Fahndungen</a>
 */
public final class BkaWantedProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.bka.de/SiteGlobals/Forms/Suche/Fahndungsliste_Personenfahndung_Formular.html"
                    + "?nn=231778&cl2Categories_Art=bekannte_person&facetted=true";

    private static final Pattern ROW =
            Pattern.compile(
                    "(?s)<li class=\"js-dynamiclist-element\">(.*?)(?=<li class=\"js-dynamiclist-element\">|</ul>)");
    private static final Pattern HREF =
            Pattern.compile("<a class=\"js-hover-link\" href=\"([^\"]+)\"");
    private static final Pattern IMG = Pattern.compile("<img src=\"([^\"]+)\"");
    private static final Pattern ROW_FIELD =
            Pattern.compile(
                    "(?s)<span class=\"textContainer__row-label\">(.*?)</span>\\s*"
                            + "<span class=\"textContainer__row-content\">(.*?)</span>");
    private static final Pattern DETAIL_SPAN =
            Pattern.compile(
                    "(?s)<span class=\"(label|value) c-(?:label|value)-detailinfos[^\"]*\">(.*?)</span>");
    private static final Pattern PORTRAIT =
            Pattern.compile("(?s)<p class=\"picture[^\"]*\"[^>]*>.*?<img src=\"([^\"]+)\"");
    private static final Pattern CREDIT = Pattern.compile("(?s)<cite>(.*?)</cite>");
    private static final Pattern UPDATED =
            Pattern.compile("Letzte Aktualisierung:\\s*(\\d{1,2}\\. [^\\s<]+ \\d{4})");
    private static final Pattern BIRTH_NAME = Pattern.compile("\\s+geb\\..*$");
    private static final Pattern ACADEMIC_TITLE = Pattern.compile("^(?:(?:Dr|Prof)\\.\\s*)+");
    private static final Pattern TAG = Pattern.compile("<[^>]+>");
    private static final Pattern NUMERIC_ENTITY = Pattern.compile("&#(x?)([0-9a-fA-F]+);");
    private static final DateTimeFormatter BIRTH_DATE = DateTimeFormatter.ofPattern("dd.MM.uuuu");
    private static final DateTimeFormatter UPDATED_DATE =
            DateTimeFormatter.ofPattern("d. MMMM uuuu", Locale.GERMAN);
    private static final String CREDIT_DEFAULT = "Bundeskriminalamt";

    /** What a case page adds to its list row. */
    record Details(
            List<NameInfo> aliases,
            List<LocalDate> datesOfBirth,
            String unparsedBirthDate,
            List<String> placesOfBirth,
            List<String> nationalities,
            Gender gender,
            String whereabouts,
            EntityImage portrait,
            Instant updated) {

        static final Details NONE =
                new Details(
                        List.of(), List.of(), null, List.of(), List.of(), null, null, null, null);
    }

    private volatile Map<String, Details> details = Map.of();

    /** Creates a provider that reads the BKA's list of named wanted people. */
    public BkaWantedProvider() {
        super(ListSource.DE_BKA_WANTED, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom list URI and HTTP client (for testing).
     *
     * @param listUri the list page
     * @param httpClient the HTTP client to use for requests
     */
    public BkaWantedProvider(URI listUri, HttpClient httpClient) {
        super(ListSource.DE_BKA_WANTED, listUri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        Map<String, Details> found = new HashMap<>();
        HttpResponse<byte[]> list = client.send(get(sourceUri()), bodyHandler());
        if (list.statusCode() == 200) {
            Matcher row = ROW.matcher(new String(list.body(), StandardCharsets.UTF_8));
            while (row.find()) {
                Matcher href = HREF.matcher(row.group(1));
                if (href.find() && !found.containsKey(href.group(1))) {
                    String page = href.group(1);
                    Details casePage = fetchDetails(client, page);
                    if (casePage != null) {
                        found.put(page, casePage);
                    }
                }
            }
        }
        details = found;
        return builder.GET().build();
    }

    private Details fetchDetails(HttpClient client, String page) throws InterruptedException {
        URI uri;
        try {
            uri = sourceUri().resolve(page);
        } catch (IllegalArgumentException e) {
            log.warn("BKA case page skipped [page={}, error={}]", page, e.getMessage());
            return null;
        }
        try {
            HttpResponse<byte[]> response = client.send(get(uri), bodyHandler());
            if (response.statusCode() == 200) {
                return parseDetails(
                        new String(response.body(), StandardCharsets.UTF_8), uri.toString());
            }
            log.warn("BKA case page skipped [uri={}, status={}]", uri, response.statusCode());
        } catch (IOException e) {
            log.warn("BKA case page skipped [uri={}, error={}]", uri, e.getMessage());
        }
        return null;
    }

    private static HttpRequest get(URI uri) {
        return HttpRequest.newBuilder()
                .uri(uri)
                .timeout(Duration.ofSeconds(60))
                .header("Accept", "text/html")
                .header("User-Agent", "sieve-aml/1.0")
                .GET()
                .build();
    }

    private static HttpResponse.BodyHandler<byte[]> bodyHandler() {
        return HttpResponse.BodyHandlers.ofByteArray();
    }

    /**
     * Reads the personal details, portrait and update date from a case page.
     *
     * @param html the case page
     * @param pageUrl the case page's address, credited with the portrait
     * @return the details found, with empty lists or {@code null} for what is missing
     */
    static Details parseDetails(String html, String pageUrl) {
        Map<String, List<String>> fields = new LinkedHashMap<>();
        String label = null;
        Matcher span = DETAIL_SPAN.matcher(html);
        while (span.find()) {
            String content = text(span.group(2));
            if ("label".equals(span.group(1))) {
                label = content.replaceAll(":$", "").strip();
            } else if (label != null && !content.isEmpty()) {
                fields.computeIfAbsent(label, k -> new ArrayList<>()).add(content);
            }
        }

        List<LocalDate> datesOfBirth = new ArrayList<>();
        String unparsedBirthDate = null;
        for (String value : fields.getOrDefault("Geburtsdatum", List.of())) {
            try {
                datesOfBirth.add(LocalDate.parse(value, BIRTH_DATE));
            } catch (DateTimeParseException e) {
                // Entries such as "15.05. / Geburtsjahr unbekannt" carry no full date.
                unparsedBirthDate = value;
            }
        }
        List<String> placesOfBirth = new ArrayList<>();
        for (String value : fields.getOrDefault("Geburtsort", List.of())) {
            if (!"unbekannt".equalsIgnoreCase(value)) {
                placesOfBirth.add(value);
            }
        }
        List<String> nationalities = new ArrayList<>();
        for (String value : fields.getOrDefault("Staatsangehörigkeit", List.of())) {
            for (String part : value.split(",")) {
                String nationality = part.strip();
                if (!nationality.isEmpty() && !nationalities.contains(nationality)) {
                    nationalities.add(nationality);
                }
            }
        }
        Gender gender = null;
        for (String value : fields.getOrDefault("Geschlecht", List.of())) {
            gender =
                    switch (value.toLowerCase(Locale.ROOT)) {
                        case "männlich" -> Gender.MALE;
                        case "weiblich" -> Gender.FEMALE;
                        default -> gender;
                    };
        }
        List<NameInfo> aliases = new ArrayList<>();
        for (String value : fields.getOrDefault("Alias", List.of())) {
            aliases.addAll(aliases(value));
        }
        String whereabouts = null;
        for (String value : fields.getOrDefault("Aufenthaltsort", List.of())) {
            if (!"unbekannt".equalsIgnoreCase(value)) {
                whereabouts = value;
            }
        }

        EntityImage portrait = null;
        Matcher picture = PORTRAIT.matcher(html);
        if (picture.find()) {
            String url = text(picture.group(1));
            Matcher cite = CREDIT.matcher(html.substring(picture.end()));
            String credit = CREDIT_DEFAULT;
            if (cite.find() && cite.start() < 2000) {
                credit = text(cite.group(1)).replaceFirst("^©\\s*", "");
            }
            portrait = new EntityImage(url, null, pageUrl, credit, null);
        }

        Instant updated = null;
        Matcher date = UPDATED.matcher(html);
        if (date.find()) {
            try {
                updated =
                        LocalDate.parse(date.group(1), UPDATED_DATE)
                                .atStartOfDay(ZoneOffset.UTC)
                                .toInstant();
            } catch (DateTimeParseException e) {
                updated = null;
            }
        }
        return new Details(
                aliases,
                datesOfBirth,
                unparsedBirthDate,
                placesOfBirth,
                nationalities,
                gender,
                whereabouts,
                portrait,
                updated);
    }

    /**
     * Splits an alias field. Most list nicknames or full names separated by commas; a field that
     * gives a birth date ("Stuever, Michael geb. 18.01.1970, Müller, Carsten") lists family and
     * given name pairs instead.
     */
    static List<NameInfo> aliases(String value) {
        String[] parts = value.split(",");
        List<String> names = new ArrayList<>();
        if (value.contains(" geb.") && parts.length % 2 == 0) {
            for (int i = 0; i < parts.length; i += 2) {
                String family = parts[i].strip();
                String given = BIRTH_NAME.matcher(parts[i + 1].strip()).replaceAll("").strip();
                names.add((given + " " + family).strip());
            }
        } else {
            for (String part : parts) {
                names.add(BIRTH_NAME.matcher(part.strip()).replaceAll("").strip());
            }
        }
        List<NameInfo> aliases = new ArrayList<>();
        for (String name : names) {
            if (!name.isEmpty()) {
                // A single word is a nickname or online handle; a full name is a strong alias.
                NameStrength strength =
                        name.contains(" ") ? NameStrength.STRONG : NameStrength.WEAK;
                aliases.add(
                        new NameInfo(name, null, null, null, null, NameType.AKA, strength, null));
            }
        }
        return aliases;
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        String html = new String(responseBody, StandardCharsets.UTF_8);
        StableIds ids = new StableIds("de-bka-");
        List<SanctionedEntity> entities = new ArrayList<>();
        int rows = 0;
        Matcher row = ROW.matcher(html);
        while (row.find()) {
            rows++;
            SanctionedEntity entity = parseRow(row.group(1), ids);
            if (entity != null) {
                entities.add(entity);
            }
        }
        if (rows == 0) {
            throw new ListIngestionException(
                    "BKA wanted list has no result rows; the page layout may have changed",
                    ListSource.DE_BKA_WANTED);
        }
        return entities;
    }

    private SanctionedEntity parseRow(String row, StableIds ids) {
        Matcher href = HREF.matcher(row);
        if (!href.find()) {
            return null;
        }
        String page = href.group(1);
        Map<String, String> fields = new HashMap<>();
        Matcher field = ROW_FIELD.matcher(row);
        while (field.find()) {
            String label = text(field.group(1)).replaceAll(":$", "").strip();
            String value = text(field.group(2));
            if (!label.isEmpty() && !value.isEmpty()) {
                fields.putIfAbsent(label, value);
            }
        }
        String title = fields.get("Nachname, Vorname");
        if (title == null) {
            return null;
        }

        // Rows read "FAMILY, Given"; the full name puts the given name first.
        String family = title;
        String given = null;
        int comma = title.indexOf(',');
        if (comma > 0) {
            family = title.substring(0, comma).strip();
            given = ACADEMIC_TITLE.matcher(title.substring(comma + 1).strip()).replaceAll("");
            given = given.isBlank() ? null : given.strip();
        }
        String fullName = given == null ? family : given + " " + family;
        NameInfo primary =
                new NameInfo(
                        fullName,
                        given,
                        family,
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        null);

        Details casePage = details.getOrDefault(page, Details.NONE);
        String offence = fields.get("Delikt");
        List<SanctionsProgram> programs =
                offence == null
                        ? List.of()
                        : List.of(new SanctionsProgram(offence, offence, ListSource.DE_BKA_WANTED));
        String pageUrl = sourceUri().resolve(page).toString();

        List<EntityImage> images = new ArrayList<>();
        if (casePage.portrait() != null) {
            images.add(casePage.portrait());
        } else {
            Matcher teaser = IMG.matcher(row);
            if (teaser.find()) {
                images.add(
                        new EntityImage(
                                sourceUri().resolve(text(teaser.group(1))).toString(),
                                null,
                                pageUrl,
                                CREDIT_DEFAULT,
                                null));
            }
        }

        return new SanctionedEntity(
                        ids.next(URI.create(pageUrl).getPath()),
                        EntityType.INDIVIDUAL,
                        ListSource.DE_BKA_WANTED,
                        primary,
                        casePage.aliases(),
                        List.of(),
                        List.of(),
                        casePage.nationalities(),
                        List.of(),
                        casePage.datesOfBirth(),
                        casePage.placesOfBirth(),
                        remarks(fields, casePage),
                        programs,
                        null,
                        casePage.updated() != null ? casePage.updated() : Instant.now(),
                        Set.of(RiskTopic.WANTED),
                        List.of())
                .withGender(casePage.gender())
                .withImages(images)
                .withLinks(
                        List.of(
                                new EntityLink(
                                        pageUrl, "BKA wanted notice", LinkKind.SOURCE_PAGE, null)));
    }

    private static String remarks(Map<String, String> fields, Details casePage) {
        StringJoiner joiner = new StringJoiner("\n");
        String scene = fields.get("Tatort");
        if (scene != null) {
            joiner.add("Crime scene: " + scene);
        }
        String time = fields.get("Tatzeit");
        if (time != null) {
            joiner.add("Time of offence: " + time);
        }
        String whereabouts =
                casePage.whereabouts() != null
                        ? casePage.whereabouts()
                        : fields.get("Aufenthaltsort");
        if (whereabouts != null && !"unbekannt".equalsIgnoreCase(whereabouts)) {
            joiner.add("Whereabouts: " + whereabouts);
        }
        if (casePage.unparsedBirthDate() != null) {
            joiner.add("Date of birth: " + casePage.unparsedBirthDate());
        }
        return joiner.length() == 0 ? null : joiner.toString();
    }

    private static String text(String html) {
        String plain = TAG.matcher(html).replaceAll(" ");
        Matcher entity = NUMERIC_ENTITY.matcher(plain);
        StringBuilder decoded = new StringBuilder();
        while (entity.find()) {
            int code = Integer.parseInt(entity.group(2), entity.group(1).isEmpty() ? 10 : 16);
            entity.appendReplacement(decoded, Matcher.quoteReplacement(Character.toString(code)));
        }
        entity.appendTail(decoded);
        plain =
                decoded.toString()
                        .replace("&nbsp;", " ")
                        .replace("&quot;", "\"")
                        .replace("&apos;", "'")
                        .replace("&ouml;", "ö")
                        .replace("&auml;", "ä")
                        .replace("&uuml;", "ü")
                        .replace("&szlig;", "ß")
                        .replace("&lt;", "<")
                        .replace("&gt;", ">")
                        .replace("&amp;", "&");
        return plain.replaceAll("\\s+", " ").strip();
    }
}
