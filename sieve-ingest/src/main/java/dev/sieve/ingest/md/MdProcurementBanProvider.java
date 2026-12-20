package dev.sieve.ingest.md;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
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
import dev.sieve.ingest.StableIds;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches Moldova's ban list of economic operators (Lista de interdicţie a operatorilor economici):
 * companies the Public Procurement Agency bars from public procurement, as debarment records.
 *
 * <p>The Agency's page holds one table with a row per operator: the name with its legal form, the
 * address, the administrator and founders, the authority that asked for the listing, the number and
 * date of the Agency's decision, the ground, the date of entry, remarks (such as a court order
 * suspending the decision) and the date the listing ends. Cells are found by their column class.
 * The name is kept as published, and the name without its legal form and quotation marks becomes an
 * alias. Ids are {@code md-ban-} plus a hash of the published name. Typed as organisations and
 * tagged {@link RiskTopic#DEBARMENT}.
 *
 * @see <a href="https://tender.gov.md/ro/lista-de-interdictie">Agenția Achiziții Publice: lista de
 *     interdicţie</a>
 */
public final class MdProcurementBanProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://tender.gov.md/ro/lista-de-interdictie";
    private static final Pattern ROW =
            Pattern.compile("<tr class=\"[^\"]*\">(.*?)</tr>", Pattern.DOTALL);
    private static final Pattern CELL =
            Pattern.compile(
                    "<td class=\"views-field views-field-([a-z0-9-]+)\"[^>]*>(.*?)</td>",
                    Pattern.DOTALL);
    private static final Pattern ISO_DATE = Pattern.compile("content=\"(\\d{4})-(\\d{2})-(\\d{2})");
    private static final Pattern LEGAL_FORM =
            Pattern.compile(
                    "^(S\\.?R\\.?L\\.?|S\\.?A\\.?|Î\\.?I\\.?|I\\.?I\\.?|Î\\.?C\\.?S\\.?)\\s*");
    private static final Pattern QUOTES = Pattern.compile("[\"„”“«»]|,,");

    /** Creates a provider that reads the Agency's ban list page. */
    public MdProcurementBanProvider() {
        super(ListSource.MD_PROCUREMENT_BAN, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the ban list page
     * @param httpClient the HTTP client to use
     */
    public MdProcurementBanProvider(URI uri, HttpClient httpClient) {
        super(ListSource.MD_PROCUREMENT_BAN, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the ban list page.
     *
     * @param html the page
     * @return one entity per listed operator
     * @throws ListIngestionException if the page has no listed operators
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        StableIds ids = new StableIds("md-ban-");
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher row = ROW.matcher(html);
        while (row.find()) {
            Map<String, String> cells = new HashMap<>();
            Matcher cell = CELL.matcher(row.group(1));
            while (cell.find()) {
                cells.put(cell.group(1), cell.group(2));
            }
            String name = clean(cells.getOrDefault("title", ""));
            if (name.isEmpty()) {
                continue;
            }
            entities.add(entity(ids.next(name), name, cells));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Moldova ban list page had no listed operators; the page changed",
                    ListSource.MD_PROCUREMENT_BAN);
        }
        return entities;
    }

    private static SanctionedEntity entity(String id, String name, Map<String, String> cells) {
        String bare =
                QUOTES.matcher(LEGAL_FORM.matcher(name).replaceFirst(""))
                        .replaceAll(" ")
                        .replaceAll("\\s+", " ")
                        .strip();
        String published = QUOTES.matcher(name).replaceAll("\"").replaceAll("\\s+", " ");
        List<NameInfo> aliases = new ArrayList<>();
        if (!bare.isEmpty() && !bare.equals(name)) {
            aliases.add(name(bare, NameType.AKA));
        }
        String address = clean(cells.getOrDefault("field-adresa-i-datele-de-contact", ""));
        String reason = clean(cells.getOrDefault("field-expunerea-succint-a-temeiu", ""));
        LocalDate entered = isoDate(cells.getOrDefault("field-data-nscrierii", ""));
        LocalDate until = isoDate(cells.getOrDefault("field-termenul-limit-de-includer", ""));
        List<String> remarks = new ArrayList<>();
        add(remarks, "Decision of the Agency: ", cells.get("field-nr-i-data-deciziei-agen-ie"));
        add(remarks, "Requested by: ", cells.get("field-solicitantul"));
        add(remarks, "Administrator and founders: ", cells.get("field-date-privind-administratot"));
        if (until != null) {
            remarks.add("Listed until " + until);
        }
        add(remarks, "Remarks: ", cells.get("field-mentiuni"));
        return new SanctionedEntity(
                id,
                EntityType.ORGANIZATION,
                ListSource.MD_PROCUREMENT_BAN,
                name(published, NameType.PRIMARY),
                aliases,
                address.isEmpty()
                        ? List.of()
                        : List.of(new Address(null, null, null, null, "MD", address)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                null,
                null,
                String.join("\n", remarks),
                reason.isEmpty() ? List.of() : List.of(reason),
                null,
                List.of(
                        new SanctionsProgram(
                                "MD-AAP-INTERDICTIE",
                                "Barred from public procurement in Moldova",
                                ListSource.MD_PROCUREMENT_BAN)),
                entered == null ? null : entered.atStartOfDay(ZoneOffset.UTC).toInstant(),
                Instant.now(),
                Set.of(RiskTopic.DEBARMENT),
                List.of(),
                List.of());
    }

    private static void add(List<String> remarks, String label, String html) {
        String value = html == null ? "" : clean(html);
        if (!value.isEmpty()) {
            remarks.add(label + value);
        }
    }

    private static LocalDate isoDate(String html) {
        Matcher m = ISO_DATE.matcher(html);
        if (!m.find()) {
            return null;
        }
        try {
            return LocalDate.of(
                    Integer.parseInt(m.group(1)),
                    Integer.parseInt(m.group(2)),
                    Integer.parseInt(m.group(3)));
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static NameInfo name(String full, NameType type) {
        return new NameInfo(
                full, null, null, null, null, type, NameStrength.STRONG, ScriptType.LATIN);
    }

    private static String clean(String s) {
        return s.replaceAll("<[^>]*>", " ")
                .replace("&nbsp;", " ")
                .replace("&quot;", "\"")
                .replace("&#039;", "'")
                .replace("&amp;", "&")
                .replaceAll("\\s+", " ")
                .strip();
    }
}
