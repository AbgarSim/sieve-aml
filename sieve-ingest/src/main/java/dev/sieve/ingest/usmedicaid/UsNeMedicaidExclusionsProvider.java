package dev.sieve.ingest.usmedicaid;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.StableIds;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the Nebraska Medicaid Excluded Providers list (NMEP): people and organisations the
 * Nebraska Department of Health and Human Services, Division of Medicaid and Long-Term Care, has
 * excluded or terminated from the Nebraska Medicaid program.
 *
 * <p>The list is a spreadsheet printed to PDF at a fixed address, with a border around every cell
 * and nine columns: date added to the list, provider name, organisation name, provider NPI,
 * effective date, provider type, reason for action, sanction (exclusion or termination) and
 * sanction type (permanent, time limited, technical, emergency). A row with a provider name is a
 * person, named given name first, whose other surnames or names in brackets ("Cherie Carter
 * (Bender)", "(aka Pierce, Kyonna)") become aliases; a row with an organisation name is an
 * organisation, unless the name is a lone "Last, First" with no company word, which some rows use
 * for a person. A "dba" name becomes an alias of an organisation and is kept in the remarks of a
 * person. Rows for the same name and effective date (an organisation with several NPIs) are one
 * record. A ten-digit number is read as the NPI; any other number in that column is kept as listed.
 * Ids are {@code us-ne-med-} plus a hash of the name and effective date. Records are tagged {@link
 * RiskTopic#DEBARMENT}.
 *
 * @see <a href="https://dhhs.ne.gov/Documents/Medicaid%20Excluded%20Providers.pdf">Nebraska DHHS:
 *     Medicaid Excluded Providers</a>
 */
public final class UsNeMedicaidExclusionsProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://dhhs.ne.gov/Documents/Medicaid%20Excluded%20Providers.pdf";
    private static final String PROGRAM = "US-NE-MEDICAID-EXCLUSION";
    private static final int COLUMNS = 9;
    private static final Pattern NPI = Pattern.compile("(?<!\\d)\\d{10}(?!\\d)");
    private static final Pattern LAST_FIRST = Pattern.compile("^[^,]+,\\s*[^,]+$");
    private static final Pattern BRACKET = Pattern.compile("\\s*\\(([^)]*)\\)(.*)$");
    private static final Pattern AKA_PREFIX =
            Pattern.compile("^(?:aka|a\\.k\\.a\\.?)(?:'s)?\\s*:?", Pattern.CASE_INSENSITIVE);
    private static final Pattern DBA =
            Pattern.compile("\\s*\\(?\\b(?:dba|d/b/a)\\b\\s*", Pattern.CASE_INSENSITIVE);

    /** Creates a provider that reads the Nebraska DHHS excluded providers PDF. */
    public UsNeMedicaidExclusionsProvider() {
        super(ListSource.US_NE_MEDICAID_EXCLUSIONS, URI.create(DEFAULT_URL), "*/*");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the PDF
     * @param httpClient the HTTP client to use
     */
    public UsNeMedicaidExclusionsProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.US_NE_MEDICAID_EXCLUSIONS,
                uri,
                "*/*",
                httpClient,
                Duration.ofSeconds(120));
    }

    private record Listed(
            String key,
            NameInfo name,
            List<NameInfo> aliases,
            boolean person,
            Set<String> numbers,
            Set<String> types,
            Set<String> notes,
            LocalDate effective,
            LocalDate added,
            String sanction,
            String sanctionType,
            String reason) {}

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<List<String>> rows;
        try {
            rows = BorderedPdfTable.rows(body, COLUMNS);
        } catch (IOException | RuntimeException e) {
            throw new ListIngestionException(
                    "Failed to read the Nebraska Medicaid excluded providers PDF: "
                            + e.getMessage(),
                    ListSource.US_NE_MEDICAID_EXCLUSIONS,
                    e);
        }
        Map<String, Listed> byKey = new LinkedHashMap<>();
        for (List<String> row : rows) {
            Listed l = listed(row);
            if (l == null) {
                continue;
            }
            Listed existing = byKey.putIfAbsent(l.key(), l);
            if (existing != null) {
                existing.numbers().addAll(l.numbers());
                existing.types().addAll(l.types());
                existing.notes().addAll(l.notes());
            }
        }
        if (byKey.isEmpty()) {
            throw new ListIngestionException(
                    "No dated rows in the Nebraska Medicaid excluded providers PDF; the layout"
                            + " changed",
                    ListSource.US_NE_MEDICAID_EXCLUSIONS);
        }
        StableIds ids = new StableIds("us-ne-med-");
        Instant now = Instant.now();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Listed l : byKey.values()) {
            entities.add(toEntity(l, ids, now));
        }
        return entities;
    }

    /**
     * Reads one row: added, provider, organisation, NPI, effective, type, reason, sanction, kind.
     */
    private static Listed listed(List<String> row) {
        LocalDate effective = isoDate(row.get(4));
        String provider = row.get(1);
        String organisation = row.get(2);
        if (effective == null || provider.isEmpty() && organisation.isEmpty()) {
            return null;
        }
        List<NameInfo> aliases = new ArrayList<>();
        Set<String> notes = new LinkedHashSet<>();
        NameInfo name;
        boolean person;
        if (!provider.isEmpty()) {
            person = true;
            name = personWithAliases(provider, aliases);
            if (!organisation.isEmpty()) {
                notes.add("organisation: " + organisation);
            }
        } else {
            String listed = organisation;
            String dba = null;
            Matcher m = DBA.matcher(organisation);
            if (m.find() && m.start() > 0) {
                String other = organisation.substring(m.end()).replaceAll("\\)\\s*$", "").strip();
                // "Wanek Pharmacy (CW INC DBA as)" names no other business: keep it whole.
                if (other.length() > 2) {
                    listed = organisation.substring(0, m.start()).strip();
                    dba = other;
                }
            }
            person = LAST_FIRST.matcher(listed).matches() && !MedicaidRecords.isCompany(listed);
            if (person) {
                name = MedicaidRecords.lastFirst(listed);
                if (dba != null && !dba.isEmpty()) {
                    notes.add("doing business as: " + dba);
                }
            } else {
                name = MedicaidRecords.whole(organisation, NameType.PRIMARY);
                if (dba != null && !dba.isEmpty() && !listed.isEmpty()) {
                    name = MedicaidRecords.whole(listed, NameType.PRIMARY);
                    aliases.add(MedicaidRecords.whole(dba, NameType.AKA));
                }
            }
        }
        Set<String> numbers = new LinkedHashSet<>();
        if (!row.get(3).isEmpty()) {
            numbers.add(row.get(3));
        }
        Set<String> types = new LinkedHashSet<>();
        if (!row.get(5).isEmpty()) {
            types.add(row.get(5));
        }
        return new Listed(
                name.fullName().toUpperCase(Locale.ROOT) + "|" + effective,
                name,
                aliases,
                person,
                numbers,
                types,
                notes,
                effective,
                isoDate(row.get(0)),
                row.get(7),
                row.get(8),
                row.get(6));
    }

    /**
     * Reads a provider name, given name first, with other surnames or names in brackets: "Cherie
     * Carter (Bender)", "Kyanna Pierce (aka Pierce, Kyonna)", "Lawanda Cook (aka's Gould &
     * Sherman)" or "Anastasia A Phillips (aka) Scott".
     *
     * @param provider the provider name cell
     * @param aliases receives the other names
     * @return the primary name
     */
    static NameInfo personWithAliases(String provider, List<NameInfo> aliases) {
        Matcher m = BRACKET.matcher(provider);
        if (!m.find()) {
            return MedicaidRecords.firstLast(provider);
        }
        String main = provider.substring(0, m.start()).strip();
        String inside = AKA_PREFIX.matcher(m.group(1).strip()).replaceFirst("").strip();
        String after = m.group(2).strip();
        if (inside.isEmpty()) {
            inside = after;
        } else if (!after.isEmpty()) {
            main = main + " " + after;
        }
        NameInfo name = MedicaidRecords.firstLast(main);
        if (inside.isEmpty()) {
            return name;
        }
        if (LAST_FIRST.matcher(inside).matches()) {
            aliases.add(aka(MedicaidRecords.lastFirst(inside)));
            return name;
        }
        for (String part : inside.split("\\s*(?:&|,|\\band\\b)\\s*")) {
            String other = part.strip();
            if (other.isEmpty()) {
                continue;
            }
            if (!other.contains(" ") && name.givenName() != null) {
                aliases.add(aka(MedicaidRecords.person(name.givenName(), null, other)));
            } else {
                aliases.add(MedicaidRecords.whole(other, NameType.AKA));
            }
        }
        return name;
    }

    private static NameInfo aka(NameInfo n) {
        return new NameInfo(
                n.fullName(),
                n.givenName(),
                n.familyName(),
                n.middleName(),
                n.title(),
                NameType.AKA,
                n.strength(),
                n.script());
    }

    private static LocalDate isoDate(String text) {
        try {
            return text.isEmpty() ? null : LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static SanctionedEntity toEntity(Listed l, StableIds ids, Instant now) {
        List<Identifier> identifiers = new ArrayList<>();
        for (String number : l.numbers()) {
            Matcher npi = NPI.matcher(number);
            if (npi.matches()) {
                identifiers.addAll(MedicaidRecords.npis(number));
            } else {
                identifiers.add(
                        new Identifier(
                                IdentifierType.OTHER,
                                number,
                                "US",
                                "Nebraska Medicaid provider number (as listed)"));
            }
        }
        StringBuilder remarks = new StringBuilder("Nebraska Medicaid ");
        remarks.append(l.sanction().isEmpty() ? "sanction" : l.sanction());
        if (!l.sanctionType().isEmpty()) {
            remarks.append(" (").append(l.sanctionType()).append(')');
        }
        remarks.append(" from ").append(l.effective());
        if (l.added() != null) {
            remarks.append("; added to the list ").append(l.added());
        }
        if (!l.types().isEmpty()) {
            remarks.append("; provider type: ").append(String.join(", ", l.types()));
        }
        if (!l.reason().isEmpty()) {
            remarks.append("; reason: ").append(l.reason());
        }
        for (String note : l.notes()) {
            remarks.append("; ").append(note);
        }
        return MedicaidRecords.entity(
                ids.next(l.name().fullName(), String.valueOf(l.effective())),
                l.person(),
                ListSource.US_NE_MEDICAID_EXCLUSIONS,
                l.name(),
                l.aliases(),
                List.of(),
                identifiers,
                List.of(),
                remarks.toString(),
                new SanctionsProgram(
                        PROGRAM,
                        "Nebraska Medicaid excluded provider",
                        ListSource.US_NE_MEDICAID_EXCLUSIONS),
                l.effective(),
                now);
    }
}
