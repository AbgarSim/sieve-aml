package dev.sieve.ingest.usori;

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
import dev.sieve.ingest.StableIds;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the PHS Administrative Actions report of the HHS Office of Research Integrity (ORI):
 * researchers found to have committed research misconduct who are under administrative actions,
 * such as debarment from federal funding or exclusion from PHS advisory service.
 *
 * <p>The report is one HTML table: last, first and middle name, the date each action runs until
 * (debarment, no PHS advisory service, certification of work, supervision; "N/A" when it does not
 * apply, "For life" when it never ends), check marks for requested retraction or correction of
 * articles, and a memo. Every row is a person. Ids are {@code us-ori-} plus a hash of the name and
 * the case summary link. Records are tagged {@link RiskTopic#DEBARMENT}.
 *
 * @see <a href="https://ori.hhs.gov/ORI_PHS_alert.html">ORI: PHS Administrative Action Report</a>
 */
public final class UsOriAdminActionsProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://ori.hhs.gov/ORI_PHS_alert.html";
    private static final String PROGRAM = "US-ORI-PHS-ADMIN-ACTION";
    private static final Pattern LINK = Pattern.compile("href=\"([^\"]+)\"");
    private static final String[] ACTIONS = {
        "debarment", "no PHS advisory service", "certification of work", "supervision"
    };

    /** Creates a provider that reads the ORI report. */
    public UsOriAdminActionsProvider() {
        super(ListSource.US_ORI_ADMIN_ACTIONS, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the report URL
     * @param httpClient the HTTP client to use
     */
    public UsOriAdminActionsProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.US_ORI_ADMIN_ACTIONS,
                uri,
                "text/html",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        String html = new String(body, StandardCharsets.UTF_8);
        List<List<List<String>>> tables = HtmlTables.tables(html);
        List<List<String>> table = null;
        for (List<List<String>> t : tables) {
            if (!t.isEmpty()
                    && !t.get(0).isEmpty()
                    && HtmlTables.text(t.get(0).get(0)).equalsIgnoreCase("Last Name")) {
                table = t;
                break;
            }
        }
        if (table == null) {
            throw new ListIngestionException(
                    "The ORI report has no table headed Last Name; the page changed",
                    ListSource.US_ORI_ADMIN_ACTIONS);
        }
        StableIds ids = new StableIds("us-ori-");
        Instant now = Instant.now();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (List<String> row : table.subList(1, table.size())) {
            if (row.size() < 10) {
                continue;
            }
            String last = HtmlTables.text(row.get(0));
            String first = HtmlTables.text(row.get(1));
            String middle = HtmlTables.text(row.get(2));
            if (last.isEmpty()) {
                continue;
            }
            Matcher link = LINK.matcher(row.get(0));
            String caseUrl = link.find() ? link.group(1) : null;
            StringJoiner full = new StringJoiner(" ");
            for (String part : new String[] {first, middle, last}) {
                if (!part.isEmpty()) {
                    full.add(part);
                }
            }
            StringJoiner remarks = new StringJoiner("; ");
            for (int i = 0; i < ACTIONS.length; i++) {
                String until = HtmlTables.text(row.get(3 + i));
                if (!until.isEmpty() && !until.equalsIgnoreCase("N/A")) {
                    remarks.add(
                            until.toLowerCase(Locale.ROOT).startsWith("for life")
                                    ? ACTIONS[i] + " for life"
                                    : ACTIONS[i] + " until " + until);
                }
            }
            if (row.get(7).contains("check")) {
                remarks.add("retraction of articles requested");
            }
            if (row.get(8).contains("check")) {
                remarks.add("correction of articles requested");
            }
            String memo = String.join(" ", HtmlTables.lines(row.get(9)));
            if (!memo.isEmpty()) {
                remarks.add(memo);
            }
            if (caseUrl != null) {
                remarks.add("case summary: " + caseUrl);
            }
            entities.add(
                    new SanctionedEntity(
                            ids.next(full.toString(), caseUrl),
                            EntityType.INDIVIDUAL,
                            ListSource.US_ORI_ADMIN_ACTIONS,
                            new NameInfo(
                                    full.toString(),
                                    first.isEmpty() ? null : first,
                                    last,
                                    middle.isEmpty() ? null : middle,
                                    null,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of(),
                            "PHS administrative actions for research misconduct: " + remarks,
                            List.of(
                                    new SanctionsProgram(
                                            PROGRAM,
                                            "PHS administrative action (research misconduct)",
                                            ListSource.US_ORI_ADMIN_ACTIONS)),
                            null,
                            now,
                            Set.of(RiskTopic.DEBARMENT),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "The ORI report table has no rows", ListSource.US_ORI_ADMIN_ACTIONS);
        }
        return entities;
    }
}
