package dev.sieve.ingest.sg;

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
import dev.sieve.core.model.ScriptType;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.HtmlTables;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the individuals Singapore names as terrorists in the First Schedule to the Terrorism
 * (Suppression of Financing) Act 2002, from Singapore Statutes Online.
 *
 * <p>Paragraph 1 of the Schedule brings in the UN Taliban and ISIL (Da'esh) and Al-Qaida lists,
 * which Sieve reads from the UN itself; paragraph 2 names individuals of Singapore's own choosing,
 * each as "name (country citizen) (Passport No. ...) (Date of Birth: ...)". Items deleted by a
 * later order are left out. A name given as "A @ B" yields B as an alias; a passport or work permit
 * number becomes an identifier. Ids are {@code sg-tsfa-} plus the item's letter in paragraph 2,
 * which the Act keeps when items before it are deleted.
 *
 * @see <a href="https://sso.agc.gov.sg/Act/TSFA2002?ProvIds=Sc1-">Terrorism (Suppression of
 *     Financing) Act 2002, First Schedule</a>
 */
public final class SgTerroristsProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://sso.agc.gov.sg/Act/TSFA2002?ProvIds=Sc1-";
    private static final Pattern ITEM =
            Pattern.compile(
                    "<td class=\"sProvP1No\">\\((?:<em>)?([a-z]+)(?:</em>)?\\)</td>"
                            + "<td class=\"sProvP1\">(.*?)</td></tr>",
                    Pattern.DOTALL);
    private static final Pattern AMEND =
            Pattern.compile("<div class=\"amendNote\">.*?</div>", Pattern.DOTALL);
    private static final Pattern CITIZEN = Pattern.compile("\\(([A-Za-z ]+?) citizen\\)");
    private static final Pattern PASSPORT = Pattern.compile("Passport No\\.\\s*([A-Z0-9]+)");
    private static final Pattern PERMIT = Pattern.compile("Work Permit No\\.\\s*([A-Z0-9]+)");
    private static final Pattern BIRTH =
            Pattern.compile("Date of Birth:\\s*(\\d{1,2} [A-Z][a-z]+ \\d{4})");
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.ENGLISH);
    private static final Map<String, String> COUNTRY =
            Map.of(
                    "Singapore", "SG",
                    "Malaysia", "MY",
                    "Malaysian", "MY",
                    "Bangladesh", "BD",
                    "Bangladeshi", "BD",
                    "Indonesia", "ID",
                    "Indonesian", "ID",
                    "Australia", "AU",
                    "Australian", "AU");
    private static final SanctionsProgram PROGRAM =
            new SanctionsProgram(
                    "SG-TSFA",
                    "Terrorism (Suppression of Financing) Act 2002, First Schedule",
                    ListSource.SG_TERRORISTS);

    /** Creates a provider that reads the First Schedule on Singapore Statutes Online. */
    public SgTerroristsProvider() {
        super(ListSource.SG_TERRORISTS, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the First Schedule page
     * @param httpClient the HTTP client to use
     */
    public SgTerroristsProvider(URI uri, HttpClient httpClient) {
        super(ListSource.SG_TERRORISTS, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the First Schedule.
     *
     * @param html the page
     * @return one entity per individual named in paragraph 2
     * @throws ListIngestionException if the Schedule names no individual
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        int start = html.indexOf("id=\"Sc1-\"");
        int end = start < 0 ? -1 : html.indexOf("class=\"sHdr\"", start + 10);
        String schedule =
                start < 0 ? "" : end < 0 ? html.substring(start) : html.substring(start, end);
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher item = ITEM.matcher(schedule);
        while (item.find()) {
            String text = HtmlTables.text(AMEND.matcher(item.group(2)).replaceAll(""));
            Matcher citizen = CITIZEN.matcher(text);
            if (text.startsWith("[") || !citizen.find() || !seen.add(item.group(1))) {
                continue;
            }
            String names = text.substring(0, text.indexOf(" (")).strip();
            String[] parts = names.split("\\s+@\\s+");
            String country = COUNTRY.get(citizen.group(1).strip());
            List<NameInfo> aliases = new ArrayList<>();
            for (int i = 1; i < parts.length; i++) {
                aliases.add(name(parts[i].strip(), NameType.AKA));
            }
            List<Identifier> ids = new ArrayList<>();
            Matcher passport = PASSPORT.matcher(text);
            while (passport.find()) {
                ids.add(new Identifier(IdentifierType.PASSPORT, passport.group(1), country, null));
            }
            Matcher permit = PERMIT.matcher(text);
            while (permit.find()) {
                ids.add(
                        new Identifier(
                                IdentifierType.OTHER, permit.group(1), "SG", "Work Permit No."));
            }
            List<LocalDate> born = new ArrayList<>();
            Matcher birth = BIRTH.matcher(text);
            while (birth.find()) {
                try {
                    LocalDate d = LocalDate.parse(birth.group(1), DATE);
                    if (!born.contains(d)) {
                        born.add(d);
                    }
                } catch (DateTimeParseException e) {
                    // an unreadable date stays in the remarks
                }
            }
            String remarks = text.replaceAll("[;.]$", "");
            entities.add(
                    new SanctionedEntity(
                            "sg-tsfa-" + item.group(1),
                            EntityType.INDIVIDUAL,
                            ListSource.SG_TERRORISTS,
                            name(parts[0].strip(), NameType.PRIMARY),
                            aliases,
                            List.of(),
                            ids,
                            country == null ? List.of() : List.of(country),
                            country == null ? List.of() : List.of(country),
                            born,
                            List.of(),
                            remarks,
                            List.of(PROGRAM),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.SANCTION),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "TSFA First Schedule named no individuals; the page changed",
                    ListSource.SG_TERRORISTS);
        }
        return entities;
    }

    private static NameInfo name(String full, NameType type) {
        return new NameInfo(
                full, null, null, null, null, type, NameStrength.STRONG, ScriptType.LATIN);
    }
}
