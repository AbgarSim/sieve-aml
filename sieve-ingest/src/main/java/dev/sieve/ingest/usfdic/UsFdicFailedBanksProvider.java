package dev.sieve.ingest.usfdic;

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
import dev.sieve.core.model.ScriptType;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.CsvRows;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.Charset;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the FDIC Failed Bank List: every FDIC-insured bank that has failed since October 2000.
 *
 * <p>The FDIC publishes the list as a CSV file in Windows-1252 (its header cells end in a
 * non-breaking space): bank name, city, state, FDIC certificate number, acquiring institution,
 * closing date ("27-Nov-26") and fund number. A trade name written after "dba", "d/b/a" or "also
 * operating as" becomes an alias. Ids are {@code us-fdic-failed-} plus the certificate number.
 * Records are tagged {@link RiskTopic#REGULATORY}.
 *
 * @see <a href="https://www.fdic.gov/bank-failures/failed-bank-list">FDIC: Failed Bank List</a>
 */
public final class UsFdicFailedBanksProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.fdic.gov/bank-failures/download-data.csv";
    private static final String PROGRAM = "US-FDIC-FAILED-BANK";
    private static final DateTimeFormatter CLOSING =
            new DateTimeFormatterBuilder()
                    .parseCaseInsensitive()
                    .appendPattern("d-MMM-yy")
                    .toFormatter(Locale.US);
    private static final Pattern TRADE_NAME =
            Pattern.compile(
                    "^(.*?)[\\s,]*\\(?\\s*\\b(?:d/b/a|dba|also operating as)\\s+(.+?)\\)?$",
                    Pattern.CASE_INSENSITIVE);

    /** Creates a provider that reads the FDIC's failed-bank CSV file. */
    public UsFdicFailedBanksProvider() {
        super(ListSource.US_FDIC_FAILED_BANKS, URI.create(DEFAULT_URL), "text/csv");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the CSV file URL
     * @param httpClient the HTTP client to use
     */
    public UsFdicFailedBanksProvider(URI uri, HttpClient httpClient) {
        super(ListSource.US_FDIC_FAILED_BANKS, uri, "text/csv", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<List<String>> rows = CsvRows.parse(new String(body, Charset.forName("windows-1252")));
        if (rows.isEmpty()) {
            throw new ListIngestionException(
                    "The FDIC failed-bank file is empty", ListSource.US_FDIC_FAILED_BANKS);
        }
        Map<String, Integer> columns = new HashMap<>();
        List<String> header = rows.get(0);
        for (int i = 0; i < header.size(); i++) {
            columns.putIfAbsent(clean(header.get(i)).toLowerCase(Locale.ROOT), i);
        }
        for (String required : List.of("bank name", "cert", "closing date")) {
            if (!columns.containsKey(required)) {
                throw new ListIngestionException(
                        "The FDIC failed-bank file has no '" + required + "' column; it changed",
                        ListSource.US_FDIC_FAILED_BANKS);
            }
        }
        Instant now = Instant.now();
        Set<String> seen = new HashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (List<String> row : rows.subList(1, rows.size())) {
            String listed = field(row, columns.get("bank name"));
            String cert = field(row, columns.get("cert"));
            if (listed == null || cert == null) {
                continue;
            }
            String city = field(row, columns.get("city"));
            String state = field(row, columns.get("state"));
            String acquirer = field(row, columns.get("acquiring institution"));
            String fund = field(row, columns.get("fund"));
            LocalDate closed = date(field(row, columns.get("closing date")));
            String name = listed;
            List<NameInfo> aliases = new ArrayList<>();
            Matcher trade = TRADE_NAME.matcher(listed);
            if (trade.matches() && !trade.group(1).isBlank()) {
                name = trade.group(1).strip();
                aliases.add(
                        new NameInfo(
                                trade.group(2).strip(),
                                null,
                                null,
                                null,
                                null,
                                NameType.AKA,
                                NameStrength.STRONG,
                                ScriptType.LATIN));
            }
            StringBuilder remarks = new StringBuilder("Failed bank");
            if (closed != null) {
                remarks.append(", closed ").append(closed);
            }
            if (acquirer != null) {
                remarks.append("; acquiring institution: ").append(acquirer);
            }
            if (fund != null) {
                remarks.append("; FDIC fund ").append(fund);
            }
            String id = "us-fdic-failed-" + cert;
            for (int n = 2; !seen.add(id); n++) {
                id = "us-fdic-failed-" + cert + "-" + n;
            }
            entities.add(
                    new SanctionedEntity(
                            id,
                            EntityType.ENTITY,
                            ListSource.US_FDIC_FAILED_BANKS,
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
                            city == null && state == null
                                    ? List.of()
                                    : List.of(
                                            new Address(
                                                    null,
                                                    city,
                                                    state,
                                                    null,
                                                    "US",
                                                    city == null ? state : city + ", " + state)),
                            List.of(
                                    new Identifier(
                                            IdentifierType.REGISTRATION_NUMBER,
                                            cert,
                                            "US",
                                            "FDIC certificate number")),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of(),
                            remarks.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            PROGRAM,
                                            "FDIC failed bank",
                                            ListSource.US_FDIC_FAILED_BANKS)),
                            closed == null ? null : closed.atStartOfDay(ZoneOffset.UTC).toInstant(),
                            now,
                            Set.of(RiskTopic.REGULATORY),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "The FDIC failed-bank file has no banks", ListSource.US_FDIC_FAILED_BANKS);
        }
        return entities;
    }

    private static String clean(String value) {
        return value.replace('\u00a0', ' ').replace('\u2013', '-').replaceAll("\\s+", " ").strip();
    }

    private static String field(List<String> row, Integer index) {
        if (index == null) {
            return null;
        }
        String value = CsvRows.field(row, index);
        if (value == null) {
            return null;
        }
        value = clean(value);
        return value.isEmpty() ? null : value;
    }

    /** Reads a closing date written "27-Nov-26"; returns {@code null} for anything else. */
    static LocalDate date(String text) {
        if (text == null) {
            return null;
        }
        try {
            return LocalDate.parse(text, CLOSING);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
