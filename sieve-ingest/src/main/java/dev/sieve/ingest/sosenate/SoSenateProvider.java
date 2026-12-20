package dev.sieve.ingest.sosenate;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityImage;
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
import dev.sieve.ingest.StableIds;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * Fetches the senators of the Upper House of the Federal Parliament of Somalia from the Senate's
 * page of senators, as politically exposed persons.
 *
 * <p>The page shows the Senate's leadership (chair, deputy chairs and whips) as cards whose "View
 * More" button carries each senator's name, date of birth and federal member state in {@code data-}
 * attributes, and every other sitting senator in a script array {@code const senators = [ ... ]}
 * with name, date of birth, member state and photo. The page also holds a separate {@code
 * formerSenators} array, which this provider does not read. Ids are {@code so-sen-} plus a hash of
 * the name, as the page gives no id. Dates of birth are kept when written as "23 Oct 1963", or when
 * a day/month/year date reads one way only (the page mixes day-first and month-first dates); a bare
 * year or an ambiguous date is left out. Tagged {@link RiskTopic#PEP}, so the public site does not
 * publish these records.
 *
 * @see <a href="https://senate.gov.so/the-senators/">Senate of Somalia, the senators</a>
 */
public final class SoSenateProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://senate.gov.so/the-senators/";
    private static final String ROLE =
            "Member of the Upper House of the Federal Parliament of Somalia";
    private static final Pattern LEADER_ROLE =
            Pattern.compile("<div class=\"(?:leader|whip)-role\">([^<]*)</div>");
    private static final Pattern BUTTON = Pattern.compile("<button\\b[^>]*>");
    private static final Pattern FIELD = Pattern.compile("\\b(\\w+):\\s*\"([^\"]*)\"");
    private static final Pattern OBJECT = Pattern.compile("\\{([^{}]*)\\}");
    private static final Pattern NICKNAME = Pattern.compile("^(.*?)\\s*\\(([^()]+)\\)$");
    private static final Pattern SLASH_DATE = Pattern.compile("(\\d{1,2})/(\\d{1,2})/(\\d{4})");
    private static final DateTimeFormatter WORD_DATE =
            DateTimeFormatter.ofPattern("d MMM uuuu", Locale.ENGLISH);

    /** Creates a provider that reads the Senate's page of senators. */
    public SoSenateProvider() {
        super(ListSource.SO_SENATE, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the page of senators
     * @param httpClient the HTTP client to use
     */
    public SoSenateProvider(URI uri, HttpClient httpClient) {
        super(ListSource.SO_SENATE, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(gunzipIfNeeded(body), StandardCharsets.UTF_8));
    }

    /**
     * Returns the body unpacked when the site sent it gzip-compressed: the Senate's server
     * compresses every answer, even to clients that did not ask for it.
     *
     * @param body the response body
     * @return the plain body
     * @throws ListIngestionException when the compressed body cannot be read
     */
    static byte[] gunzipIfNeeded(byte[] body) throws ListIngestionException {
        if (body.length < 2 || (body[0] & 0xff) != 0x1f || (body[1] & 0xff) != 0x8b) {
            return body;
        }
        try (var in = new GZIPInputStream(new ByteArrayInputStream(body))) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Somalia Senate page could not be unpacked", ListSource.SO_SENATE, e);
        }
    }

    /**
     * Builds the entities from the page of senators.
     *
     * @param html the page
     * @return one entity per sitting senator, leadership first, each once
     * @throws ListIngestionException if the page lists no senators
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        StableIds ids = new StableIds("so-sen-");
        Set<String> seen = new HashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher role = LEADER_ROLE.matcher(html);
        while (role.find()) {
            Matcher button = BUTTON.matcher(html);
            if (!button.find(role.end())) {
                continue;
            }
            String tag = button.group();
            add(
                    entities,
                    seen,
                    ids,
                    attr(tag, "data-name"),
                    attr(tag, "data-dob"),
                    attr(tag, "data-region"),
                    HtmlTables.text(role.group(1)),
                    null);
        }
        int start = html.indexOf("const senators = [");
        if (start >= 0) {
            int end = html.indexOf("];", start);
            Matcher object = OBJECT.matcher(html.substring(start, end < 0 ? html.length() : end));
            while (object.find()) {
                Map<String, String> fields = new LinkedHashMap<>();
                Matcher f = FIELD.matcher(object.group(1));
                while (f.find()) {
                    fields.putIfAbsent(f.group(1), f.group(2));
                }
                add(
                        entities,
                        seen,
                        ids,
                        fields.get("name"),
                        fields.get("dob"),
                        fields.get("region"),
                        null,
                        fields.get("img"));
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Somalia Senate page listed no senators; the page changed",
                    ListSource.SO_SENATE);
        }
        return entities;
    }

    private static void add(
            List<SanctionedEntity> entities,
            Set<String> seen,
            StableIds ids,
            String rawName,
            String dob,
            String rawRegion,
            String office,
            String img) {
        if (rawName == null) {
            return;
        }
        String published = HtmlTables.text(rawName).replaceFirst("^Sen\\.\\s*", "").strip();
        if (published.isEmpty() || !seen.add(published.toLowerCase(Locale.ROOT))) {
            return;
        }
        String name = published;
        List<NameInfo> aliases = List.of();
        Matcher nick = NICKNAME.matcher(published);
        if (nick.matches() && !nick.group(1).isEmpty()) {
            name = nick.group(1);
            aliases =
                    List.of(
                            new NameInfo(
                                    nick.group(2).strip(),
                                    null,
                                    null,
                                    null,
                                    null,
                                    NameType.AKA,
                                    NameStrength.WEAK,
                                    ScriptType.LATIN));
        }
        StringBuilder remarks = new StringBuilder(ROLE);
        String region = region(rawRegion);
        if (region != null) {
            remarks.append(" for ").append(region);
        }
        if (office != null && !office.isEmpty()) {
            remarks.append("; ").append(office);
        }
        LocalDate born = birthDate(dob);
        SanctionedEntity entity =
                new SanctionedEntity(
                        ids.next(published),
                        EntityType.INDIVIDUAL,
                        ListSource.SO_SENATE,
                        new NameInfo(
                                name,
                                null,
                                null,
                                null,
                                null,
                                NameType.PRIMARY,
                                NameStrength.STRONG,
                                ScriptType.LATIN),
                        aliases,
                        List.of(),
                        List.of(),
                        List.of("SO"),
                        List.of(),
                        born == null ? List.of() : List.of(born),
                        List.of(),
                        remarks.toString(),
                        List.of(new SanctionsProgram("SO-SENATE", ROLE, ListSource.SO_SENATE)),
                        null,
                        Instant.now(),
                        Set.of(RiskTopic.PEP),
                        List.of());
        if (img != null && img.startsWith("https://")) {
            entity =
                    entity.withImages(
                            List.of(
                                    new EntityImage(
                                            img.strip(),
                                            null,
                                            DEFAULT_URL,
                                            "Senate of Somalia",
                                            null)));
        }
        entities.add(entity);
    }

    /**
     * Reads a date of birth as the page writes it.
     *
     * @param s the value, such as {@code 23 Oct 1963}, {@code 27/01/1970} or {@code 5/15/1951}
     * @return the date, or {@code null} when it is missing, only a year, or ambiguous
     */
    static LocalDate birthDate(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        String v = s.strip();
        try {
            return LocalDate.parse(v, WORD_DATE);
        } catch (DateTimeParseException e) {
            // not a "23 Oct 1963" date
        }
        Matcher m = SLASH_DATE.matcher(v);
        if (!m.matches()) {
            return null;
        }
        int a = Integer.parseInt(m.group(1));
        int b = Integer.parseInt(m.group(2));
        int year = Integer.parseInt(m.group(3));
        try {
            if (a == b || b > 12) {
                return b > 12 ? LocalDate.of(year, a, b) : LocalDate.of(year, a, a);
            }
            if (a > 12) {
                return LocalDate.of(year, b, a);
            }
        } catch (DateTimeException e) {
            return null;
        }
        return null;
    }

    /**
     * Returns a federal member state as the page names it, with names written in capitals (such as
     * {@code PUNTLAND}) set in the same case as the rest of the page.
     *
     * @param raw the value
     * @return the member state, or {@code null}
     */
    static String region(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String r = HtmlTables.text(raw).strip();
        if (!r.equals(r.toUpperCase(Locale.ROOT))) {
            return r;
        }
        StringBuilder words = new StringBuilder();
        for (String w : r.toLowerCase(Locale.ROOT).split(" +")) {
            if (!words.isEmpty()) {
                words.append(' ');
            }
            words.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        return words.toString();
    }

    private static String attr(String tag, String name) {
        Matcher m = Pattern.compile("\\b" + name + "=\"([^\"]*)\"").matcher(tag);
        return m.find() ? m.group(1) : null;
    }
}
