package dev.sieve.ingest.my;

import dev.sieve.core.ListIngestionException;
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
import dev.sieve.ingest.HtmlTables;
import dev.sieve.ingest.StableIds;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the sanctions the Audit Oversight Board (AOB) of the Securities Commission Malaysia has
 * imposed on audit firms and individual auditors.
 *
 * <p>The AOB's sanctions page has one HTML table a year, each row a sanction: number, nature of the
 * misconduct, the auditor or parties involved, a description, the action taken (reprimand, monetary
 * penalty, prohibition from auditing public interest entities, with any appeal), and the date of
 * the AOB's action, which a row can share with the rows below it.
 *
 * <p>The auditor cell is free text, such as {@code Yeoh Aik Chuan ("YAC") of UHY (AF 1411) was the
 * engagement partner for ...} for a person or {@code Ernst & Young PLT (AF 0039) ("EY")} for a
 * firm. The name is the text before the first bracket, {@code of}, or {@code partner}; a row whose
 * text goes on to say whose partner the auditor is, is a person, any other a firm. A firm's AOB
 * number ({@code AF 0039}) becomes an identifier, its short name an alias, and a later name given
 * after {@code is known as} an alias too. The cell as published stays in the remarks. Ids are
 * {@code my-sc-aob-} plus a hash of the name and the date of action. Records are tagged {@link
 * RiskTopic#REGULATORY}.
 *
 * <p>The site refuses GitHub's cloud runners, so this list is fetched by the Blocked sources
 * workflow on the project's own runner.
 *
 * @see <a href="https://www.sc.com.my/aob/aobs-sanctions">SC: AOB's Sanctions</a>
 */
public final class MyScAobSanctionsProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.sc.com.my/aob/aobs-sanctions";
    private static final String PROGRAM = "MY-SC-AOB";
    private static final String PROGRAM_NAME =
            "Audit Oversight Board sanctions under the Securities Commission Malaysia Act 1993";
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.ENGLISH);

    /** Where a person's name ends: a bracket, "of", "partner" or "Sole proprietor". */
    private static final Pattern NAME_END =
            Pattern.compile(
                    "(?i)\\s*\\(|\\s*,\\s*(?:a\\s+)?(?:former\\s+)?partner\\b"
                            + "|\\s+(?:formerly\\s+)?(?:a\\s+partner\\s+)?of\\s+"
                            + "|\\s+(?:former\\s+)?partner\\s+of\\s+");

    private static final Pattern PERSON_TAIL =
            Pattern.compile("(?i)\\b(?:of|partner|proprietor|engagement)\\b");
    private static final Pattern FIRM_NUMBER = Pattern.compile("\\bAF\\s*(\\d{3,})\\b");
    private static final Pattern SHORT_NAME =
            Pattern.compile("\\(\\s*[\"“”]?([^()\"“”]{1,40}?)[\"“”]?\\s*\\)");
    private static final Pattern KNOWN_AS =
            Pattern.compile("(?i)\\bis known as\\s+(.+?)\\s*(?:\\(AF|\\(|\\.|$)");
    private static final Pattern DATE_TEXT =
            Pattern.compile("\\b(\\d{1,2}\\s+[A-Z][a-z]+\\s+\\d{4})\\b");

    /** Creates a provider that reads the AOB's sanctions page. */
    public MyScAobSanctionsProvider() {
        super(ListSource.MY_SC_AOB, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the sanctions page
     * @param httpClient the HTTP client to use
     */
    public MyScAobSanctionsProvider(URI uri, HttpClient httpClient) {
        super(ListSource.MY_SC_AOB, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        String html = new String(body, StandardCharsets.UTF_8);
        StableIds ids = new StableIds("my-sc-aob-");
        List<SanctionedEntity> entities = new ArrayList<>();
        for (List<List<String>> table : HtmlTables.tables(html)) {
            if (table.isEmpty() || !isSanctionsTable(table.get(0))) {
                continue;
            }
            LocalDate date = null;
            for (List<String> row : table.subList(1, table.size())) {
                if (row.size() < 5) {
                    continue;
                }
                if (row.size() >= 6) {
                    date = date(HtmlTables.text(row.get(5)));
                }
                SanctionedEntity entity = row(row, date, ids);
                if (entity != null) {
                    entities.add(entity);
                }
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "AOB sanctions page holds no sanctions tables; the page changed",
                    ListSource.MY_SC_AOB);
        }
        return entities;
    }

    private static boolean isSanctionsTable(List<String> header) {
        if (header.size() < 6) {
            return false;
        }
        String party = HtmlTables.text(header.get(2)).toLowerCase(Locale.ROOT);
        return party.contains("auditor") || party.contains("parties");
    }

    private static SanctionedEntity row(List<String> row, LocalDate date, StableIds ids) {
        String party = HtmlTables.text(row.get(2)).replace('\u00a0', ' ').replaceAll("\\s+", " ");
        Party parsed = party(party);
        if (parsed == null) {
            return null;
        }
        String nature = HtmlTables.text(row.get(1));
        String action = String.join("\n", HtmlTables.lines(row.get(4)));
        StringJoiner remarks = new StringJoiner("\n");
        remarks.add("As published: " + party);
        if (!action.isEmpty()) {
            remarks.add("Action taken: " + action);
        }
        List<NameInfo> aliases = new ArrayList<>();
        for (String alias : parsed.aliases()) {
            aliases.add(DebarmentNames.alias(alias));
        }
        return new SanctionedEntity(
                        ids.next(parsed.name(), date == null ? null : date.toString()),
                        parsed.person() ? EntityType.INDIVIDUAL : EntityType.ENTITY,
                        ListSource.MY_SC_AOB,
                        new NameInfo(
                                parsed.name(),
                                null,
                                null,
                                null,
                                null,
                                NameType.PRIMARY,
                                NameStrength.STRONG,
                                DebarmentNames.script(parsed.name())),
                        aliases,
                        List.of(),
                        parsed.identifiers(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        remarks.toString(),
                        List.of(new SanctionsProgram(PROGRAM, PROGRAM_NAME, ListSource.MY_SC_AOB)),
                        date == null ? null : date.atStartOfDay(ZoneOffset.UTC).toInstant(),
                        Instant.now(),
                        Set.of(RiskTopic.REGULATORY),
                        List.of())
                .withListingReasons(nature.isEmpty() ? List.of() : List.of(nature))
                .withLinks(
                        List.of(
                                new EntityLink(
                                        DEFAULT_URL,
                                        "AOB's Sanctions",
                                        LinkKind.SOURCE_PAGE,
                                        date)));
    }

    /**
     * A sanctioned party read from the auditor cell.
     *
     * @param name the auditor's or firm's name
     * @param person whether it is an individual auditor
     * @param aliases a firm's short and later names
     * @param identifiers a firm's AOB number
     */
    record Party(String name, boolean person, List<String> aliases, List<Identifier> identifiers) {}

    /**
     * Reads the name and kind of party from the auditor cell.
     *
     * @param text the cell's text
     * @return the party, or {@code null} for an empty cell
     */
    static Party party(String text) {
        String t = text.strip();
        if (t.isEmpty()) {
            return null;
        }
        Matcher end = NAME_END.matcher(t);
        String name = end.find() ? t.substring(0, end.start()) : t;
        String rest = t.substring(name.length());
        name = name.replaceAll("[\\s,;]+$", "").strip();
        if (name.isEmpty()) {
            return null;
        }
        if (PERSON_TAIL.matcher(rest).find()) {
            return new Party(name, true, List.of(), List.of());
        }
        List<String> aliases = new ArrayList<>();
        List<Identifier> identifiers = new ArrayList<>();
        Matcher number = FIRM_NUMBER.matcher(rest);
        if (number.find()) {
            identifiers.add(
                    new Identifier(
                            IdentifierType.REGISTRATION_NUMBER,
                            "AF " + number.group(1),
                            "Malaysia",
                            "AOB audit firm number"));
        }
        Matcher knownAs = KNOWN_AS.matcher(rest);
        if (knownAs.find()) {
            aliases.add(knownAs.group(1).strip());
        }
        Matcher shortName = SHORT_NAME.matcher(rest);
        while (shortName.find()) {
            String s = shortName.group(1).strip();
            String lower = s.toLowerCase(Locale.ROOT);
            if (s.isEmpty()
                    || FIRM_NUMBER.matcher(s).find()
                    || lower.contains("firm")
                    || aliases.contains(s)
                    || s.equalsIgnoreCase(name)) {
                continue;
            }
            aliases.add(s);
        }
        return new Party(name, false, aliases, identifiers);
    }

    private static LocalDate date(String text) {
        Matcher m = DATE_TEXT.matcher(text);
        if (!m.find()) {
            return null;
        }
        try {
            return LocalDate.parse(m.group(1), DATE);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
