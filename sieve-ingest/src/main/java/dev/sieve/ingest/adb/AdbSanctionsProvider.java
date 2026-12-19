package dev.sieve.ingest.adb;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import dev.sieve.ingest.DebarmentNames;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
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
 * Fetches the firms and individuals sanctioned by the Asian Development Bank (ADB) from the ADB's
 * published sanctions list API.
 *
 * <p>The API answers at most {@link #PAGE_SIZE} records a page. Its pages are not read in a stable
 * order, so a single pass can miss a few records and repeat others; the list is read in passes
 * until a pass finds no record not already seen (at most {@link #MAX_PASSES}), and each record is
 * kept once, by the ADB's record id. The list holds the ADB's own debarments, the sanctions it has
 * accepted as proposed, and the cross-debarments of other development banks that it enforces.
 * Sanctions whose lapse date has passed are left out; those that run "until further notice" or
 * "indefinitely" are kept.
 *
 * <p>The free-text "other name" field holds native-script names, other spellings and registration
 * or tax numbers; names and the common number forms are taken from it, and the whole text is kept
 * in the remarks.
 *
 * <p>The API refuses GitHub's cloud runners, so this list is fetched by the Blocked sources
 * workflow on the project's own runner.
 *
 * @see <a href="https://www.adb.org/who-we-are/integrity/sanctions">ADB sanctions</a>
 */
public final class AdbSanctionsProvider extends AbstractListProvider {

    /** The most records the API returns in one page. */
    static final int PAGE_SIZE = 100;

    /** The most passes over the pages before the read stops. */
    static final int MAX_PASSES = 4;

    private static final String DEFAULT_URL =
            "https://apim.adb.org/sanctions/lists/v1/published-list";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** The note the ADB adds to the nationality of a country that is not an ADB member. */
    private static final Pattern NON_MEMBER =
            Pattern.compile("(?i)\\s*[-–]?\\s*Non ADB Member Country\\s*\\*?\\s*\\d*\\s*$");

    /** Where the numbers start in an "other name" segment, such as {@code , Registration No.}. */
    private static final Pattern NUMBERS_START =
            Pattern.compile(
                    "(?i)(?:^|[,.:]?\\s+|[,.:])(?=(?:Registration|Reg\\.|Registered|Unified Social"
                            + "|ID\\s*(?:No\\.?|:)|TIN\\b|e-?TIN|Tax\\b|Company (?:registration )?No"
                            + "|Incorporation|Certificate|BIN\\b|IRC\\b|CNIC|Lic\\.|Business Identification"
                            + "|Date of|Central Registration|Trade Register|Bangladesh VAT))");

    /** A registration number, such as {@code Registration No. 0055729}. */
    private static final Pattern REGISTRATION =
            Pattern.compile(
                    "(?i)\\b(?:Registration|Reg\\.)\\s*(?:No\\.?|number)?\\s*[:.]?\\s*'?"
                            + "([A-Z0-9][A-Z0-9./-]*[A-Z0-9])");

    /** A Chinese unified social credit code, written as {@code ID:} or by name. */
    private static final Pattern CREDIT_CODE =
            Pattern.compile(
                    "(?i)\\b(?:Unified Social (?:Credit|Security) Code|ID)\\s*:?\\s*([0-9A-Z]{15,18})\\b");

    /** A tax number, such as {@code TIN No. 302163491}. */
    private static final Pattern TAX =
            Pattern.compile("(?i)\\b(?:e-?)?TIN(?:\\s*No\\.?)?\\s*:?\\s*([0-9][0-9.-]*[0-9])");

    /** Words that make an "other name" segment a description rather than a name. */
    private static final Pattern DESCRIPTION =
            Pattern.compile(
                    "(?i)\\b(?:is|director|proprietor|managing|address|click|c/o|incorporation"
                            + "|chairperson|owner|shareholder)\\b");

    /** A phone, fax or e-mail line in an address. */
    private static final Pattern CONTACT_LINE =
            Pattern.compile("(?i)^\\s*(?:tel|fax|phone|e-?mail)\\b.*");

    private final Clock clock;

    /** Records read by the paging passes, gathered while the request is built. */
    private volatile List<JsonNode> gathered = List.of();

    /** Creates a provider that reads the ADB's published sanctions list API. */
    public AdbSanctionsProvider() {
        super(ListSource.ADB_SANCTIONS, URI.create(DEFAULT_URL), "application/json");
        this.clock = Clock.systemUTC();
    }

    /**
     * Creates a provider with a custom API URI, HTTP client and clock (for testing).
     *
     * @param apiUri the published-list endpoint, without query parameters
     * @param httpClient the HTTP client to use for requests
     * @param clock the clock that decides which sanctions have lapsed
     */
    public AdbSanctionsProvider(URI apiUri, HttpClient httpClient, Clock clock) {
        super(
                ListSource.ADB_SANCTIONS,
                apiUri,
                "application/json",
                httpClient,
                Duration.ofSeconds(60));
        this.clock = clock;
    }

    /** Reads one page of the list. */
    @FunctionalInterface
    interface PageReader {
        /**
         * Reads the page that starts at an offset.
         *
         * @param offset the first record of the page, counted from 0
         * @return the page as the API answers it
         * @throws IOException if the page cannot be read
         * @throws InterruptedException if the read is interrupted
         */
        JsonNode read(int offset) throws IOException, InterruptedException;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        gathered =
                readAll(
                        offset -> {
                            HttpRequest request =
                                    HttpRequest.newBuilder()
                                            .uri(pageUri(offset))
                                            .timeout(Duration.ofSeconds(60))
                                            .header("Accept", "application/json")
                                            .header("User-Agent", "sieve-aml/1.0")
                                            .GET()
                                            .build();
                            HttpResponse<byte[]> response =
                                    client.send(request, HttpResponse.BodyHandlers.ofByteArray());
                            if (response.statusCode() != 200) {
                                throw new IOException(
                                        "ADB sanctions page at offset "
                                                + offset
                                                + " failed [status="
                                                + response.statusCode()
                                                + "]");
                            }
                            return MAPPER.readTree(response.body());
                        });
        log.info("ADB sanctions gathered [records={}]", gathered.size());
        return builder.uri(pageUri(0)).GET().build();
    }

    private URI pageUri(int offset) {
        return URI.create(sourceUri() + "?size=" + PAGE_SIZE + "&offset=" + offset);
    }

    /**
     * Reads every page, in passes, until a pass adds no record not already seen.
     *
     * @param reader reads one page
     * @return the records, once per id, in the order first read
     * @throws IOException if a page cannot be read
     * @throws InterruptedException if a read is interrupted
     */
    static List<JsonNode> readAll(PageReader reader) throws IOException, InterruptedException {
        Map<String, JsonNode> records = new LinkedHashMap<>();
        for (int pass = 0; pass < MAX_PASSES; pass++) {
            int before = records.size();
            int total = Integer.MAX_VALUE;
            for (int offset = 0; offset < total; offset += PAGE_SIZE) {
                JsonNode page = reader.read(offset);
                total = page.path("meta").path("totalItems").asInt(0);
                JsonNode data = page.path("data");
                if (!data.isArray() || (data.isEmpty() && offset >= total)) {
                    break;
                }
                for (JsonNode record : data) {
                    String id = text(record, "id");
                    if (id != null) {
                        records.putIfAbsent(id, record);
                    }
                }
            }
            if (pass > 0 && records.size() == before) {
                break;
            }
        }
        return new ArrayList<>(records.values());
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        List<JsonNode> records = new ArrayList<>(gathered);
        try {
            JsonNode data = MAPPER.readTree(responseBody).path("data");
            if (!data.isArray()) {
                throw new ListIngestionException(
                        "ADB sanctions response has no 'data' array; the layout changed",
                        ListSource.ADB_SANCTIONS);
            }
            data.forEach(records::add);
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse ADB sanctions JSON: " + e.getMessage(),
                    ListSource.ADB_SANCTIONS,
                    e);
        }
        return parse(records, LocalDate.now(clock));
    }

    /**
     * Turns records from the API into sanctioned firms and people, once per record id, leaving out
     * sanctions that lapsed before a day.
     *
     * @param records the records as the API lists them
     * @param today the day against which lapse dates are compared
     * @return the entities
     */
    static List<SanctionedEntity> parse(List<JsonNode> records, LocalDate today) {
        Map<String, SanctionedEntity> result = new LinkedHashMap<>();
        for (JsonNode record : records) {
            SanctionedEntity entity = parseRecord(record, today);
            if (entity != null) {
                result.putIfAbsent(entity.id(), entity);
            }
        }
        return new ArrayList<>(result.values());
    }

    private static SanctionedEntity parseRecord(JsonNode record, LocalDate today) {
        String id = text(record, "id");
        JsonNode a = record.path("attributes");
        String rawName = text(a, "name");
        if (id == null || rawName == null) {
            return null;
        }
        String lapseText = text(a, "lapseDateOfSanction");
        LocalDate lapse = date(lapseText);
        if (lapse != null && lapse.isBefore(today)) {
            return null;
        }
        LocalDate effective = date(text(a, "effectiveDateOfSanction"));
        boolean individual = "Individual".equalsIgnoreCase(text(a, "entityType"));
        EntityType type = individual ? EntityType.INDIVIDUAL : EntityType.ENTITY;

        String addressText = text(a, "address");
        String placeText = addressText == null ? "" : addressText.toLowerCase(Locale.ROOT);
        String nationality = nationality(text(a, "nationality"));
        DebarmentNames.Parsed names =
                DebarmentNames.parse(
                        rawName,
                        individual,
                        note ->
                                !individual
                                        && note.length() > 2
                                        && placeText.contains(note.toLowerCase(Locale.ROOT)));
        String primaryText = names.primary() == null ? rawName.strip() : names.primary();
        NameInfo primary = primaryName(primaryText, names.title(), individual);

        List<String> otherNames = new ArrayList<>();
        for (String other : names.others()) {
            otherNames.add(individual ? personName(other)[0] : other);
        }
        List<Map.Entry<IdentifierType, String>> numbers = new ArrayList<>(names.numbers());
        String otherText = text(a, "otherName");
        if (otherText != null) {
            readOtherName(otherText, individual, otherNames, numbers);
        }
        List<NameInfo> aliases = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        seen.add(primary.fullName().toLowerCase(Locale.ROOT));
        for (String other : otherNames) {
            if (seen.add(other.toLowerCase(Locale.ROOT))) {
                aliases.add(DebarmentNames.alias(other));
            }
        }

        List<Identifier> identifiers = new ArrayList<>();
        Set<String> seenNumbers = new HashSet<>();
        for (Map.Entry<IdentifierType, String> number : numbers) {
            if (seenNumbers.add(number.getKey() + ":" + number.getValue())) {
                identifiers.add(
                        new Identifier(number.getKey(), number.getValue(), nationality, null));
            }
        }

        String sanctionType = text(a, "sanctionType");
        List<SanctionsProgram> programs =
                sanctionType == null
                        ? List.of()
                        : List.of(
                                new SanctionsProgram(
                                        sanctionType, sanctionType, ListSource.ADB_SANCTIONS));
        List<String> grounds = new ArrayList<>();
        String groundsText = text(a, "grounds");
        if (groundsText != null) {
            for (String part : groundsText.split(";")) {
                if (!part.isBlank()) {
                    grounds.add(part.strip());
                }
            }
        }

        StringJoiner remarks = new StringJoiner("\n");
        if (effective != null) {
            String end =
                    lapse != null
                            ? " to " + lapse
                            : lapseText == null ? "" : ", " + lapseText.toLowerCase(Locale.ROOT);
            remarks.add("Sanctioned from " + effective + end);
        }
        if (sanctionType != null) {
            remarks.add("Sanction type: " + sanctionType);
        }
        if (!individual && nationality != null) {
            remarks.add("Nationality: " + nationality);
        }
        if (otherText != null) {
            remarks.add("Other name: " + otherText.replaceAll("\\s+", " ").strip());
        }
        String changed = text(a, "changesMadeOn");
        if (changed != null) {
            remarks.add("Last changed: " + changed);
        }

        return new SanctionedEntity(
                        "adb-" + id,
                        type,
                        ListSource.ADB_SANCTIONS,
                        primary,
                        aliases,
                        addresses(addressText),
                        identifiers,
                        individual && nationality != null ? List.of(nationality) : List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        remarks.toString(),
                        programs,
                        effective == null
                                ? null
                                : effective.atStartOfDay(ZoneOffset.UTC).toInstant(),
                        Instant.now(),
                        Set.of(RiskTopic.DEBARMENT),
                        List.of())
                .withListingReasons(grounds);
    }

    /**
     * Reads names and numbers from the free-text "other name" field. Segments are split on line
     * breaks and semicolons; numbers are cut off the end of a segment; descriptions of the party
     * ("X is the director of Y") give no names.
     */
    private static void readOtherName(
            String text,
            boolean individual,
            List<String> names,
            List<Map.Entry<IdentifierType, String>> numbers) {
        for (String segment : text.split("\\r?\\n|;")) {
            String part = segment.replaceAll("\\s+", " ").strip();
            if (part.isEmpty()) {
                continue;
            }
            Matcher start = NUMBERS_START.matcher(part);
            String namePart = part;
            if (start.find()) {
                String numberPart = part.substring(start.start());
                namePart = part.substring(0, start.start());
                Matcher m = CREDIT_CODE.matcher(numberPart);
                boolean found = false;
                while (m.find()) {
                    numbers.add(Map.entry(IdentifierType.REGISTRATION_NUMBER, m.group(1)));
                    found = true;
                }
                m = TAX.matcher(numberPart);
                while (m.find()) {
                    numbers.add(Map.entry(IdentifierType.TAX_ID, m.group(1)));
                    found = true;
                }
                if (!found) {
                    m = REGISTRATION.matcher(numberPart);
                    if (m.find()) {
                        numbers.add(Map.entry(IdentifierType.REGISTRATION_NUMBER, m.group(1)));
                    }
                }
            }
            namePart = namePart.replaceAll("\\([^)]*click[^)]*\\)", "").strip();
            if (namePart.isEmpty() || DESCRIPTION.matcher(namePart).find()) {
                continue;
            }
            DebarmentNames.Parsed parsed = DebarmentNames.parse(namePart, individual, n -> false);
            List<String> found = new ArrayList<>();
            if (parsed.primary() != null) {
                found.add(parsed.primary());
            }
            found.addAll(parsed.others());
            for (String name : found) {
                boolean latin = name.codePoints().anyMatch(c -> c < 0x250 && Character.isLetter(c));
                String[] pieces =
                        individual || !latin ? name.split("\\s*[,，]\\s*") : new String[] {name};
                for (String piece : pieces) {
                    String clean =
                            individual ? personName(DebarmentNames.takeTitle(piece)[1])[0] : piece;
                    if (clean != null && !clean.isBlank()) {
                        names.add(clean.strip());
                    }
                }
            }
        }
    }

    private static NameInfo primaryName(String text, String title, boolean individual) {
        if (!individual) {
            return new NameInfo(
                    text,
                    null,
                    null,
                    null,
                    null,
                    NameType.PRIMARY,
                    NameStrength.STRONG,
                    DebarmentNames.script(text));
        }
        String[] person = personName(text);
        return new NameInfo(
                person[0],
                person[1],
                person[2],
                null,
                title,
                NameType.PRIMARY,
                NameStrength.STRONG,
                DebarmentNames.script(person[0]));
    }

    /**
     * Turns {@code FAMILY, Given} into {@code Given FAMILY}.
     *
     * @return the full name, the given names and the family name (the last two {@code null} when
     *     the name has no single comma)
     */
    private static String[] personName(String text) {
        String[] parts = text.split(",");
        if (parts.length == 2 && !parts[0].isBlank() && !parts[1].isBlank()) {
            String family = parts[0].strip();
            String given = DebarmentNames.takeTitle(parts[1].strip())[1];
            return new String[] {given + " " + family, given, family};
        }
        return new String[] {text.strip(), null, null};
    }

    /** Takes off the ADB's note on countries that are not members; nothing is left for none. */
    private static String nationality(String text) {
        if (text == null) {
            return null;
        }
        String clean = NON_MEMBER.matcher(text).replaceAll("").strip();
        return clean.isEmpty() ? null : clean;
    }

    /** Splits the address text on blank lines and semicolons; phone and fax lines are dropped. */
    private static List<Address> addresses(String text) {
        if (text == null) {
            return List.of();
        }
        List<Address> addresses = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String block : text.split("\\r?\\n\\s*\\r?\\n|;")) {
            StringJoiner lines = new StringJoiner(" ");
            for (String line : block.split("\\r?\\n")) {
                if (!CONTACT_LINE.matcher(line).matches() && !line.isBlank()) {
                    lines.add(line.strip());
                }
            }
            String full =
                    lines.toString()
                            .replaceAll("\\s+", " ")
                            .replaceAll("\\s+,", ",")
                            .replaceAll("[\\s,]+$", "")
                            .strip();
            if (!full.isEmpty() && seen.add(full.toLowerCase(Locale.ROOT))) {
                addresses.add(new Address(null, null, null, null, null, full));
            }
        }
        return addresses;
    }

    static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || value.isContainerNode()) {
            return null;
        }
        String s = value.asText().strip();
        return s.isEmpty() ? null : s;
    }

    private static LocalDate date(String value) {
        if (value == null || value.length() < 10) {
            return null;
        }
        try {
            return LocalDate.parse(value.substring(0, 10));
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
