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
 * Fetches the Delaware Sanctioned Provider Report: people and businesses that Delaware Medicaid
 * (Department of Health and Social Services) lists as sanctioned, whether by Delaware Medicaid, the
 * HHS Office of Inspector General, a Delaware licensing board or another state's Medicaid agency.
 *
 * <p>The report is a spreadsheet printed to PDF, served at a fixed download address, with a border
 * around every cell and ten columns: the year of the entry, the provider's name, NPI, taxonomy,
 * licence and DEA numbers, who imposed the sanction, the effective date, the reinstated date (a
 * date, "Indefinite" or a note) and comments. Names are written given name first and often carry
 * the provider's credential ("Erik D. Stancofski, MD", "Brian Edward Brady PCA", "Aleshia D.
 * Gardner (PCA)"), which moves to the remarks. Names after "aka" and a single capitalised word in
 * brackets ("Amy Rebecca Lyle (Hall) RN", a former surname) become aliases; a business after "DBA"
 * is kept in the remarks. A name with a company word is a business. Rows with the same name and
 * effective date are one record. Ids are {@code us-de-med-} plus a hash of the name and effective
 * date. Records are tagged {@link RiskTopic#DEBARMENT}.
 *
 * @see <a href="https://medicaidpublications.dhss.delaware.gov/">Delaware Medical Assistance
 *     Program: provider publications</a>
 */
public final class UsDeSanctionedProvidersProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://medicaidpublications.dhss.delaware.gov/docs/Search?Command=Core_Download"
                    + "&EntryId=1671";
    private static final String PROGRAM = "US-DE-MEDICAID-SANCTION";
    private static final int COLUMNS = 10;
    private static final Pattern YEAR = Pattern.compile("^\\d{4}$");
    private static final Pattern NPI = Pattern.compile("(?<!\\d)\\d{10}(?!\\d)");
    private static final Pattern AKA =
            Pattern.compile("\\s*\\b(?:aka|a\\.k\\.a)\\b\\.?\\s*:?\\s*", Pattern.CASE_INSENSITIVE);
    private static final Pattern DBA =
            Pattern.compile("\\s+(?:dba|d/b/a)\\s+", Pattern.CASE_INSENSITIVE);
    private static final Pattern BRACKET = Pattern.compile("\\s*\\(([^)]*)\\)\\s*");
    private static final Pattern SURNAME =
            Pattern.compile("^\\p{Lu}\\p{Ll}+(?:-\\p{Lu}\\p{Ll}+)?$");
    private static final Pattern CREDENTIAL = Pattern.compile("^[\\p{Lu}./-]{2,8}$");
    private static final Pattern JOINED_CREDENTIAL =
            Pattern.compile("^(\\p{L}.*\\p{Ll})-(\\p{Lu}{2,4})$");
    private static final Set<String> SUFFIXES = Set.of("JR", "SR", "II", "III", "IV");
    private static final Set<String> ROLE_WORDS =
            Set.of(
                    "EMPLOYEE",
                    "PHARMACIST",
                    "RECIPIENT",
                    "OWNER",
                    "BENEFICIARY",
                    "CONSUMER",
                    "THERAPIST",
                    "ENTITY");
    private static final Pattern BRACKETED_AKA =
            Pattern.compile("\\(\\s*((?:aka|a\\.k\\.a)\\b[^)]*)\\)", Pattern.CASE_INSENSITIVE);

    /** Creates a provider that reads the Delaware Sanctioned Provider Report. */
    public UsDeSanctionedProvidersProvider() {
        super(ListSource.US_DE_SANCTIONED_PROVIDERS, URI.create(DEFAULT_URL), "*/*");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the PDF
     * @param httpClient the HTTP client to use
     */
    public UsDeSanctionedProvidersProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.US_DE_SANCTIONED_PROVIDERS,
                uri,
                "*/*",
                httpClient,
                Duration.ofSeconds(120));
    }

    /** A name read from the name cell: the primary name, aliases and notes. */
    record Name(
            NameInfo primary,
            List<NameInfo> aliases,
            boolean person,
            List<String> credentials,
            String business) {}

    private record Listed(
            String key,
            Name name,
            Set<Identifier> identifiers,
            String year,
            String authority,
            String effectiveText,
            LocalDate effective,
            String reinstated,
            Set<String> taxonomies,
            Set<String> comments) {}

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<List<String>> rows;
        try {
            rows = BorderedPdfTable.rows(body, COLUMNS);
        } catch (IOException | RuntimeException e) {
            throw new ListIngestionException(
                    "Failed to read the Delaware sanctioned provider report PDF: " + e.getMessage(),
                    ListSource.US_DE_SANCTIONED_PROVIDERS,
                    e);
        }
        Map<String, Listed> byKey = new LinkedHashMap<>();
        for (List<String> row : rows) {
            if (!YEAR.matcher(row.get(0)).matches() || row.get(1).isEmpty()) {
                continue;
            }
            Listed l = listed(row);
            Listed existing = byKey.putIfAbsent(l.key(), l);
            if (existing != null) {
                existing.identifiers().addAll(l.identifiers());
                existing.taxonomies().addAll(l.taxonomies());
                existing.comments().addAll(l.comments());
            }
        }
        if (byKey.isEmpty()) {
            throw new ListIngestionException(
                    "No provider rows in the Delaware sanctioned provider report PDF; the layout"
                            + " changed",
                    ListSource.US_DE_SANCTIONED_PROVIDERS);
        }
        StableIds ids = new StableIds("us-de-med-");
        Instant now = Instant.now();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Listed l : byKey.values()) {
            entities.add(toEntity(l, ids, now));
        }
        return entities;
    }

    /** Reads one row: year, name, NPI, taxonomy, licence, DEA, by, effective, reinstated, notes. */
    private static Listed listed(List<String> row) {
        Name name = name(row.get(1));
        Set<Identifier> identifiers = new LinkedHashSet<>();
        String npiCell = row.get(2);
        Matcher npi = NPI.matcher(npiCell);
        boolean anyNpi = false;
        while (npi.find()) {
            anyNpi = true;
            identifiers.addAll(MedicaidRecords.npis(npi.group()));
        }
        if (!anyNpi && listedValue(npiCell)) {
            identifiers.add(
                    new Identifier(
                            IdentifierType.OTHER,
                            npiCell,
                            "US",
                            "Provider number in the NPI column (as listed)"));
        }
        if (listedValue(row.get(4))) {
            identifiers.add(
                    new Identifier(
                            IdentifierType.OTHER,
                            row.get(4),
                            "US",
                            "Professional or provider licence (as listed)"));
        }
        if (listedValue(row.get(5))) {
            identifiers.add(
                    new Identifier(
                            IdentifierType.OTHER,
                            row.get(5),
                            "US",
                            "DEA registration (as listed)"));
        }
        Set<String> taxonomies = new LinkedHashSet<>();
        if (listedValue(row.get(3))) {
            taxonomies.add(row.get(3));
        }
        Set<String> comments = new LinkedHashSet<>();
        if (!row.get(9).isEmpty()) {
            comments.add(row.get(9));
        }
        String effectiveText = row.get(7);
        return new Listed(
                name.primary().fullName().toUpperCase(Locale.ROOT) + "|" + effectiveText,
                name,
                identifiers,
                row.get(0),
                row.get(6),
                effectiveText,
                MedicaidRecords.date(effectiveText.isEmpty() ? null : effectiveText),
                row.get(8),
                taxonomies,
                comments);
    }

    private static boolean listedValue(String cell) {
        return !cell.isEmpty() && !cell.equalsIgnoreCase("N/A") && !cell.equalsIgnoreCase("NA");
    }

    /**
     * Reads a name cell: a business, or a person with credentials, other names and a business.
     *
     * @param cell the name cell's text
     * @return the name
     */
    static Name name(String cell) {
        String text = cell.replaceAll("\\s+", " ").strip();
        String business = null;
        Matcher dba = DBA.matcher(text);
        if (dba.find()) {
            business = text.substring(dba.end()).strip();
            text = text.substring(0, dba.start()).strip();
        }
        if (MedicaidRecords.isCompany(text)) {
            return new Name(
                    MedicaidRecords.whole(text, NameType.PRIMARY),
                    business == null
                            ? List.of()
                            : List.of(MedicaidRecords.whole(business, NameType.AKA)),
                    false,
                    List.of(),
                    null);
        }
        // "Jo Ann Curcio, PHD (AKA Jo Ann Cohen)": the other name is read like an unbracketed one.
        String[] parts = AKA.split(BRACKETED_AKA.matcher(text).replaceAll(" $1"));
        List<String> credentials = new ArrayList<>();
        List<String> surnames = new ArrayList<>();
        String primaryText = clean(parts[0], credentials, surnames);
        if (primaryText.isEmpty()) {
            primaryText = text;
        }
        NameInfo primary = MedicaidRecords.firstLast(primaryText);
        List<NameInfo> aliases = new ArrayList<>();
        for (String surname : surnames) {
            if (primary.givenName() != null) {
                aliases.add(aka(MedicaidRecords.person(primary.givenName(), null, surname)));
            }
        }
        for (int i = 1; i < parts.length; i++) {
            String other = clean(parts[i], credentials, new ArrayList<>());
            if (other.isEmpty()) {
                continue;
            }
            if (!other.contains(" ") && primary.givenName() != null) {
                aliases.add(aka(MedicaidRecords.person(primary.givenName(), null, other)));
            } else {
                aliases.add(aka(MedicaidRecords.firstLast(other)));
            }
        }
        return new Name(primary, aliases, true, credentials, business);
    }

    /**
     * Takes the credentials and bracketed surnames off a person's name.
     *
     * @param name the name as listed
     * @param credentials receives the credentials ("MD", "PCA", "RN/LPN")
     * @param surnames receives other surnames given in brackets
     * @return the bare name
     */
    private static String clean(String name, List<String> credentials, List<String> surnames) {
        String text = name;
        Matcher b = BRACKET.matcher(text);
        StringBuilder rest = new StringBuilder();
        while (b.find()) {
            String inside = b.group(1).strip();
            if (SURNAME.matcher(inside).matches()
                    && !ROLE_WORDS.contains(inside.toUpperCase(Locale.ROOT))) {
                surnames.add(inside);
            } else if (!inside.isEmpty()) {
                credentials.add(inside);
            }
            b.appendReplacement(rest, " ");
        }
        b.appendTail(rest);
        text = rest.toString().replaceAll("\\s+", " ").strip();
        // "Erik D. Stancofski, MD" and "James Weldon Johnson, JR, RN": after a comma come a
        // suffix, which stays, and credentials.
        String[] commaParts = text.split("\\s*,\\s*");
        StringBuilder bare = new StringBuilder(commaParts[0]);
        for (int i = 1; i < commaParts.length; i++) {
            String part = commaParts[i].strip();
            if (SUFFIXES.contains(part.toUpperCase(Locale.ROOT).replace(".", ""))) {
                bare.append(' ').append(part);
            } else if (!part.isEmpty()) {
                credentials.add(part);
            }
        }
        List<String> tokens = new ArrayList<>();
        for (String token : bare.toString().strip().split("\\s+")) {
            if (token.startsWith("#")) {
                credentials.add(token);
            } else {
                tokens.add(token);
            }
        }
        if (tokens.isEmpty()) {
            return "";
        }
        // "Nadia Ahmed-DCW"
        Matcher joined = JOINED_CREDENTIAL.matcher(tokens.get(tokens.size() - 1));
        if (tokens.size() > 1 && joined.matches()) {
            tokens.set(tokens.size() - 1, joined.group(1));
            credentials.add(joined.group(2));
        }
        while (tokens.size() > 2) {
            String last = tokens.get(tokens.size() - 1);
            String norm = last.toUpperCase(Locale.ROOT).replace(".", "");
            if (SUFFIXES.contains(norm)) {
                break;
            }
            if (CREDENTIAL.matcher(last).matches()
                    || ROLE_WORDS.contains(last.toUpperCase(Locale.ROOT))) {
                credentials.add(0, last);
                tokens.remove(tokens.size() - 1);
            } else {
                break;
            }
        }
        return String.join(" ", tokens).strip();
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

    private static SanctionedEntity toEntity(Listed l, StableIds ids, Instant now) {
        StringBuilder remarks = new StringBuilder("Delaware Medicaid sanctioned provider");
        remarks.append(" (report year ").append(l.year()).append(')');
        if (!l.authority().isEmpty()) {
            remarks.append("; sanction: ").append(l.authority());
        }
        if (!l.effectiveText().isEmpty()) {
            remarks.append("; effective ")
                    .append(l.effective() == null ? l.effectiveText() : l.effective().toString());
        }
        if (!l.reinstated().isEmpty()) {
            remarks.append("; reinstated date: ").append(l.reinstated());
        }
        if (!l.name().credentials().isEmpty()) {
            remarks.append("; credential or note: ")
                    .append(String.join(", ", l.name().credentials()));
        }
        if (!l.taxonomies().isEmpty()) {
            remarks.append("; taxonomy: ").append(String.join(", ", l.taxonomies()));
        }
        if (l.name().business() != null && l.name().person()) {
            remarks.append("; business: ").append(l.name().business());
        }
        if (!l.comments().isEmpty()) {
            remarks.append("; comments: ").append(String.join(" / ", l.comments()));
        }
        return MedicaidRecords.entity(
                ids.next(l.name().primary().fullName(), l.effectiveText()),
                l.name().person(),
                ListSource.US_DE_SANCTIONED_PROVIDERS,
                l.name().primary(),
                l.name().aliases(),
                List.of(),
                new ArrayList<>(l.identifiers()),
                List.of(),
                remarks.toString(),
                new SanctionsProgram(
                        PROGRAM,
                        "Delaware Medicaid sanctioned provider",
                        ListSource.US_DE_SANCTIONED_PROVIDERS),
                l.effective(),
                now);
    }
}
