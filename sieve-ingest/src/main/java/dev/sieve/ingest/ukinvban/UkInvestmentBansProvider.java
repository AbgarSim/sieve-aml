package dev.sieve.ingest.ukinvban;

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
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the UK's list of persons named in relation to financial and investment restrictions under
 * the Russia sanctions regime, from its GOV.UK guidance page.
 *
 * <p>The Foreign, Commonwealth &amp; Development Office and the Office of Financial Sanctions
 * Implementation name these organisations under Chapter 2 of Part 3 and Schedule 2 of the Russia
 * (Sanctions) (EU Exit) Regulations 2019: dealing in their transferable securities or money-market
 * instruments and granting them loans or credit are restricted. The page holds one table with the
 * organisation, whether it is also on the UK Sanctions List, its historic group id and its UK
 * Sanctions List unique id.
 *
 * <p>Each row becomes one organisation with id {@code uk-invban-} plus the historic group id. A
 * bracketed part of the name becomes an alias. The UK Sanctions List id, when the row gives one, is
 * kept as an identifier. The most recent change date in the page's update history is kept as every
 * record's last update. Records are tagged {@link RiskTopic#SANCTION}.
 *
 * @see <a
 *     href="https://www.gov.uk/guidance/russia-list-of-persons-named-in-relation-to-financial-and-investment-restrictions">Russia:
 *     list of persons named in relation to financial and investment restrictions</a>
 */
public final class UkInvestmentBansProvider extends AbstractListProvider {

    /** The GOV.UK guidance page that holds the list. */
    public static final String DEFAULT_URL =
            "https://www.gov.uk/guidance/"
                    + "russia-list-of-persons-named-in-relation-to-financial-and-investment-restrictions";

    private static final SanctionsProgram PROGRAM =
            new SanctionsProgram(
                    "UK RUS FIR",
                    "Russia (Sanctions) (EU Exit) Regulations 2019, Part 3 Chapter 2 and Schedule 2:"
                            + " financial and investment restrictions",
                    ListSource.UK_INVESTMENT_BANS);

    private static final Pattern GROUP_ID = Pattern.compile("\\d+");
    private static final Pattern UK_ID = Pattern.compile("[A-Z]{2,4}\\d{3,5}");
    private static final Pattern BRACKET = Pattern.compile("^(.+?)\\s*\\(([^()]+)\\)\\s*$");
    private static final Pattern CHANGE_DATE =
            Pattern.compile("<time[^>]+datetime=\"([0-9T:\\-]+Z)\"");

    /** Creates a provider that reads the list from GOV.UK. */
    public UkInvestmentBansProvider() {
        super(ListSource.UK_INVESTMENT_BANS, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom source URI and HTTP client (for testing).
     *
     * @param sourceUri the URI to fetch the page from
     * @param httpClient the HTTP client to use for requests
     */
    public UkInvestmentBansProvider(URI sourceUri, HttpClient httpClient) {
        super(
                ListSource.UK_INVESTMENT_BANS,
                sourceUri,
                "text/html",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        String html = new String(responseBody, StandardCharsets.UTF_8);
        Instant updated = lastChange(html);
        List<SanctionedEntity> entities = new ArrayList<>();
        for (List<List<String>> table : HtmlTables.tables(html)) {
            if (table.isEmpty()
                    || table.get(0).isEmpty()
                    || !HtmlTables.text(table.get(0).get(0))
                            .toLowerCase(Locale.ROOT)
                            .startsWith("organisation")) {
                continue;
            }
            for (List<String> row : table.subList(1, table.size())) {
                if (row.size() < 3) {
                    continue;
                }
                String name = HtmlTables.text(row.get(0));
                String groupId = HtmlTables.text(row.get(2));
                if (name.isEmpty() || !GROUP_ID.matcher(groupId).matches()) {
                    continue;
                }
                String ukId = row.size() > 3 ? HtmlTables.text(row.get(3)) : "";
                entities.add(toEntity(name, groupId, ukId, updated));
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "The financial and investment restrictions page lists no organisations",
                    ListSource.UK_INVESTMENT_BANS);
        }
        log.info(
                "Parsed financial and investment restrictions list [source={}, count={}]",
                ListSource.UK_INVESTMENT_BANS,
                entities.size());
        return entities;
    }

    private static SanctionedEntity toEntity(
            String name, String groupId, String ukId, Instant updated) {
        String primary = name;
        List<NameInfo> aliases = new ArrayList<>();
        Matcher b = BRACKET.matcher(name);
        if (b.matches()) {
            primary = b.group(1).strip();
            aliases.add(
                    new NameInfo(
                            b.group(2).strip(), null, null, null, null, NameType.AKA, null, null));
        }
        List<Identifier> identifiers = new ArrayList<>();
        String remarks = "Historic group ID " + groupId;
        if (UK_ID.matcher(ukId).matches()) {
            identifiers.add(
                    new Identifier(
                            IdentifierType.OTHER, ukId, "GB", "UK Sanctions List unique ID"));
            remarks += "; also on the UK Sanctions List as " + ukId;
        }
        return new SanctionedEntity(
                "uk-invban-" + groupId,
                EntityType.ORGANIZATION,
                ListSource.UK_INVESTMENT_BANS,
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
                identifiers,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                remarks,
                List.of(PROGRAM),
                null,
                updated,
                Set.of(RiskTopic.SANCTION),
                List.of());
    }

    private static Instant lastChange(String html) {
        Instant latest = null;
        Matcher m = CHANGE_DATE.matcher(html);
        while (m.find()) {
            try {
                Instant t = Instant.parse(m.group(1));
                if (latest == null || t.isAfter(latest)) {
                    latest = t;
                }
            } catch (DateTimeParseException e) {
                // not a change date; ignore it
            }
        }
        return latest;
    }
}
