package dev.sieve.ingest.my;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
import dev.sieve.core.model.EntityLink;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.LinkKind;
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
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the Securities Commission Malaysia (SC) Investor Alert List: unauthorised entities,
 * individuals, websites and products that the SC warns investors not to deal with.
 *
 * <p>The list page has no download. It writes every entry into the page itself, as a JSON object
 * assigned to {@code $X.PMD} in a script, keyed by the list component's id and then by each entry's
 * id; the page's own script draws the table from it. Each entry has the name, an address (mostly
 * {@code N/A}), the websites and social-media accounts it uses, the year it was listed, a bulleted
 * remark saying what it did, the letter tabs it is filed under ({@code Digital Assets} for the
 * digital-asset tab), a link to the fake certificate it showed when the SC kept one, and bank
 * account numbers for some.
 *
 * <p>A name starting with {@code Potential clone entity} is a clone of a genuine firm; the prefix
 * is taken off and kept in the remarks. A name can hold several names separated by {@code " / "} or
 * on separate lines: the first is the primary name, the others aliases. Bracketed notes become
 * identifiers (company numbers such as {@code (1256378-W)}, {@code NRIC} or {@code IC} numbers),
 * remarks (the platform, such as {@code (Telegram)}) or aliases (a short name or the person behind
 * a trading name). An entry whose primary name carries an NRIC or IC number is a person; every
 * other entry is typed as an entity. Ids are {@code my-sc-ial-} plus the entry id. Records are
 * tagged {@link RiskTopic#REGULATORY}.
 *
 * <p>The site refuses GitHub's cloud runners, so this list is fetched by the Blocked sources
 * workflow on the project's own runner.
 *
 * @see <a href="https://www.sc.com.my/investor-alert-list">SC: Investor Alert List</a>
 */
public final class MyScInvestorAlertProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.sc.com.my/investor-alert-list";

    /** Rows the list component draws in one page; a list this long may be cut by the site. */
    static final int COMPONENT_PAGE_SIZE = 2000;

    private static final String PROGRAM = "MY-SC-IAL";
    private static final String PROGRAM_NAME =
            "SC Investor Alert List: unauthorised entities and individuals";
    private static final String MARKER = "$X.PMD";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final Pattern CLONE =
            Pattern.compile("(?i)^\\s*potential\\s+clone\\s+entity\\s*[-–—:]?\\s*");
    private static final Pattern SLASH = Pattern.compile("\\s+/\\s*|\\s*/\\s+");
    private static final Pattern PERSON_ID =
            Pattern.compile("(?i)^(?:NRIC|IC)\\s*(?:No\\.?)?\\s*[:.]?\\s*([0-9][0-9 -]{5,}[0-9])$");
    private static final Pattern COMPANY_NUMBER =
            Pattern.compile("(?i)^(?=[A-Z0-9-]*[0-9]{5})[A-Z0-9]+(?:-[A-Z0-9]+)*$");
    private static final Pattern PLATFORM =
            Pattern.compile(
                    "(?i)^(?:Telegram|WhatsApp|Instagram|Facebook|TikTok|YouTube|WeChat|Line|X"
                            + "|Twitter)(?:\\s+(?:group|channel|account|page))?$");
    private static final Pattern URL_START = Pattern.compile("(?i)^(?:https?://|www\\.)");
    private static final Pattern BULLET = Pattern.compile("^[\\s•·\\-*]+");

    /** Creates a provider that reads the SC's investor alert list page. */
    public MyScInvestorAlertProvider() {
        super(ListSource.MY_SC_INVESTOR_ALERT, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the list page
     * @param httpClient the HTTP client to use
     */
    public MyScInvestorAlertProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.MY_SC_INVESTOR_ALERT,
                uri,
                "text/html",
                httpClient,
                Duration.ofSeconds(120));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        JsonNode list = entries(new String(body, StandardCharsets.UTF_8));
        if (list.size() >= COMPONENT_PAGE_SIZE) {
            log.warn(
                    "SC investor alert list fills the page component; entries may be cut"
                            + " [count={}, pageSize={}]",
                    list.size(),
                    COMPONENT_PAGE_SIZE);
        }
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Map.Entry<String, JsonNode> field : list.properties()) {
            SanctionedEntity entity = entry(field.getKey(), field.getValue());
            if (entity != null) {
                entities.add(entity);
            }
        }
        return entities;
    }

    /**
     * Finds the page data object and returns the component in it that holds the most entries.
     *
     * @param html the list page
     * @return the entries, keyed by entry id
     * @throws ListIngestionException if the page has no entries
     */
    static JsonNode entries(String html) throws ListIngestionException {
        int marker = html.indexOf(MARKER);
        int start = marker < 0 ? -1 : html.indexOf('{', marker);
        if (start < 0) {
            throw new ListIngestionException(
                    "SC investor alert page has no " + MARKER + " data; the page changed",
                    ListSource.MY_SC_INVESTOR_ALERT);
        }
        JsonNode data;
        try (JsonParser parser = MAPPER.getFactory().createParser(html.substring(start))) {
            data = MAPPER.readTree(parser);
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse SC investor alert data: " + e.getMessage(),
                    ListSource.MY_SC_INVESTOR_ALERT,
                    e);
        }
        JsonNode best = null;
        int bestCount = 0;
        for (JsonNode component : data) {
            int count = 0;
            for (JsonNode entry : component) {
                if (entry.has("name") && entry.has("remark")) {
                    count++;
                }
            }
            if (count > bestCount) {
                best = component;
                bestCount = count;
            }
        }
        if (best == null) {
            throw new ListIngestionException(
                    "SC investor alert page data holds no entries; the page changed",
                    ListSource.MY_SC_INVESTOR_ALERT);
        }
        return best;
    }

    private static SanctionedEntity entry(String id, JsonNode entry) {
        String rawName = text(entry, "name");
        if (rawName == null || !entry.has("remark")) {
            return null;
        }
        List<String> remarks = new ArrayList<>();
        String nameText = rawName.strip();
        Matcher clone = CLONE.matcher(nameText);
        if (clone.find()) {
            nameText = nameText.substring(clone.end());
            remarks.add("Potential clone entity: may impersonate a legitimate entity");
        }

        Names names = names(nameText);
        if (names.names().isEmpty()) {
            return null;
        }
        remarks.addAll(names.notes());

        List<String> reasons = new ArrayList<>();
        String remark = text(entry, "remark");
        if (remark != null) {
            for (String line : remark.split("\\r?\\n")) {
                String reason = BULLET.matcher(line).replaceFirst("").replaceAll("\\s+", " ");
                reason = reason.replaceAll("\"+$", "").strip();
                if (!reason.isEmpty()) {
                    reasons.add(reason);
                }
            }
        }
        remarks.addAll(reasons);
        String year = text(entry, "date");
        if (year != null) {
            remarks.add("Listed in " + year);
        }
        String group = text(entry, "group");
        if (group != null && group.toLowerCase(Locale.ROOT).contains("digital assets")) {
            remarks.add("Listed under digital assets");
        }

        List<EntityLink> links = new ArrayList<>();
        for (String website : websites(text(entry, "website"))) {
            links.add(new EntityLink(website, "Website or account", LinkKind.WEBSITE, null));
        }
        String certificate = text(entry, "url");
        if (certificate != null && URL_START.matcher(certificate).find()) {
            links.add(
                    new EntityLink(
                            certificate,
                            "Fake certificate shown by the entity, kept by the SC",
                            LinkKind.SOURCE_PAGE,
                            null));
        }

        List<Identifier> identifiers = new ArrayList<>(names.identifiers());
        String bank = text(entry, "bankInfo");
        if (bank != null) {
            for (String account : bank.split("\\s*[|,;\\n]\\s*")) {
                String value = account.strip();
                if (!value.isEmpty() && !value.equalsIgnoreCase("N/A")) {
                    identifiers.add(
                            new Identifier(IdentifierType.OTHER, value, null, "Bank account"));
                }
            }
        }

        List<Address> addresses = new ArrayList<>();
        String address = text(entry, "address");
        if (address != null) {
            String full = address.replaceAll("\\s*\\r?\\n\\s*", ", ").replaceAll("\\s+", " ");
            full = full.replaceAll("^[\\s,]+|[\\s,]+$", "");
            if (!full.isEmpty() && !full.equalsIgnoreCase("N/A")) {
                addresses.add(new Address(null, null, null, null, null, full));
            }
        }

        List<NameInfo> aliases = new ArrayList<>();
        for (String alias : names.names().subList(1, names.names().size())) {
            aliases.add(DebarmentNames.alias(alias));
        }
        String primaryText = names.names().get(0);
        NameInfo primary =
                new NameInfo(
                        primaryText,
                        null,
                        null,
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        DebarmentNames.script(primaryText));
        return new SanctionedEntity(
                        "my-sc-ial-" + id.toLowerCase(Locale.ROOT),
                        names.person() ? EntityType.INDIVIDUAL : EntityType.ENTITY,
                        ListSource.MY_SC_INVESTOR_ALERT,
                        primary,
                        aliases,
                        addresses,
                        identifiers,
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        String.join("\n", remarks),
                        List.of(
                                new SanctionsProgram(
                                        PROGRAM, PROGRAM_NAME, ListSource.MY_SC_INVESTOR_ALERT)),
                        null,
                        Instant.now(),
                        Set.of(RiskTopic.REGULATORY),
                        List.of())
                .withListingReasons(reasons)
                .withLinks(links);
    }

    /**
     * The names, notes and numbers of one name text.
     *
     * @param names the names, primary first
     * @param notes remarks from bracketed notes, such as the platform
     * @param identifiers company and identity card numbers from bracketed notes
     * @param person whether the primary name carries an identity card number
     */
    record Names(
            List<String> names, List<String> notes, List<Identifier> identifiers, boolean person) {}

    /**
     * Splits a name text into names, notes and numbers.
     *
     * @param text the name text, without the clone prefix
     * @return its parts
     */
    static Names names(String text) {
        // A line that is only a bracketed note belongs to the name above it.
        List<String> lines = new ArrayList<>();
        for (String line : text.split("\\r?\\n")) {
            String l = line.strip();
            if (l.isEmpty()) {
                continue;
            }
            if (!lines.isEmpty() && (l.startsWith("(") || l.startsWith("["))) {
                lines.set(lines.size() - 1, lines.get(lines.size() - 1) + " " + l);
            } else {
                lines.add(l);
            }
        }
        List<String> names = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        List<Identifier> identifiers = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        boolean person = false;
        for (String line : lines) {
            for (String part : SLASH.split(line)) {
                String rest = part.replaceAll("\\s+", " ").strip();
                List<String> bracketed = new ArrayList<>();
                boolean hasPersonId = false;
                while (rest.endsWith(")") || rest.endsWith("]")) {
                    char close = rest.charAt(rest.length() - 1);
                    int open = rest.lastIndexOf(close == ')' ? '(' : '[');
                    if (open < 0) {
                        break;
                    }
                    String note = rest.substring(open + 1, rest.length() - 1).strip();
                    rest = rest.substring(0, open).strip();
                    Matcher personId = PERSON_ID.matcher(note);
                    if (personId.matches()) {
                        identifiers.add(
                                new Identifier(
                                        IdentifierType.NATIONAL_ID,
                                        personId.group(1).replace(" ", ""),
                                        "Malaysia",
                                        "NRIC"));
                        hasPersonId = true;
                    } else if (COMPANY_NUMBER.matcher(note).matches()) {
                        identifiers.add(
                                new Identifier(
                                        IdentifierType.REGISTRATION_NUMBER,
                                        note,
                                        "Malaysia",
                                        null));
                    } else if (PLATFORM.matcher(note).matches()) {
                        notes.add("Platform: " + note);
                    } else if (!note.isEmpty()) {
                        bracketed.add(0, note);
                    }
                }
                rest = rest.replaceAll("[\\s,;]+$", "");
                if (!rest.isEmpty() && seen.add(rest.toLowerCase(Locale.ROOT))) {
                    names.add(rest);
                    if (hasPersonId && names.size() == 1) {
                        person = true;
                    }
                }
                for (String other : bracketed) {
                    if (seen.add(other.toLowerCase(Locale.ROOT))) {
                        names.add(other);
                    }
                }
            }
        }
        return new Names(names, notes, identifiers, person);
    }

    /** Splits the website cell on {@code |}, line breaks and spaces into addresses. */
    static List<String> websites(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) {
            return out;
        }
        Set<String> seen = new HashSet<>();
        for (String token : text.split("[|\\s]+")) {
            String t = token.strip().replaceAll("[,;]+$", "");
            if (t.isEmpty() || t.equalsIgnoreCase("N/A")) {
                continue;
            }
            String url = URL_START.matcher(t).find() ? t : t.contains(".") ? t : null;
            if (url == null) {
                continue;
            }
            if (!url.toLowerCase(Locale.ROOT).startsWith("http")) {
                url = "https://" + url;
            }
            if (seen.add(url)) {
                out.add(url);
            }
        }
        return out;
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
